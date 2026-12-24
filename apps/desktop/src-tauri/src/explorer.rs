//! Окно выбора папки, перетаскивание и корзина, как в Проводнике.

use std::{
    fs, io,
    os::windows::ffi::OsStrExt,
    path::{Path, PathBuf},
    sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
    },
    thread,
    time::Duration,
};

use windows::{
    Win32::{
        Foundation::{ERROR_CANCELLED, HWND, LPARAM, POINT, WPARAM},
        System::{
            Com::{
                CLSCTX_INPROC_SERVER, CoCreateInstance, CoTaskMemFree, DVASPECT_CONTENT, FORMATETC,
                IDataObject, STGMEDIUM, STGMEDIUM_0, TYMED_HGLOBAL,
            },
            Ole::{CF_UNICODETEXT, DROPEFFECT_COPY, DROPEFFECT_NONE},
            Threading::GetCurrentThreadId,
        },
        UI::Input::KeyboardAndMouse::{GetAsyncKeyState, VK_ESCAPE, VK_LBUTTON},
        UI::Shell::{
            BHID_DataObject, FO_DELETE, FOF_ALLOWUNDO, FOF_NOCONFIRMATION, FOF_NOERRORUI,
            FOF_SILENT, FOS_FORCEFILESYSTEM, FOS_PICKFOLDERS, FileOpenDialog, IFileOpenDialog,
            IShellItem, SHCreateDataObject, SHCreateItemFromParsingName, SHDoDragDrop,
            SHFILEOPSTRUCTW, SHFileOperationW, SIGDN_FILESYSPATH,
        },
        UI::WindowsAndMessaging::{
            GUITHREADINFO, GetCursorPos, GetForegroundWindow, GetGUIThreadInfo, PostMessageW,
            SetForegroundWindow, WM_KEYDOWN,
        },
    },
    core::{HSTRING, PCWSTR, w},
};

use crate::{
    board::{Item, Kind},
    landing::Landing,
    pictures::{Com, global, wide_text},
};

const RESCUE_STEP: Duration = Duration::from_millis(50);
/// Полсекунды: обычному броску хватает нескольких миллисекунд.
const RESCUE_AFTER: u32 = 10;

/// `None` — человек закрыл окно, ничего не выбрав.
pub fn pick_folder(owner: isize, start: &Path) -> io::Result<Option<PathBuf>> {
    let _com = Com::enter()?;
    unsafe {
        let dialog: IFileOpenDialog =
            CoCreateInstance(&FileOpenDialog, None, CLSCTX_INPROC_SERVER)?;
        dialog.SetOptions(FOS_PICKFOLDERS | FOS_FORCEFILESYSTEM)?;
        dialog.SetTitle(w!("Куда складывать присланное"))?;
        // Прежней папки может уже не быть, тогда окно откроется где обычно.
        if let Ok(folder) =
            SHCreateItemFromParsingName::<_, _, IShellItem>(&HSTRING::from(start), None)
        {
            let _ = dialog.SetFolder(&folder);
        }
        match dialog.Show(Some(HWND(owner as _))) {
            Err(error) if error.code() == ERROR_CANCELLED.to_hresult() => return Ok(None),
            shown => shown?,
        }
        let path = dialog.GetResult()?.GetDisplayName(SIGDN_FILESYSPATH)?;
        let chosen = path.to_string();
        CoTaskMemFree(Some(path.0.cast()));
        Ok(Some(chosen.map_err(io::Error::other)?.into()))
    }
}

/// Перетаскивание из доски в любое окно. Звать из главного потока: пока тащат, он здесь и живёт.
pub fn drag(owner: HWND, item: &Item) -> io::Result<()> {
    unsafe {
        let load: IDataObject = if item.kind == Kind::Note {
            text_load(&wide_text(&fs::read(&item.path)?))?
        } else {
            let file: IShellItem = SHCreateItemFromParsingName(&HSTRING::from(&*item.path), None)?;
            file.BindToHandler(None, &BHID_DataObject)?
        };
        // Мышь за пределами окна Windows отдаёт только активному, а доска фокус не берёт.
        let before = GetForegroundWindow();
        let _ = SetForegroundWindow(owner);
        let landing = Landing::watch(&item.path);
        let _rescue = Rescue::start();
        // Только копия: перенос увёл бы файл из папки и с доски.
        let done = SHDoDragDrop(Some(owner), &load, None, DROPEFFECT_COPY);
        let mut at = POINT::default();
        let seen = GetCursorPos(&mut at);
        let _ = SetForegroundWindow(before);
        // Без этого бросок всё равно удался, просто значок ляжет где решит Windows.
        if done? != DROPEFFECT_NONE
            && item.kind != Kind::Note
            && seen.is_ok()
            && let Ok(landing) = landing
        {
            landing.settle(at);
        }
    }
    Ok(())
}

/// Страховка: кнопку отпустили, а перетаскивание этого не заметило. Без неё встал бы весь Pikin.
struct Rescue(Arc<AtomicBool>);

impl Rescue {
    fn start() -> Self {
        let over = Arc::new(AtomicBool::new(false));
        let (watched, thread) = (over.clone(), unsafe { GetCurrentThreadId() });
        thread::spawn(move || {
            let mut released = 0;
            while !watched.load(Ordering::Relaxed) {
                thread::sleep(RESCUE_STEP);
                let held = unsafe { GetAsyncKeyState(VK_LBUTTON.0.into()) } < 0;
                released = if held { 0 } else { released + 1 };
                if released > RESCUE_AFTER {
                    unsafe { press_escape(thread) };
                }
            }
        });
        Self(over)
    }
}

impl Drop for Rescue {
    fn drop(&mut self) {
        self.0.store(true, Ordering::Relaxed);
    }
}

unsafe fn press_escape(thread: u32) {
    let mut about = GUITHREADINFO {
        cbSize: size_of::<GUITHREADINFO>() as u32,
        ..Default::default()
    };
    unsafe {
        if GetGUIThreadInfo(thread, &mut about).is_ok() && !about.hwndCapture.is_invalid() {
            let escape = WPARAM(VK_ESCAPE.0.into());
            let _ = PostMessageW(Some(about.hwndCapture), WM_KEYDOWN, escape, LPARAM(0));
        }
    }
}

// Заметку бросаем словами, иначе чат прикрепил бы её файлом.
unsafe fn text_load(text: &[u8]) -> io::Result<IDataObject> {
    unsafe {
        let load: IDataObject = SHCreateDataObject(None, None, None)?;
        let format = FORMATETC {
            cfFormat: CF_UNICODETEXT.0,
            dwAspect: DVASPECT_CONTENT.0,
            lindex: -1,
            tymed: TYMED_HGLOBAL.0 as u32,
            ..Default::default()
        };
        let medium = STGMEDIUM {
            tymed: TYMED_HGLOBAL.0 as u32,
            u: STGMEDIUM_0 {
                hGlobal: global(text)?,
            },
            ..Default::default()
        };
        // `true` — память теперь принадлежит посылке, освобождать её самим нельзя.
        load.SetData(&format, &medium, true)?;
        Ok(load)
    }
}

pub fn trash(path: &Path) -> io::Result<()> {
    // Список путей заканчивается двумя нулями.
    let from: Vec<u16> = path.as_os_str().encode_wide().chain([0, 0]).collect();
    let mut order = SHFILEOPSTRUCTW {
        wFunc: FO_DELETE,
        pFrom: PCWSTR(from.as_ptr()),
        fFlags: (FOF_ALLOWUNDO | FOF_NOCONFIRMATION | FOF_NOERRORUI | FOF_SILENT).0 as u16,
        ..Default::default()
    };
    let code = unsafe { SHFileOperationW(&mut order) };
    if code != 0 || order.fAnyOperationsAborted.as_bool() {
        return Err(io::Error::other(format!("корзина отказала, код {code}")));
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Оставляет в корзине один файл, поэтому запускается только по просьбе: `cargo test -- --ignored`.
    #[test]
    #[ignore]
    fn file_goes_to_the_bin() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("pikin-проверка-корзины.txt");
        std::fs::write(&path, "можно удалить").unwrap();
        trash(&path).unwrap();
        assert!(!path.exists());
        assert!(trash(&path).is_err(), "второй раз убирать нечего");
    }
}

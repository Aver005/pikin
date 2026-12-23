//! Окно выбора папки, перетаскивание и корзина, как в Проводнике.

use std::{
    fs, io,
    os::windows::ffi::OsStrExt,
    path::{Path, PathBuf},
};

use windows::{
    Win32::{
        Foundation::{ERROR_CANCELLED, HWND},
        System::{
            Com::{
                CLSCTX_INPROC_SERVER, CoCreateInstance, CoTaskMemFree, DVASPECT_CONTENT, FORMATETC,
                IDataObject, STGMEDIUM, STGMEDIUM_0, TYMED_HGLOBAL,
            },
            Ole::{CF_UNICODETEXT, DROPEFFECT_COPY},
        },
        UI::Shell::{
            BHID_DataObject, FO_DELETE, FOF_ALLOWUNDO, FOF_NOCONFIRMATION, FOF_NOERRORUI,
            FOF_SILENT, FOS_FORCEFILESYSTEM, FOS_PICKFOLDERS, FileOpenDialog, IFileOpenDialog,
            IShellItem, SHCreateDataObject, SHCreateItemFromParsingName, SHDoDragDrop,
            SHFILEOPSTRUCTW, SHFileOperationW, SIGDN_FILESYSPATH,
        },
    },
    core::{HSTRING, PCWSTR, w},
};

use crate::{
    board::{Item, Kind},
    pictures::{Com, global, wide_text},
};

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
        // Только копия: перенос увёл бы файл из папки и с доски.
        SHDoDragDrop(Some(owner), &load, None, DROPEFFECT_COPY)?;
    }
    Ok(())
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

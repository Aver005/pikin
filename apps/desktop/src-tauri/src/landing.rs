//! Ставит брошенный на рабочий стол файл под курсор: сама Windows кладёт его на главный монитор.

use std::{
    collections::HashSet,
    ffi::OsString,
    fs, io,
    path::{Path, PathBuf},
    thread,
    time::{Duration, Instant},
};

use windows::{
    Win32::{
        Foundation::{HWND, POINT},
        Graphics::Gdi::{
            ClientToScreen, GetMonitorInfoW, MONITOR_DEFAULTTONEAREST, MONITORINFO,
            MonitorFromPoint,
        },
        System::{
            Com::{CLSCTX_ALL, CoCreateInstance, CoTaskMemFree, IServiceProvider},
            Variant::VARIANT,
        },
        UI::{
            Shell::{
                FOLDERID_Desktop, IFolderView, IShellBrowser, IShellFolder, IShellWindows,
                KF_FLAG_DEFAULT, SHGetKnownFolderPath, SID_STopLevelBrowser, SVSI_POSITIONITEM,
                SWC_DESKTOP, SWFO_NEEDDISPATCH, ShellWindows,
            },
            WindowsAndMessaging::{GA_ROOT, GetAncestor, WindowFromPoint},
        },
    },
    core::{HSTRING, Interface},
};

use crate::{desktop_pin, pictures::Com};

const STEP: Duration = Duration::from_millis(50);
/// Файл может появиться не сразу: Проводник спросит, что делать с одноимённым.
const WAIT_FILE: Duration = Duration::from_secs(30);
/// Значок рождается чуть позже файла, до этого двигать нечего.
const WAIT_ICON: Duration = Duration::from_secs(2);

/// Что лежало на рабочем столе до броска.
pub struct Landing {
    desktop: PathBuf,
    before: HashSet<OsString>,
    source: PathBuf,
}

impl Landing {
    pub fn watch(source: &Path) -> io::Result<Self> {
        let desktop = desktop_folder()?;
        Ok(Self {
            before: names(&desktop)?.collect(),
            source: source.into(),
            desktop,
        })
    }

    /// Ждёт файл в своём потоке: копируя, Проводник обращается к главному.
    pub fn settle(self, at: POINT) {
        if !over_desktop(at) {
            return;
        }
        thread::spawn(move || {
            if let Err(error) = self.place(at) {
                eprintln!("значок остался не под курсором: {error}");
            }
        });
    }

    fn place(&self, at: POINT) -> io::Result<()> {
        let _com = Com::enter()?;
        let Some(name) = self.wait_file()? else {
            return Ok(());
        };
        let name = HSTRING::from(name);
        let view = desktop_view()?;
        let until = Instant::now() + WAIT_ICON;
        loop {
            match unsafe { move_icon(&view, &name, at) } {
                Ok(true) => return Ok(()),
                Err(error) if Instant::now() > until => return Err(error.into()),
                Ok(false) if Instant::now() > until => return Ok(()),
                _ => thread::sleep(STEP),
            }
        }
    }

    fn wait_file(&self) -> io::Result<Option<OsString>> {
        let until = Instant::now() + WAIT_FILE;
        while Instant::now() < until {
            let fresh = names(&self.desktop)?
                .find(|name| !self.before.contains(name) && is_copy(name.as_ref(), &self.source));
            if fresh.is_some() {
                return Ok(fresh);
            }
            thread::sleep(STEP);
        }
        Ok(None)
    }
}

fn names(folder: &Path) -> io::Result<impl Iterator<Item = OsString> + use<>> {
    Ok(fs::read_dir(folder)?
        .flatten()
        .map(|entry| entry.file_name()))
}

// Одноимённому Windows дописывает хвост: «фото (2).jpg», «фото — копия.jpg».
fn is_copy(name: &Path, source: &Path) -> bool {
    let stem = |path: &Path| path.file_stem().map(|s| s.to_string_lossy().into_owned());
    name.extension() == source.extension()
        && stem(name)
            .zip(stem(source))
            .is_some_and(|(name, source)| name.starts_with(&source))
}

fn over_desktop(at: POINT) -> bool {
    let root = unsafe { GetAncestor(WindowFromPoint(at), GA_ROOT) };
    desktop_pin::desktop() == Some(root)
}

fn desktop_folder() -> io::Result<PathBuf> {
    unsafe {
        let path = SHGetKnownFolderPath(&FOLDERID_Desktop, KF_FLAG_DEFAULT, None)?;
        let folder = path.to_string();
        CoTaskMemFree(Some(path.0.cast()));
        Ok(folder.map_err(io::Error::other)?.into())
    }
}

fn desktop_view() -> windows::core::Result<IFolderView> {
    unsafe {
        let shell: IShellWindows = CoCreateInstance(&ShellWindows, None, CLSCTX_ALL)?;
        let mut window = 0;
        let desktop = shell.FindWindowSW(
            &VARIANT::from(0i32),
            &VARIANT::default(),
            SWC_DESKTOP,
            &mut window,
            SWFO_NEEDDISPATCH,
        )?;
        let browser: IShellBrowser = desktop
            .cast::<IServiceProvider>()?
            .QueryService(&SID_STopLevelBrowser)?;
        browser.QueryActiveShellView()?.cast()
    }
}

/// `false` — значок ещё не там: Проводник мог поставить его по-своему уже после нас.
unsafe fn move_icon(view: &IFolderView, name: &HSTRING, at: POINT) -> windows::core::Result<bool> {
    unsafe {
        let mut cell = POINT::default();
        view.GetSpacing(&mut cell)?;
        let mut origin = POINT::default();
        let window = view
            .cast::<windows::Win32::UI::Shell::IShellView>()?
            .GetWindow()?;
        let _ = ClientToScreen(window, &mut origin);
        let corner = corner(at, cell);
        let target = POINT {
            x: corner.x - origin.x,
            y: corner.y - origin.y,
        };

        let folder: IShellFolder = view.GetFolder()?;
        let mut id = std::ptr::null_mut();
        folder.ParseDisplayName(
            HWND::default(),
            None,
            name,
            None,
            &mut id,
            std::ptr::null_mut(),
        )?;
        let near = (|| {
            let is_near = |now: POINT| {
                (now.x - target.x).abs() <= cell.x && (now.y - target.y).abs() <= cell.y
            };
            if is_near(view.GetItemPosition(id)?) {
                return Ok(true);
            }
            let flags = SVSI_POSITIONITEM.0 as u32;
            view.SelectAndPositionItems(1, &id.cast_const(), Some(&target), flags)?;
            Ok(false)
        })();
        CoTaskMemFree(Some(id.cast_const().cast()));
        near
    }
}

// Угол ячейки, в середине которой курсор. За край монитора не выходим, иначе значок уедет на соседний.
fn corner(at: POINT, cell: POINT) -> POINT {
    let mut about = MONITORINFO {
        cbSize: size_of::<MONITORINFO>() as u32,
        ..Default::default()
    };
    let _ = unsafe { GetMonitorInfoW(MonitorFromPoint(at, MONITOR_DEFAULTTONEAREST), &mut about) };
    POINT {
        x: (at.x - cell.x / 2).max(about.rcWork.left),
        y: (at.y - cell.y / 2).max(about.rcWork.top),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn recognises_its_own_copy_among_other_files() {
        let copy = |name: &str| is_copy(Path::new(name), Path::new(r"C:\Pikin\фото.jpg"));
        assert!(copy("фото.jpg"));
        assert!(copy("фото (2).jpg"));
        assert!(copy("фото — копия.jpg"));
        assert!(!copy("фото.png"));
        assert!(!copy("другое.jpg"));
    }
}

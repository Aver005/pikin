//! Доска прикрепляется к рабочему столу: Win+D сворачивает обычные окна, а её оставляет.

use windows::{
    Win32::{
        Foundation::{HWND, LPARAM},
        UI::WindowsAndMessaging::{
            EnumWindows, FindWindowExW, GWL_EXSTYLE, GWLP_HWNDPARENT, GetWindowLongPtrW,
            SetWindowLongPtrW, WS_EX_APPWINDOW, WS_EX_TOOLWINDOW,
        },
    },
    core::{BOOL, w},
};

/// Делает рабочий стол владельцем окна и убирает окно из Alt+Tab.
pub fn pin(window: HWND) {
    unsafe {
        let style = GetWindowLongPtrW(window, GWL_EXSTYLE);
        let style = (style | WS_EX_TOOLWINDOW.0 as isize) & !(WS_EX_APPWINDOW.0 as isize);
        SetWindowLongPtrW(window, GWL_EXSTYLE, style);
        if let Some(desktop) = desktop() {
            SetWindowLongPtrW(window, GWLP_HWNDPARENT, desktop.0 as isize);
        }
    }
}

// Ярлыки живут в Progman или в одном из WorkerW, зависит от версии Windows и обоев.
pub fn desktop() -> Option<HWND> {
    unsafe extern "system" fn look(window: HWND, found: LPARAM) -> BOOL {
        let icons = unsafe { FindWindowExW(Some(window), None, w!("SHELLDLL_DefView"), None) };
        if icons.is_err() {
            return true.into();
        }
        unsafe { *(found.0 as *mut Option<HWND>) = Some(window) };
        false.into()
    }
    let mut found: Option<HWND> = None;
    // Остановка перебора на находке приходит как ошибка, поэтому результат не смотрим.
    let _ = unsafe { EnumWindows(Some(look), LPARAM(&raw mut found as isize)) };
    found
}

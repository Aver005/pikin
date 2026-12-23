//! Сочетание клавиш, которое работает из любого окна.

use tauri::AppHandle;
use tauri_plugin_global_shortcut::{GlobalShortcutExt, Shortcut, ShortcutState};

use crate::windows_ui;

/// Меняет `old` на `new`. Не вышло занять новое — старое остаётся на месте.
pub fn set(app: &AppHandle, old: Option<&str>, new: Option<&str>) -> Result<(), String> {
    let keys = app.global_shortcut();
    let new = new.map(parse).transpose()?;
    let old = old
        .and_then(|old| parse(old).ok())
        .filter(|old| keys.is_registered(*old));
    if old == new {
        return Ok(());
    }
    if let Some(new) = new {
        keys.on_shortcut(new, |app, _, event| {
            if event.state() == ShortcutState::Pressed
                && let Err(error) = windows_ui::toggle_peek(app)
            {
                eprintln!("доска не поднялась: {error}");
            }
        })
        .map_err(|_| "это сочетание уже занято другой программой".to_owned())?;
    }
    if let Some(old) = old {
        keys.unregister(old).map_err(|error| error.to_string())?;
    }
    Ok(())
}

fn parse(keys: &str) -> Result<Shortcut, String> {
    let shortcut: Shortcut = keys
        .parse()
        .map_err(|_| "такое сочетание не понимаю".to_owned())?;
    // Одиночная буква перестала бы печататься во всех программах.
    if shortcut.mods.is_empty() {
        return Err("нужна ещё Ctrl, Alt, Shift или Win".into());
    }
    Ok(shortcut)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_what_the_settings_window_sends() {
        for keys in [
            "Ctrl+Alt+Space",
            "Super+Shift+KeyP",
            "Alt+F2",
            "Ctrl+Digit1",
        ] {
            assert!(parse(keys).is_ok(), "{keys}");
        }
        assert!(parse("KeyV").is_err());
        assert!(parse("Ctrl+").is_err());
    }
}

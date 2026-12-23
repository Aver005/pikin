use std::sync::Arc;

use tauri::{
    AppHandle, Manager,
    menu::{CheckMenuItem, Menu, MenuEvent, MenuItem, PredefinedMenuItem},
    tray::TrayIconBuilder,
};
use tauri_plugin_autostart::ManagerExt;

use crate::{commands, engine::Engine, windows_ui};

pub fn create(app: &AppHandle) -> tauri::Result<()> {
    let item = |id: &str, text: &str| MenuItem::with_id(app, id, text, true, None::<&str>);
    let autostart = app.autolaunch().is_enabled().unwrap_or(false);
    let menu = Menu::with_items(
        app,
        &[
            &item("pair", "Подключить телефон")?,
            &item("place", "Выбрать место доски")?,
            &item("folder", "Открыть папку")?,
            &PredefinedMenuItem::separator(app)?,
            &CheckMenuItem::with_id(
                app,
                "autostart",
                "Запускать вместе с Windows",
                true,
                autostart,
                None::<&str>,
            )?,
            &item("quit", "Выйти")?,
        ],
    )?;
    TrayIconBuilder::new()
        .icon(
            app.default_window_icon()
                .expect("значок вшит в программу")
                .clone(),
        )
        .tooltip("Pikin")
        .menu(&menu)
        .on_menu_event(|app, event| {
            if let Err(error) = act(app, &event) {
                eprintln!("меню «{}»: {error}", event.id().as_ref());
            }
        })
        .build(app)?;
    Ok(())
}

fn act(app: &AppHandle, event: &MenuEvent) -> Result<(), Box<dyn std::error::Error>> {
    match event.id().as_ref() {
        "pair" => windows_ui::open_pair(app)?,
        "place" => windows_ui::open_picker(app)?,
        "folder" => {
            let folder = app
                .state::<Arc<Engine>>()
                .settings
                .read(|s| s.folder.clone());
            commands::show_folder(&folder)?;
        }
        "autostart" => {
            let autostart = app.autolaunch();
            if autostart.is_enabled()? {
                autostart.disable()?
            } else {
                autostart.enable()?
            }
        }
        "quit" => app.exit(0),
        _ => {}
    }
    Ok(())
}

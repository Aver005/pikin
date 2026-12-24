mod board;
mod commands;
mod courier;
mod desktop_pin;
mod engine;
mod explorer;
mod file_name;
mod hotkey;
mod identity;
mod incoming;
mod json_file;
mod landing;
mod ledger;
mod outgoing;
mod pairing;
mod pictures;
mod relay;
mod seal;
mod secret;
mod server;
mod settings;
mod thumbs;
mod tray;
mod windows_ui;

use std::{sync::Arc, time::Duration};

use tauri::{AppHandle, Emitter, Manager, RunEvent, async_runtime, http::Response};

use crate::{
    commands::ServerFault,
    engine::{Engine, Event},
    windows_ui::Peek,
};

const SWEEP_EVERY: Duration = Duration::from_secs(60);

pub fn run() {
    rustls::crypto::aws_lc_rs::default_provider()
        .install_default()
        .expect("шифрование ставим один раз");
    tauri::Builder::default()
        .plugin(tauri_plugin_single_instance::init(|app, args, _| {
            // Программа уже работает: второй запуск только просит её показать окно.
            let shown = if args.iter().any(|arg| arg == "--place") {
                windows_ui::open_picker(app)
            } else {
                windows_ui::open_settings(app)
            };
            if let Err(error) = shown {
                eprintln!("окно не открылось: {error}");
            }
        }))
        .plugin(tauri_plugin_autostart::Builder::new().build())
        .plugin(tauri_plugin_global_shortcut::Builder::new().build())
        .manage(Peek::default())
        .invoke_handler(tauri::generate_handler![
            commands::board_items,
            commands::copy_item,
            commands::open_item,
            commands::clear_board,
            commands::toggle_pin,
            commands::drag_item,
            commands::set_name,
            commands::set_hotkey,
            commands::set_relay,
            commands::send_clipboard,
            commands::open_folder,
            commands::invite,
            commands::place_board,
            commands::cancel_picker,
            commands::settings_view,
            commands::choose_folder,
            commands::gather_files,
            commands::set_keep_days,
            commands::set_autostart,
            commands::forget_phone,
            commands::pair_phone,
        ])
        .register_asynchronous_uri_scheme_protocol("thumb", |context, request, responder| {
            let app = context.app_handle().clone();
            let id = request.uri().path().trim_start_matches('/').to_owned();
            async_runtime::spawn_blocking(move || {
                let cache = app.path().app_cache_dir().map(|dir| dir.join("thumbs"));
                let bytes = cache
                    .map_err(std::io::Error::other)
                    .and_then(|cache| thumbs::load(&cache, &app.state::<Arc<Engine>>().board, &id));
                let (status, body) = bytes.map_or((404, Vec::new()), |bytes| (200, bytes));
                let reply = Response::builder()
                    .status(status)
                    .header("content-type", "image/jpeg");
                responder.respond(reply.body(body).expect("заголовки постоянные"));
            });
        })
        .setup(|app| start(app.handle()))
        .build(tauri::generate_context!())
        .expect("программа не собралась")
        .run(|_, event| {
            // Закрыли окно связки — программа живёт дальше в трее.
            if let RunEvent::ExitRequested {
                api, code: None, ..
            } = event
            {
                api.prevent_exit();
            }
        });
}

fn start(app: &AppHandle) -> Result<(), Box<dyn std::error::Error>> {
    let paths = app.path();
    let host = std::env::var("COMPUTERNAME").unwrap_or_else(|_| "Компьютер".into());
    let on_event = app.clone();
    let engine = Arc::new(Engine::open(
        &paths.app_data_dir()?,
        &paths.picture_dir()?,
        host,
        move |event| react(&on_event, event),
    )?);
    app.manage(engine.clone());

    let (port, first_run, hotkey) = engine
        .settings
        .read(|s| (s.port, s.phones.is_empty(), s.hotkey.clone()));
    let fault = match server::listen(port) {
        Ok(listener) => {
            async_runtime::spawn(async move {
                if let Err(error) = server::serve(engine, listener).await {
                    eprintln!("приём остановился: {error}");
                }
            });
            None
        }
        Err(error) => Some(format!("Порт {port} занят другой программой: {error}")),
    };
    app.manage(ServerFault(fault));

    tray::create(app)?;
    windows_ui::open_board(app)?;
    if let Some(keys) = &hotkey
        && let Err(error) = hotkey::set(app, None, Some(keys))
    {
        eprintln!("{keys} не досталась: {error}");
    }
    if first_run {
        windows_ui::open_pair(app)?;
    }
    async_runtime::spawn(courier::run(app.state::<Arc<Engine>>().inner().clone()));
    async_runtime::spawn(tidy(app.clone()));
    Ok(())
}

fn react(app: &AppHandle, event: Event) {
    match event {
        Event::BoardChanged => drop(windows_ui::refresh_board(app)),
        Event::PhoneAdded => drop(app.emit("phone-added", ())),
        Event::RelayChanged => drop(app.emit("relay-changed", ())),
        Event::Outgoing(stage, phone, count) => {
            drop(app.emit(
                "outgoing",
                serde_json::json!({ "stage": stage, "phone": phone, "count": count }),
            ));
        }
        Event::ArrivedAlone(item) => {
            let app = app.clone();
            async_runtime::spawn(async move {
                let id = item.id.clone();
                match commands::copy(&app, item).await {
                    Ok(true) => drop(app.emit("in-clipboard", id)),
                    Ok(false) => {}
                    Err(error) => eprintln!("буфер обмена: {error}"),
                }
            });
        }
    }
}

async fn tidy(app: AppHandle) {
    let engine = app.state::<Arc<Engine>>().inner().clone();
    loop {
        match engine.board.sweep() {
            Ok(true) => drop(windows_ui::refresh_board(&app)),
            Ok(false) => {}
            Err(error) => eprintln!("уборка доски: {error}"),
        }
        if let Ok(cache) = app.path().app_cache_dir() {
            thumbs::sweep(&cache.join("thumbs"), &engine.board);
        }
        let phones = engine
            .settings
            .read(|s| s.phones.iter().map(|p| p.id.clone()).collect::<Vec<_>>());
        if let Err(error) = engine.outgoing.sweep(&phones) {
            eprintln!("уборка очереди: {error}");
        }
        let folder = engine.clone();
        // Корзина Windows бывает медленной, поэтому не в общем потоке.
        let swept =
            async_runtime::spawn_blocking(move || match folder.settings.read(|s| s.keep_days) {
                Some(days) => {
                    folder
                        .ledger
                        .sweep(days, &folder.board.pinned_paths(), explorer::trash)
                }
                None => Ok(()),
            });
        if let Ok(Err(error)) = swept.await {
            eprintln!("уборка папки: {error}");
        }
        tokio::time::sleep(SWEEP_EVERY).await;
    }
}

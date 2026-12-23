//! Три окна: доска, выбор места для неё и связка с телефоном.

use std::{
    io,
    sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
    },
    time::Duration,
};

use tauri::{
    AppHandle, Emitter, Manager, Monitor, PhysicalPosition, PhysicalSize, WebviewUrl,
    WebviewWindow, WebviewWindowBuilder, WindowEvent, async_runtime,
};

use crate::{desktop_pin, engine::Engine, settings::BoardRect};

pub const BOARD: &str = "board";
pub const PAIR: &str = "pair";
const SETTINGS: &str = "settings";
const PICKER: &str = "picker";
const MARGIN: u32 = 32;
const DEFAULT_SIZE: (f64, f64) = (360.0, 440.0);
const MIN_SIDE: u32 = 180;

pub fn open_board(app: &AppHandle) -> tauri::Result<()> {
    let window = page(app, BOARD)
        .title("Pikin")
        .transparent(true)
        .decorations(false)
        .shadow(false)
        .resizable(false)
        .skip_taskbar(true)
        .always_on_bottom(true)
        // Клик по доске не отнимает фокус: курсор остаётся в чате, куда вставляем.
        .focusable(false)
        .focused(false)
        .visible(false)
        .build()?;
    let saved = app
        .state::<Arc<Engine>>()
        .settings
        .read(|settings| settings.board);
    if let Some(rect) = saved
        .filter(|rect| on_screen(app, rect))
        .or_else(|| default_rect(app))
    {
        move_to(&window, rect)?;
    }
    desktop_pin::pin(window.hwnd()?);
    window.show()?;
    refresh_board(app)?;

    // Проводник перезапустился и забрал доску с собой: ставим её заново.
    let app = app.clone();
    window.on_window_event(move |event| {
        if matches!(event, WindowEvent::Destroyed) {
            let app = app.clone();
            async_runtime::spawn(async move {
                tokio::time::sleep(Duration::from_secs(3)).await;
                let again = app.clone();
                let _ = app.run_on_main_thread(move || {
                    if let Err(error) = open_board(&again) {
                        eprintln!("доска не вернулась: {error}");
                    }
                });
            });
        }
    });
    Ok(())
}

pub fn open_pair(app: &AppHandle) -> tauri::Result<()> {
    if let Some(window) = app.get_webview_window(PAIR) {
        window.unminimize()?;
        return window.set_focus();
    }
    let window = page(app, PAIR)
        .title("Pikin: подключить телефон")
        .inner_size(380.0, 540.0)
        .resizable(false)
        .maximizable(false)
        .center()
        .build()?;
    let engine = app.state::<Arc<Engine>>().inner().clone();
    window.on_window_event(move |event| {
        if matches!(event, WindowEvent::Destroyed) {
            engine.pairing.cancel();
        }
    });
    Ok(())
}

pub fn open_settings(app: &AppHandle) -> tauri::Result<()> {
    if let Some(window) = app.get_webview_window(SETTINGS) {
        window.unminimize()?;
        return window.set_focus();
    }
    page(app, SETTINGS)
        .title("Pikin: настройки")
        .inner_size(480.0, 690.0)
        .resizable(false)
        .maximizable(false)
        .center()
        .build()
        .map(drop)
}

/// Поднята ли доска над окнами.
#[derive(Default)]
pub struct Peek(AtomicBool);

pub fn toggle_peek(app: &AppHandle) -> tauri::Result<()> {
    let up = app.state::<Peek>().0.load(Ordering::Relaxed);
    peek(app, !up)
}

pub fn peek(app: &AppHandle, up: bool) -> tauri::Result<()> {
    if app.state::<Peek>().0.swap(up, Ordering::Relaxed) == up {
        return Ok(());
    }
    let Some(board) = app.get_webview_window(BOARD) else {
        return Ok(());
    };
    // Порядок важен: пока включён один край, Windows не пускает к другому.
    if up {
        board.set_always_on_bottom(false)?;
        board.set_always_on_top(true)?;
    } else {
        board.set_always_on_top(false)?;
        board.set_always_on_bottom(true)?;
    }
    app.emit("board-peek", up)
}

/// Сообщает доске о новых файлах. Пустая доска прозрачна и для мыши: под ней могут быть ярлыки.
pub fn refresh_board(app: &AppHandle) -> tauri::Result<()> {
    if let Some(board) = app.get_webview_window(BOARD) {
        let empty = app.state::<Arc<Engine>>().board.items().is_empty();
        board.set_ignore_cursor_events(empty)?;
    }
    app.emit("board-changed", ())
}

/// Накрывает каждый монитор прозрачным листом, на котором мышью обводят место доски.
pub fn open_picker(app: &AppHandle) -> tauri::Result<()> {
    close_picker(app)?;
    for (index, monitor) in app.available_monitors()?.iter().enumerate() {
        let window = page(app, &format!("{PICKER}-{index}"))
            .title("Pikin: место доски")
            .transparent(true)
            .decorations(false)
            .shadow(false)
            .skip_taskbar(true)
            .always_on_top(true)
            .visible(false)
            .build()?;
        window.set_position(*monitor.position())?;
        window.set_size(*monitor.size())?;
        window.show()?;
        window.set_focus()?;
    }
    Ok(())
}

pub fn close_picker(app: &AppHandle) -> tauri::Result<()> {
    app.webview_windows()
        .into_iter()
        .filter(|(label, _)| label.starts_with(PICKER))
        .try_for_each(|(_, window)| window.close())
}

/// `rect` приходит от листа, поэтому отсчитан от угла его монитора.
pub fn place_board(sheet: &WebviewWindow, rect: BoardRect) -> tauri::Result<()> {
    let app = sheet.app_handle();
    let corner = sheet.outer_position()?;
    let rect = BoardRect {
        x: corner.x + rect.x,
        y: corner.y + rect.y,
        width: rect.width.max(MIN_SIDE),
        height: rect.height.max(MIN_SIDE),
    };
    app.state::<Arc<Engine>>()
        .settings
        .update(|settings| settings.board = Some(rect))?;
    close_picker(app)?;
    match app.get_webview_window(BOARD) {
        Some(board) => move_to(&board, rect),
        None => Err(io::Error::other("доски нет").into()),
    }
}

fn page<'a>(app: &'a AppHandle, label: &str) -> WebviewWindowBuilder<'a, tauri::Wry, AppHandle> {
    WebviewWindowBuilder::new(app, label, WebviewUrl::App("index.html".into()))
}

fn move_to(window: &WebviewWindow, rect: BoardRect) -> tauri::Result<()> {
    // Сначала место, потом размер: на границе мониторов Windows меняет масштаб окна.
    window.set_position(PhysicalPosition::new(rect.x, rect.y))?;
    window.set_size(PhysicalSize::new(rect.width, rect.height))
}

fn on_screen(app: &AppHandle, rect: &BoardRect) -> bool {
    let (x, y) = (
        rect.x + rect.width as i32 / 2,
        rect.y + rect.height as i32 / 2,
    );
    app.available_monitors().is_ok_and(|monitors| {
        monitors.iter().any(|monitor| {
            let (at, size) = (monitor.position(), monitor.size());
            (at.x..at.x + size.width as i32).contains(&x)
                && (at.y..at.y + size.height as i32).contains(&y)
        })
    })
}

fn default_rect(app: &AppHandle) -> Option<BoardRect> {
    let monitor = quiet_monitor(app)?;
    let (area, scale) = (monitor.work_area(), monitor.scale_factor());
    let (width, height) = (
        (DEFAULT_SIZE.0 * scale) as u32,
        (DEFAULT_SIZE.1 * scale) as u32,
    );
    let margin = (f64::from(MARGIN) * scale) as u32;
    Some(BoardRect {
        x: area.position.x + area.size.width.saturating_sub(width + margin) as i32,
        y: area.position.y + margin as i32,
        width,
        height,
    })
}

// Ярлыки обычно живут на главном мониторе, поэтому доске лучше на другом.
fn quiet_monitor(app: &AppHandle) -> Option<Monitor> {
    let main = app.primary_monitor().ok()?;
    let is_main = |monitor: &Monitor| {
        main.as_ref()
            .is_some_and(|main| main.position() == monitor.position())
    };
    app.available_monitors()
        .ok()?
        .into_iter()
        .find(|monitor| !is_main(monitor))
        .or(main)
}

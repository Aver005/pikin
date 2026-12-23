//! Что окна могут попросить у программы.

use std::{
    io,
    path::Path,
    process::Command,
    sync::{
        Arc,
        atomic::{AtomicU64, Ordering},
    },
};

use qrcode::{EcLevel, QrCode, render::svg};
use serde::Serialize;
use tauri::{AppHandle, Manager, State, WebviewWindow, async_runtime};

use crate::{
    board::Item,
    engine::Engine,
    pictures,
    settings::BoardRect,
    windows_ui::{self, BOARD},
};

type Reply<T> = Result<T, String>;
type Shared<'a> = State<'a, Arc<Engine>>;

/// Не поднялся приём файлов. Без него QR показывать бессмысленно.
#[derive(Default)]
pub struct ServerFault(pub Option<String>);

#[tauri::command]
pub fn board_items(engine: Shared) -> Vec<Item> {
    engine.board.items()
}

#[tauri::command]
pub async fn copy_item(app: AppHandle, engine: Shared<'_>, id: String) -> Reply<()> {
    let item = engine.board.find(&id).ok_or("файла уже нет")?;
    copy(&app, item).await.map(drop).map_err(tell)
}

/// Двойной щелчок: файл открывает его программа, заметку из одной ссылки — браузер.
#[tauri::command]
pub fn open_item(engine: Shared, id: String) -> Reply<()> {
    let item = engine.board.find(&id).ok_or("файла уже нет")?;
    let link = item
        .text
        .as_deref()
        .map(str::trim)
        .filter(|text| is_link(text));
    let target = link.map_or_else(|| item.path.clone().into_os_string(), Into::into);
    Command::new("explorer")
        .arg(target)
        .spawn()
        .map(drop)
        .map_err(tell)
}

// Только обычные адреса: текст пришёл извне, и другие схемы запустили бы программы.
fn is_link(text: &str) -> bool {
    (text.starts_with("https://") || text.starts_with("http://"))
        && !text.contains(|c: char| c.is_whitespace() || c == '"')
}

#[tauri::command]
pub fn clear_board(app: AppHandle, engine: Shared) -> Reply<()> {
    engine.board.clear().map_err(tell)?;
    windows_ui::refresh_board(&app).map_err(tell)
}

#[tauri::command]
pub fn open_folder(engine: Shared) -> Reply<()> {
    show_folder(&engine.settings.read(|settings| settings.folder.clone())).map_err(tell)
}

#[derive(Serialize)]
pub struct Invite {
    qr: String,
}

#[tauri::command]
pub fn invite(engine: Shared, fault: State<ServerFault>) -> Reply<Invite> {
    if let Some(fault) = &fault.0 {
        return Err(fault.clone());
    }
    let code = QrCode::with_error_correction_level(engine.invite(), EcLevel::L).map_err(tell)?;
    let qr = code
        .render::<svg::Color>()
        .quiet_zone(false)
        .dark_color(svg::Color("currentColor"))
        .light_color(svg::Color("transparent"))
        .build();
    Ok(Invite { qr })
}

#[tauri::command]
pub fn place_board(window: WebviewWindow, rect: BoardRect) -> Reply<()> {
    windows_ui::place_board(&window, rect).map_err(tell)
}

#[tauri::command]
pub fn cancel_picker(app: AppHandle) -> Reply<()> {
    windows_ui::close_picker(&app).map_err(tell)
}

/// Номер последней просьбы скопировать: побеждает она, а не та, что дольше готовилась.
static LAST_COPY: AtomicU64 = AtomicU64::new(0);

pub async fn copy(app: &AppHandle, item: Item) -> io::Result<bool> {
    let turn = LAST_COPY.fetch_add(1, Ordering::SeqCst) + 1;
    let board = app
        .get_webview_window(BOARD)
        .ok_or_else(|| io::Error::other("доски нет"))?;
    let owner = board.hwnd().map_err(io::Error::other)?.0 as isize;
    async_runtime::spawn_blocking(move || {
        pictures::copy(&item, owner, || LAST_COPY.load(Ordering::SeqCst) == turn)
    })
    .await
    .map_err(io::Error::other)?
}

pub fn show_folder(folder: &Path) -> io::Result<()> {
    Command::new("explorer").arg(folder).spawn().map(drop)
}

fn tell(error: impl std::fmt::Display) -> String {
    error.to_string()
}

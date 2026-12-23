//! Что окна могут попросить у программы.

use std::{
    collections::BTreeMap,
    io,
    path::{Path, PathBuf},
    process::Command,
    sync::{
        Arc,
        atomic::{AtomicU64, Ordering},
    },
};

use qrcode::{EcLevel, QrCode, render::svg};
use serde::Serialize;
use tauri::{AppHandle, Emitter, Manager, State, WebviewWindow, async_runtime};
use tauri_plugin_autostart::ManagerExt;

use crate::{
    board::Item,
    courier::{self, Status},
    engine::Engine,
    explorer, hotkey,
    pictures::{self, Clip},
    relay::{self, RelaySettings},
    settings::{BoardRect, Phone},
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
    copy(&app, item).await.map_err(tell)?;
    // Скопировали с поднятой доски — дальше вставлять, и доска только загораживает.
    windows_ui::peek(&app, false).map_err(tell)
}

#[tauri::command]
pub fn toggle_pin(app: AppHandle, engine: Shared, id: String) -> Reply<()> {
    engine.board.toggle_pin(&id).map_err(tell)?;
    windows_ui::refresh_board(&app).map_err(tell)
}

#[tauri::command]
pub fn drag_item(app: AppHandle, engine: Shared, id: String) -> Reply<()> {
    let item = engine.board.find(&id).ok_or("файла уже нет")?;
    let main = app.clone();
    app.run_on_main_thread(move || {
        let Some(board) = main.get_webview_window(BOARD) else {
            return;
        };
        let dragged = board
            .hwnd()
            .map_err(io::Error::other)
            .and_then(|owner| explorer::drag(owner, &item));
        if let Err(error) = dragged {
            eprintln!("не перетащилось: {error}");
        }
        let _ = windows_ui::peek(&main, false);
    })
    .map_err(tell)
}

/// Телефон спрашивает имя каждые несколько секунд, так что на нём оно сменится само.
#[tauri::command]
pub fn set_name(engine: Shared, name: String) -> Reply<()> {
    let name: String = name.trim().chars().take(MAX_NAME).collect();
    if name.is_empty() {
        return Err("имя пустое".into());
    }
    engine
        .settings
        .update(|settings| settings.name = name)
        .map_err(tell)
}

/// Проверяем сразу: неверный ключ должен быть виден здесь, а не потом в метро.
#[tauri::command]
pub async fn set_relay(engine: Shared<'_>, relay: Option<RelaySettings>) -> Reply<()> {
    let relay = match relay {
        Some(RelaySettings { url, key }) => {
            let relay = RelaySettings {
                url: relay::clean_url(&url)?,
                key: key.trim().into(),
            };
            courier::try_out(&relay).await.map_err(tell)?;
            Some(relay)
        }
        None => None,
    };
    let old = engine.links().map_err(tell)?;
    engine.set_relay(relay.clone()).map_err(tell)?;
    if let Some((settings, links)) = old
        && relay.is_none_or(|relay| relay.url != settings.url)
    {
        let links = links.into_iter().map(|(_, link)| link).collect();
        async_runtime::spawn(courier::part(settings, links));
    }
    Ok(())
}

/// Отправляет на телефон то, что сейчас в буфере: текст, файлы или снимок экрана.
#[tauri::command]
pub async fn send_clipboard(app: AppHandle, engine: Shared<'_>) -> Reply<()> {
    let phone = engine.receiver().ok_or("сначала подключи телефон")?;
    let board = app.get_webview_window(BOARD).ok_or("доски нет")?;
    let owner = board.hwnd().map_err(tell)?.0 as isize;
    let engine = engine.inner().clone();
    blocking(move || {
        let count = match pictures::read_clipboard(owner)? {
            Some(Clip::Files(paths)) => queue_files(&engine, &phone, &paths)?,
            Some(Clip::Text(text)) => {
                engine
                    .outgoing
                    .add_draft(&phone.id, "Текст.txt", text.as_bytes(), true)?;
                1
            }
            Some(Clip::Picture(png)) => {
                engine
                    .outgoing
                    .add_draft(&phone.id, "Снимок с компа.png", &png, false)?;
                1
            }
            None => return Err(io::Error::other("в буфере пусто")),
        };
        engine.sending(&phone, count);
        Ok(())
    })
    .await
}

pub fn send_files(app: &AppHandle, paths: &[PathBuf]) {
    let engine = app.state::<Arc<Engine>>();
    let sent = match engine.receiver() {
        Some(phone) => queue_files(&engine, &phone, paths)
            .map(|count| engine.sending(&phone, count))
            .map_err(tell),
        None => Err("сначала подключи телефон".to_owned()),
    };
    if let Err(error) = sent {
        let _ = app.emit("outgoing-failed", error);
    }
}

/// Берёт всё, что можно. Папка среди файлов остальным не мешает.
fn queue_files(engine: &Engine, phone: &Phone, paths: &[PathBuf]) -> io::Result<usize> {
    let results = paths
        .iter()
        .map(|path| engine.outgoing.add_file(&phone.id, path));
    let (added, refused): (Vec<_>, Vec<_>) = results.partition(Result::is_ok);
    match refused.into_iter().next() {
        Some(Err(error)) if added.is_empty() => Err(error),
        _ => Ok(added.len()),
    }
}

#[tauri::command]
pub fn set_hotkey(app: AppHandle, engine: Shared, keys: Option<String>) -> Reply<()> {
    let old = engine.settings.read(|settings| settings.hotkey.clone());
    hotkey::set(&app, old.as_deref(), keys.as_deref())?;
    engine
        .settings
        .update(|settings| settings.hotkey = keys)
        .map_err(tell)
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
    show_folder(&engine.folder()).map_err(tell)
}

const MAX_NAME: usize = 40;
const KEEP_CHOICES: [u32; 3] = [1, 7, 30];

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SettingsView {
    name: String,
    hotkey: Option<String>,
    folder: PathBuf,
    /// Выбранная папка недоступна, пока принимаем в `folder`.
    missing_folder: Option<PathBuf>,
    keep_days: Option<u32>,
    /// Сколько файлов уйдёт в корзину сразу, если выбрать срок.
    due: BTreeMap<u32, usize>,
    left_behind: LeftBehind,
    autostart: bool,
    phones: Vec<PhoneView>,
    relay: RelayView,
}

#[derive(Serialize)]
struct RelayView {
    url: Option<String>,
    status: &'static str,
    /// Почему не вышло, словами.
    fault: Option<String>,
}

impl RelayView {
    fn of(settings: Option<&RelaySettings>, status: Status) -> Self {
        let (status, fault) = match status {
            Status::Off => ("off", None),
            Status::Connecting => ("connecting", None),
            Status::Online => ("online", None),
            Status::Failed(fault) => ("failed", Some(fault)),
        };
        Self {
            url: settings.map(|relay| relay.url.clone()),
            status,
            fault,
        }
    }
}

#[derive(Serialize)]
struct LeftBehind {
    count: usize,
    bytes: u64,
}

#[derive(Serialize)]
struct PhoneView {
    id: String,
    name: String,
}

#[tauri::command]
pub fn settings_view(app: AppHandle, engine: Shared) -> SettingsView {
    let (settings, folder) = (engine.settings.get(), engine.folder());
    let left = engine.ledger.outside(&folder);
    SettingsView {
        relay: RelayView::of(settings.relay.as_ref(), engine.relay_status()),
        name: settings.name,
        hotkey: settings.hotkey,
        missing_folder: (settings.folder != folder).then_some(settings.folder),
        keep_days: settings.keep_days,
        due: KEEP_CHOICES
            .map(|days| (days, engine.ledger.older_than(days)))
            .into(),
        left_behind: LeftBehind {
            count: left.len(),
            bytes: left.iter().map(|(_, size)| size).sum(),
        },
        autostart: app.autolaunch().is_enabled().unwrap_or(false),
        phones: settings
            .phones
            .into_iter()
            .map(|p| PhoneView {
                id: p.id,
                name: p.name,
            })
            .collect(),
        folder,
    }
}

#[tauri::command]
pub async fn choose_folder(window: WebviewWindow, engine: Shared<'_>) -> Reply<()> {
    let (owner, start) = (window.hwnd().map_err(tell)?.0 as isize, engine.folder());
    let engine = engine.inner().clone();
    blocking(move || match explorer::pick_folder(owner, &start)? {
        Some(chosen) => engine.change_folder(chosen),
        None => Ok(()),
    })
    .await
}

#[tauri::command]
pub async fn gather_files(app: AppHandle, engine: Shared<'_>) -> Reply<()> {
    let engine = engine.inner().clone();
    let result = blocking(move || engine.gather()).await;
    // Даже при ошибке часть файлов уже переехала.
    windows_ui::refresh_board(&app).map_err(tell)?;
    result
}

#[tauri::command]
pub fn set_keep_days(engine: Shared, days: Option<u32>) -> Reply<()> {
    if days.is_some_and(|days| !KEEP_CHOICES.contains(&days)) {
        return Err("такого срока нет".into());
    }
    engine
        .settings
        .update(|settings| settings.keep_days = days)
        .map_err(tell)
}

#[tauri::command]
pub fn set_autostart(app: AppHandle, on: bool) -> Reply<()> {
    let autostart = app.autolaunch();
    if on {
        autostart.enable()
    } else {
        autostart.disable()
    }
    .map_err(tell)
}

#[tauri::command]
pub fn forget_phone(engine: Shared, id: String) -> Reply<()> {
    let link = engine.settings.read(|settings| {
        let phone = settings.phones.iter().find(|phone| phone.id == id)?;
        settings.relay.clone().zip(phone.link.clone())
    });
    engine.forget_phone(&id).map_err(tell)?;
    if let Some((relay, link)) = link {
        async_runtime::spawn(courier::part(relay, vec![link]));
    }
    Ok(())
}

#[tauri::command]
pub fn pair_phone(app: AppHandle) -> Reply<()> {
    // Окно создаёт главный поток, а команда пришла из другого.
    let main = app.clone();
    app.run_on_main_thread(move || {
        if let Err(error) = windows_ui::open_pair(&main) {
            eprintln!("окно связки: {error}");
        }
    })
    .map_err(tell)
}

async fn blocking(work: impl FnOnce() -> io::Result<()> + Send + 'static) -> Reply<()> {
    async_runtime::spawn_blocking(work)
        .await
        .map_err(tell)?
        .map_err(tell)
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

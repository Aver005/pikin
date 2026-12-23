//! Всё, что программа умеет без окон. Окна узнают о событиях через `emit`.

use std::{
    fs::File,
    io::{self, Read},
    net::{IpAddr, Ipv4Addr},
    path::{Path, PathBuf},
};

use tauri::Url;

use crate::{
    board::{Board, Item, Kind, now_ms},
    identity::Identity,
    incoming::{FileMeta, Incoming},
    json_file::JsonFile,
    pairing::Pairing,
    secret,
    settings::{Phone, Settings},
};

const EXCERPT: usize = 600;

pub enum Event {
    BoardChanged,
    /// Прилетел одиночный файл: его кладём в буфер обмена.
    ArrivedAlone(Item),
    PhoneAdded,
}

pub struct Engine {
    pub settings: JsonFile<Settings>,
    pub board: Board,
    pub identity: Identity,
    pub incoming: Incoming,
    pub pairing: Pairing,
    emit: Box<dyn Fn(Event) + Send + Sync>,
}

impl Engine {
    pub fn open(
        data: &Path,
        pictures: &Path,
        host: String,
        emit: impl Fn(Event) + Send + Sync + 'static,
    ) -> io::Result<Self> {
        let settings = JsonFile::open(data.join("settings.json"), || {
            Settings::fresh(host, pictures.join("Pikin"))
        })?;
        Ok(Self {
            incoming: Incoming::open(settings.get().folder)?,
            board: Board::open(data.join("board.json"))?,
            identity: Identity::open(data)?,
            pairing: Pairing::default(),
            settings,
            emit: Box::new(emit),
        })
    }

    /// Ссылка для QR: где искать комп, какому сертификату верить и одноразовый код.
    pub fn invite(&self) -> String {
        let settings = self.settings.get();
        let mut url = Url::parse("pikin://pair").expect("адрес постоянный");
        url.query_pairs_mut()
            .append_pair("v", "1")
            .append_pair("id", &settings.device_id)
            .append_pair("name", &settings.name)
            .append_pair("at", &addresses(settings.port).join(","))
            .append_pair("cert", &self.identity.fingerprint)
            .append_pair("code", &self.pairing.offer());
        url.into()
    }

    /// Меняет одноразовый код на постоянный ключ. Повторная связка заменяет прежний ключ.
    pub fn pair(&self, code: &str, id: String, name: String) -> io::Result<Option<String>> {
        let token = secret::random();
        let phone = Phone {
            id,
            name,
            token_hash: secret::hash(&token),
        };
        let paired = self.pairing.redeem(code, || {
            self.settings.update(|settings| {
                settings.phones.retain(|old| old.id != phone.id);
                settings.phones.push(phone);
            })
        })?;
        if paired.is_none() {
            return Ok(None);
        }
        (self.emit)(Event::PhoneAdded);
        Ok(Some(token))
    }

    pub fn knows(&self, token: &str) -> bool {
        let hash = secret::hash(token);
        self.settings
            .read(|settings| settings.phones.iter().any(|phone| phone.token_hash == hash))
    }

    pub fn arrived(&self, id: &str, meta: &FileMeta, path: PathBuf) -> io::Result<()> {
        let name = path
            .file_name()
            .unwrap_or_default()
            .to_string_lossy()
            .into_owned();
        let kind = if meta.note {
            Kind::Note
        } else {
            kind_of(&name)
        };
        let text = if meta.note {
            Some(excerpt(&path)?)
        } else {
            None
        };
        let size = meta.size;
        let item = Item {
            id: id.into(),
            name,
            path,
            kind,
            received_at: now_ms(),
            size,
            text,
        };
        self.board.add(item.clone())?;
        (self.emit)(Event::BoardChanged);
        if meta.batch_size == 1 {
            (self.emit)(Event::ArrivedAlone(item));
        }
        Ok(())
    }
}

/// Первые строки заметки. Читаем с запасом на кириллицу, хвост с оборванной буквой отбрасываем.
fn excerpt(path: &Path) -> io::Result<String> {
    let mut start = Vec::new();
    File::open(path)?
        .take(EXCERPT as u64 * 4)
        .read_to_end(&mut start)?;
    let text = String::from_utf8_lossy(&start);
    Ok(text
        .trim_start_matches('\u{feff}')
        .chars()
        .take(EXCERPT)
        .collect())
}

fn kind_of(name: &str) -> Kind {
    let ext = name
        .rsplit_once('.')
        .map(|(_, ext)| ext.to_ascii_lowercase());
    match ext.as_deref() {
        Some(
            "jpg" | "jpeg" | "png" | "webp" | "gif" | "heic" | "heif" | "avif" | "bmp" | "dng",
        ) => Kind::Image,
        Some("mp4" | "mov" | "mkv" | "webm" | "3gp" | "avi") => Kind::Video,
        _ => Kind::File,
    }
}

/// Домашние адреса компа. Сначала 192.168: остальные частные сети чаще виртуальные.
pub fn addresses(port: u16) -> Vec<String> {
    let mut found: Vec<Ipv4Addr> = if_addrs::get_if_addrs()
        .unwrap_or_default()
        .into_iter()
        .filter_map(|face| match face.ip() {
            IpAddr::V4(ip) if ip.is_private() => Some(ip),
            _ => None,
        })
        .collect();
    found.sort_by_key(|ip| match ip.octets()[0] {
        192 => 0,
        10 => 1,
        _ => 2,
    });
    found.dedup();
    found.into_iter().map(|ip| format!("{ip}:{port}")).collect()
}

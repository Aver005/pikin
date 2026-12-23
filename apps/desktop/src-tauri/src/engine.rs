//! Всё, что программа умеет без окон. Окна узнают о событиях через `emit`.

use std::{
    fs::File,
    io::{self, Read},
    net::{IpAddr, Ipv4Addr},
    path::{Path, PathBuf},
    sync::{Arc, Mutex, RwLock},
};

use tauri::Url;
use tokio::sync::Notify;

use crate::{
    board::{Board, Item, Kind, now_ms},
    courier::Status,
    identity::Identity,
    incoming::{FileMeta, Incoming},
    json_file::JsonFile,
    ledger::Ledger,
    outgoing::{Outgoing, Parcel},
    pairing::Pairing,
    relay::{Link, RelaySettings},
    secret,
    settings::{Phone, Settings},
};

const EXCERPT: usize = 600;

pub enum Event {
    BoardChanged,
    /// Прилетел одиночный файл: его кладём в буфер обмена.
    ArrivedAlone(Item),
    PhoneAdded,
    /// Что происходит с отправкой на телефон: этап, имя телефона, сколько файлов.
    Outgoing(Stage, String, usize),
    RelayChanged,
}

#[derive(Clone, Copy, serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub enum Stage {
    Flying,
    Landed,
    /// Телефон не нашёлся дома, посылка ждёт его на сервере.
    Stored,
}

/// Телефон и его связка на сервере.
pub type Links = Vec<(String, Link)>;

pub struct Engine {
    pub settings: JsonFile<Settings>,
    pub board: Board,
    pub identity: Identity,
    pub ledger: Ledger,
    incoming: RwLock<Arc<Incoming>>,
    pub pairing: Pairing,
    pub outgoing: Outgoing,
    pub outgoing_added: Notify,
    pub relay_changed: Notify,
    relay_status: Mutex<Status>,
    last_seen: Mutex<Option<String>>,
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
        let (folder, home) = (settings.get().folder, pictures.join("Pikin"));
        // Диск с папкой отключили — принимаем в обычную, а не отказываемся работать.
        let incoming = Incoming::open(folder.clone()).or_else(|error| {
            eprintln!("{} недоступна: {error}", folder.display());
            Incoming::open(home.clone())
        })?;
        Ok(Self {
            ledger: Ledger::open(data.join("ledger.json"), Some(&home))?,
            incoming: RwLock::new(Arc::new(incoming)),
            board: Board::open(data.join("board.json"))?,
            identity: Identity::open(data)?,
            pairing: Pairing::default(),
            outgoing: Outgoing::open(data)?,
            outgoing_added: Notify::new(),
            relay_changed: Notify::new(),
            relay_status: Mutex::new(Status::Off),
            last_seen: Mutex::default(),
            settings,
            emit: Box::new(emit),
        })
    }

    pub fn incoming(&self) -> Arc<Incoming> {
        self.incoming.read().unwrap().clone()
    }

    pub fn folder(&self) -> PathBuf {
        self.incoming().folder().into()
    }

    /// Новая папка для присланного. Начатые передачи спокойно закончатся в прежней.
    pub fn change_folder(&self, chosen: PathBuf) -> io::Result<()> {
        // Выбрали диск целиком: сыпать файлы прямо в корень никто не хотел.
        let folder = if chosen.parent().is_none() {
            chosen.join("Pikin")
        } else {
            chosen
        };
        let incoming = Incoming::open(folder.clone())?;
        self.settings.update(|settings| settings.folder = folder)?;
        *self.incoming.write().unwrap() = Arc::new(incoming);
        Ok(())
    }

    /// Переносит принятое из прежних папок в нынешнюю.
    pub fn gather(&self) -> io::Result<()> {
        let incoming = self.incoming();
        for (from, _) in self.ledger.outside(incoming.folder()) {
            let to = incoming.adopt(&from)?;
            self.ledger.moved(&from, &to)?;
            self.board.moved(&from, &to)?;
        }
        Ok(())
    }

    pub fn forget_phone(&self, id: &str) -> io::Result<()> {
        self.settings
            .update(|settings| settings.phones.retain(|phone| phone.id != id))?;
        self.relay_changed.notify_one();
        Ok(())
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
            link: None,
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
        self.relay_changed.notify_one();
        (self.emit)(Event::PhoneAdded);
        Ok(Some(token))
    }

    /// Телефон, которому принадлежит этот ключ.
    pub fn phone_by(&self, token: &str) -> Option<Phone> {
        let hash = secret::hash(token);
        let phone = self.settings.read(|settings| {
            settings
                .phones
                .iter()
                .find(|phone| phone.token_hash == hash)
                .cloned()
        });
        if let Some(phone) = &phone {
            *self.last_seen.lock().unwrap() = Some(phone.id.clone());
        }
        phone
    }

    /// Кому слать с доски: тому, кто был на связи последним.
    pub fn receiver(&self) -> Option<Phone> {
        let last = self.last_seen.lock().unwrap().clone();
        self.settings.read(|settings| {
            let seen = settings
                .phones
                .iter()
                .find(|phone| Some(&phone.id) == last.as_ref());
            seen.or(settings.phones.last()).cloned()
        })
    }

    /// Сервер и связки со всеми телефонами. Кому связки не хватает, тому заводим.
    pub fn links(&self) -> io::Result<Option<(RelaySettings, Links)>> {
        if self
            .settings
            .read(|settings| settings.phones.iter().any(|phone| phone.link.is_none()))
        {
            self.settings.update(|settings| {
                for phone in &mut settings.phones {
                    phone.link.get_or_insert_with(Link::fresh);
                }
            })?;
        }
        Ok(self.settings.read(|settings| {
            let links = settings.phones.iter();
            let links = links.filter_map(|phone| Some((phone.id.clone(), phone.link.clone()?)));
            Some((settings.relay.clone()?, links.collect()))
        }))
    }

    pub fn set_relay(&self, relay: Option<RelaySettings>) -> io::Result<()> {
        self.settings.update(|settings| settings.relay = relay)?;
        self.relay_changed.notify_one();
        Ok(())
    }

    pub fn relay_status(&self) -> Status {
        self.relay_status.lock().unwrap().clone()
    }

    pub fn set_relay_status(&self, status: Status) {
        let old = std::mem::replace(&mut *self.relay_status.lock().unwrap(), status.clone());
        if old != status {
            (self.emit)(Event::RelayChanged);
        }
    }

    /// Поставили посылку в очередь на телефон.
    pub fn sending(&self, phone: &Phone, count: usize) {
        self.outgoing_added.notify_one();
        (self.emit)(Event::Outgoing(Stage::Flying, phone.name.clone(), count));
    }

    /// Телефон забрал файл сам.
    pub fn delivered(&self, phone: &Phone, id: &str) -> io::Result<()> {
        self.outgoing.finish(id)?;
        if self.outgoing.waiting(&phone.id).is_empty() {
            (self.emit)(Event::Outgoing(Stage::Landed, phone.name.clone(), 0));
        }
        Ok(())
    }

    /// Файл теперь ждёт телефон на сервере.
    pub fn handed_over(&self, parcel: &Parcel) {
        if let Err(error) = self.outgoing.finish(&parcel.id) {
            eprintln!("очередь на телефон: {error}");
        }
        let left = self.outgoing.waiting(&parcel.phone).len();
        let phones = self.settings.read(|settings| settings.phones.clone());
        if let Some(phone) = phones
            .into_iter()
            .find(|phone| phone.id == parcel.phone && left == 0)
        {
            (self.emit)(Event::Outgoing(Stage::Stored, phone.name, 0));
        }
    }

    pub fn arrived(&self, id: &str, meta: &FileMeta, path: PathBuf, ours: bool) -> io::Result<()> {
        self.ledger.add(&path, ours)?;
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
            pinned: false,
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn moving_the_folder_takes_received_files_along() {
        let dir = tempfile::tempdir().unwrap();
        let engine =
            Engine::open(&dir.path().join("data"), dir.path(), "Комп".into(), |_| {}).unwrap();
        let old = engine.folder();
        let photo = old.join("a.jpg");
        std::fs::write(&photo, "фото").unwrap();
        std::fs::write(old.join("чужое.txt"), "моё").unwrap();
        let meta = FileMeta {
            name: "a.jpg".into(),
            size: 8,
            taken_at: None,
            batch_size: 2,
            note: false,
        };
        engine
            .arrived("transfer-1", &meta, photo.clone(), true)
            .unwrap();

        let new = dir.path().join("Новая");
        engine.change_folder(new.clone()).unwrap();
        assert_eq!(engine.settings.get().folder, new);
        assert_eq!(engine.ledger.outside(&new).len(), 1);
        engine.gather().unwrap();

        assert!(new.join("a.jpg").exists() && !photo.exists());
        assert!(old.join("чужое.txt").exists());
        assert_eq!(engine.board.items()[0].path, new.join("a.jpg"));
        assert!(engine.ledger.outside(&new).is_empty());
    }

    #[test]
    fn missing_disk_does_not_stop_the_program() {
        let dir = tempfile::tempdir().unwrap();
        let data = dir.path().join("data");
        let open = || Engine::open(&data, dir.path(), "Комп".into(), |_| {}).unwrap();
        // Файл на месте папки мешает так же, как отключённый диск.
        let blocked = dir.path().join("занято");
        std::fs::write(&blocked, "").unwrap();
        open()
            .settings
            .update(|settings| settings.folder = blocked.join("Pikin"))
            .unwrap();
        assert_eq!(open().folder(), dir.path().join("Pikin"));
    }
}

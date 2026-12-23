use std::path::PathBuf;

use serde::{Deserialize, Serialize};

use crate::{
    relay::{Link, RelaySettings},
    secret,
};

pub const DEFAULT_PORT: u16 = 47800;

#[derive(Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Settings {
    pub device_id: String,
    pub name: String,
    pub port: u16,
    pub folder: PathBuf,
    pub board: Option<BoardRect>,
    pub phones: Vec<Phone>,
    /// Сколько дней хранить присланное. `None` — всегда.
    #[serde(default)]
    pub keep_days: Option<u32>,
    /// Сочетание, поднимающее доску над окнами.
    #[serde(default = "default_hotkey")]
    pub hotkey: Option<String>,
    #[serde(default)]
    pub relay: Option<RelaySettings>,
}

// Win+V и соседние заняты самой Windows, Ctrl+Shift+Space — редакторами кода.
fn default_hotkey() -> Option<String> {
    Some("Ctrl+Alt+Space".into())
}

/// Место доски в физических пикселях: логические на двух мониторах с разным масштабом врут.
#[derive(Clone, Copy, Debug, PartialEq, Serialize, Deserialize)]
pub struct BoardRect {
    pub x: i32,
    pub y: i32,
    pub width: u32,
    pub height: u32,
}

/// Ключ телефона хранится хешем: чужой, прочитавший настройки, не сможет слать файлы.
#[derive(Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Phone {
    pub id: String,
    pub name: String,
    pub token_hash: String,
    /// Связка на сервере. Появляется, когда сервер задан.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub link: Option<Link>,
}

impl Settings {
    pub fn fresh(name: String, folder: PathBuf) -> Self {
        Self {
            device_id: secret::random(),
            name,
            port: DEFAULT_PORT,
            folder,
            board: None,
            phones: Vec::new(),
            keep_days: None,
            hotkey: default_hotkey(),
            relay: None,
        }
    }
}

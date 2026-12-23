//! Что лежит на доске. Доска забывает файлы через сутки, сами файлы остаются в папке.

use std::{
    collections::VecDeque,
    io,
    path::{Path, PathBuf},
    time::{SystemTime, UNIX_EPOCH},
};

use serde::{Deserialize, Serialize};

use crate::json_file::JsonFile;

const LIFETIME_MS: u64 = 24 * 60 * 60 * 1000;
const REMEMBERED: usize = 2000;

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Item {
    pub id: String,
    pub name: String,
    pub path: PathBuf,
    pub kind: Kind,
    pub received_at: u64,
    #[serde(default)]
    pub size: u64,
    /// Начало заметки для карточки. Целиком текст лежит в файле.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub text: Option<String>,
}

#[derive(Clone, Copy, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum Kind {
    Image,
    Video,
    Note,
    File,
}

#[derive(Clone, Default, Serialize, Deserialize)]
pub struct State {
    items: VecDeque<Item>,
    /// Принятые передачи: телефон мог не получить ответ и спросить ещё раз.
    done: VecDeque<String>,
}

pub struct Board(JsonFile<State>);

impl Board {
    pub fn open(path: PathBuf) -> io::Result<Self> {
        JsonFile::open(path, State::default).map(Self)
    }

    pub fn add(&self, item: Item) -> io::Result<()> {
        self.0.update(|state| {
            state.done.push_front(item.id.clone());
            state.done.truncate(REMEMBERED);
            // Тот же файл прислали ещё раз: поднимаем наверх, а не кладём второй.
            state.items.retain(|old| old.path != item.path);
            state.items.push_front(item);
        })
    }

    pub fn is_done(&self, id: &str) -> bool {
        self.0
            .read(|state| state.done.iter().any(|done| done == id))
    }

    pub fn items(&self) -> Vec<Item> {
        let now = now_ms();
        self.0.read(|state| {
            state
                .items
                .iter()
                .filter(|item| is_fresh(item, now) && item.path.exists())
                .cloned()
                .collect()
        })
    }

    pub fn find(&self, id: &str) -> Option<Item> {
        self.0
            .read(|state| state.items.iter().find(|item| item.id == id).cloned())
    }

    pub fn moved(&self, from: &Path, to: &Path) -> io::Result<()> {
        self.0.update(|state| {
            for item in state.items.iter_mut().filter(|item| item.path == from) {
                item.path = to.into();
            }
        })
    }

    pub fn clear(&self) -> io::Result<()> {
        self.0.update(|state| state.items.clear())
    }

    /// Убирает просроченное. Возвращает, изменилось ли что-то на экране.
    pub fn sweep(&self) -> io::Result<bool> {
        let now = now_ms();
        if self
            .0
            .read(|state| state.items.iter().all(|item| is_fresh(item, now)))
        {
            return Ok(false);
        }
        self.0
            .update(|state| state.items.retain(|item| is_fresh(item, now)))?;
        Ok(true)
    }
}

fn is_fresh(item: &Item, now: u64) -> bool {
    now.saturating_sub(item.received_at) < LIFETIME_MS
}

pub fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| d.as_millis() as u64)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn board() -> (tempfile::TempDir, Board) {
        let dir = tempfile::tempdir().unwrap();
        let board = Board::open(dir.path().join("board.json")).unwrap();
        (dir, board)
    }

    fn item(dir: &tempfile::TempDir, id: &str, name: &str, received_at: u64) -> Item {
        let path = dir.path().join(name);
        std::fs::write(&path, name).unwrap();
        Item {
            id: id.into(),
            name: name.into(),
            path,
            kind: Kind::Image,
            received_at,
            size: 1,
            text: None,
        }
    }

    #[test]
    fn newest_goes_first_and_repeats_do_not_pile_up() {
        let (dir, board) = board();
        board.add(item(&dir, "1", "a.jpg", now_ms())).unwrap();
        board.add(item(&dir, "2", "b.jpg", now_ms())).unwrap();
        board.add(item(&dir, "3", "a.jpg", now_ms())).unwrap();
        let ids: Vec<_> = board.items().into_iter().map(|i| i.id).collect();
        assert_eq!(ids, ["3", "2"]);
        assert!(board.is_done("1"));
    }

    #[test]
    fn forgets_after_a_day_but_keeps_the_file() {
        let (dir, board) = board();
        let old = item(&dir, "1", "a.jpg", now_ms() - LIFETIME_MS);
        board.add(old.clone()).unwrap();
        assert!(board.items().is_empty());
        assert!(board.sweep().unwrap());
        assert!(!board.sweep().unwrap());
        assert!(old.path.exists() && board.is_done("1"));
    }

    #[test]
    fn hides_files_removed_from_the_folder() {
        let (dir, board) = board();
        let it = item(&dir, "1", "a.jpg", now_ms());
        board.add(it.clone()).unwrap();
        std::fs::remove_file(it.path).unwrap();
        assert!(board.items().is_empty());
    }
}

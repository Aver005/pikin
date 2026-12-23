//! Опись принятого. Удаляем и переносим только то, что в ней записано: в папке могут лежать
//! и чужие файлы, если владелец выбрал не пустую.

use std::{
    fs, io,
    path::{Path, PathBuf},
    time::UNIX_EPOCH,
};

use serde::{Deserialize, Serialize};

use crate::{board::now_ms, json_file::JsonFile};

const DAY_MS: u64 = 24 * 60 * 60 * 1000;

#[derive(Clone, Debug, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Entry {
    path: PathBuf,
    received_at: u64,
    size: u64,
    modified: u64,
}

impl Entry {
    fn of(path: &Path, received_at: u64) -> io::Result<Self> {
        let (size, modified) = stamp(path)?;
        Ok(Self {
            path: path.into(),
            received_at,
            size,
            modified,
        })
    }

    /// Файл правили после приёма — значит, он уже рабочий, а не присланный.
    fn is_untouched(&self) -> bool {
        stamp(&self.path).is_ok_and(|now| now == (self.size, self.modified))
    }
}

pub struct Ledger(JsonFile<Vec<Entry>>);

impl Ledger {
    /// Описи раньше не было. `own` — папка, где кроме Pikin никто не живёт: её файлы вносим.
    pub fn open(path: PathBuf, own: Option<&Path>) -> io::Result<Self> {
        JsonFile::open(path, || own.map(import).unwrap_or_default()).map(Self)
    }

    /// `ours` — файл положили мы. Чужой, с которым присланный совпал, в опись не попадает.
    pub fn add(&self, path: &Path, ours: bool) -> io::Result<()> {
        let entry = Entry::of(path, now_ms())?;
        self.0.update(|entries| {
            let known = entries.iter().position(|old| old.path == path);
            if let Some(index) = known {
                entries[index] = entry;
            } else if ours {
                entries.push(entry);
            }
        })
    }

    pub fn older_than(&self, days: u32) -> usize {
        self.expired(days).len()
    }

    /// Убирает просроченное через `trash`. Правленое владельцем не трогает и забывает,
    /// закреплённое на доске (`pinned`) оставляет до открепления.
    pub fn sweep(
        &self,
        days: u32,
        pinned: &[PathBuf],
        trash: impl Fn(&Path) -> io::Result<()>,
    ) -> io::Result<()> {
        let mut expired = self.expired(days);
        expired.retain(|entry| !pinned.contains(&entry.path));
        if expired.is_empty() {
            return Ok(());
        }
        let mut settled = Vec::new();
        for entry in expired {
            if entry.is_untouched() {
                if let Err(error) = trash(&entry.path) {
                    eprintln!("не убрали {}: {error}", entry.path.display());
                    continue;
                }
            }
            settled.push(entry.path);
        }
        self.0
            .update(|entries| entries.retain(|entry| !settled.contains(&entry.path)))
    }

    /// Принятое, что лежит не в этой папке: осталось после смены.
    pub fn outside(&self, folder: &Path) -> Vec<(PathBuf, u64)> {
        self.0.read(|entries| {
            entries
                .iter()
                .filter(|entry| entry.path.parent() != Some(folder) && entry.path.is_file())
                .map(|entry| (entry.path.clone(), entry.size))
                .collect()
        })
    }

    pub fn moved(&self, from: &Path, to: &Path) -> io::Result<()> {
        self.0.update(|entries| {
            if let Some(entry) = entries.iter_mut().find(|entry| entry.path == from) {
                entry.path = to.into();
            }
        })
    }

    fn expired(&self, days: u32) -> Vec<Entry> {
        let limit = now_ms().saturating_sub(u64::from(days) * DAY_MS);
        self.0.read(|entries| {
            entries
                .iter()
                .filter(|entry| entry.received_at < limit)
                .cloned()
                .collect()
        })
    }
}

fn stamp(path: &Path) -> io::Result<(u64, u64)> {
    let about = fs::metadata(path)?;
    let modified = about
        .modified()?
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default();
    Ok((about.len(), modified.as_millis() as u64))
}

// Дата изменения у снимков — дата съёмки. Когда файл прилетел, помнит только дата создания.
fn import(folder: &Path) -> Vec<Entry> {
    let files = fs::read_dir(folder).into_iter().flatten().flatten();
    files
        .filter(|file| file.path().is_file())
        .filter_map(|file| {
            let created = file.metadata().ok()?.created().ok()?;
            let at = created.duration_since(UNIX_EPOCH).ok()?.as_millis() as u64;
            Entry::of(&file.path(), at).ok()
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use std::cell::RefCell;

    use super::*;

    struct Desk {
        dir: tempfile::TempDir,
        ledger: Ledger,
        trashed: RefCell<Vec<String>>,
        pinned: Vec<PathBuf>,
    }

    impl Desk {
        fn new() -> Self {
            let dir = tempfile::tempdir().unwrap();
            let ledger = Ledger::open(dir.path().join("ledger.json"), None).unwrap();
            Self {
                dir,
                ledger,
                trashed: RefCell::default(),
                pinned: Vec::new(),
            }
        }

        fn file(&self, name: &str) -> PathBuf {
            let path = self.dir.path().join(name);
            fs::write(&path, name).unwrap();
            path
        }

        fn received(&self, name: &str, days_ago: u64) -> PathBuf {
            let path = self.file(name);
            self.ledger.add(&path, true).unwrap();
            let age = days_ago * DAY_MS + 1000;
            self.ledger
                .0
                .update(|all| all.last_mut().unwrap().received_at -= age)
                .unwrap();
            path
        }

        fn sweep(&self, days: u32) -> Vec<String> {
            let trash = |path: &Path| {
                let name = path.file_name().unwrap().to_string_lossy().into_owned();
                self.trashed.borrow_mut().push(name);
                fs::remove_file(path)
            };
            self.ledger.sweep(days, &self.pinned, trash).unwrap();
            self.trashed.take()
        }
    }

    #[test]
    fn only_old_received_files_go() {
        let desk = Desk::new();
        desk.received("старое.jpg", 8);
        desk.received("свежее.jpg", 2);
        desk.file("чужое.jpg");
        assert_eq!(desk.ledger.older_than(7), 1);
        assert_eq!(desk.sweep(7), ["старое.jpg"]);
        assert!(desk.sweep(7).is_empty());
        assert_eq!(desk.sweep(1), ["свежее.jpg"]);
        assert!(desk.dir.path().join("чужое.jpg").exists());
    }

    #[test]
    fn edited_file_stays_for_good() {
        let desk = Desk::new();
        let path = desk.received("отчёт.docx", 30);
        fs::write(&path, "дописал своё").unwrap();
        assert!(desk.sweep(7).is_empty());
        assert!(path.exists());
        assert_eq!(desk.ledger.older_than(7), 0);
    }

    #[test]
    fn file_that_was_here_before_is_not_ours() {
        let desk = Desk::new();
        desk.ledger.add(&desk.file("a.jpg"), false).unwrap();
        assert_eq!(desk.ledger.older_than(0), 0);
        assert!(desk.ledger.outside(Path::new("D:/")).is_empty());
    }

    #[test]
    fn pinned_file_waits_until_unpinned() {
        let mut desk = Desk::new();
        desk.pinned = vec![desk.received("нужное.jpg", 40)];
        assert!(desk.sweep(7).is_empty());
        desk.pinned.clear();
        assert_eq!(desk.sweep(7), ["нужное.jpg"]);
    }

    #[test]
    fn failed_removal_is_tried_again() {
        let desk = Desk::new();
        desk.received("занят.jpg", 9);
        let busy = |_: &Path| Err(io::Error::other("занят"));
        desk.ledger.sweep(7, &[], busy).unwrap();
        assert_eq!(desk.sweep(7), ["занят.jpg"]);
    }
}

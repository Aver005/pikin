//! Очередь на телефон. Телефон забирает сам, как только услышит, что его ждут.

use std::{
    collections::HashMap,
    fs, io,
    path::{Path, PathBuf},
    sync::Mutex,
    time::{Duration, Instant, UNIX_EPOCH},
};

use serde::{Deserialize, Serialize};

use crate::{board::now_ms, json_file::JsonFile, secret};

const LIFETIME_MS: u64 = 7 * 24 * 60 * 60 * 1000;

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Parcel {
    pub id: String,
    pub phone: String,
    pub name: String,
    pub path: PathBuf,
    pub size: u64,
    pub modified: u64,
    pub note: bool,
    pub created_at: u64,
}

/// Что видит телефон. Путь на диске его не касается.
#[derive(Serialize)]
pub struct Notice<'a> {
    pub id: &'a str,
    pub name: &'a str,
    pub size: u64,
    pub note: bool,
}

impl Parcel {
    pub fn notice(&self) -> Notice<'_> {
        Notice {
            id: &self.id,
            name: &self.name,
            size: self.size,
            note: self.note,
        }
    }

    /// Файл поменяли, пока он ждал. Слать под старым номером нельзя: половина уже могла уйти.
    fn is_same(&self) -> bool {
        stamp(&self.path).is_ok_and(|now| now == (self.size, self.modified))
    }
}

pub struct Outgoing {
    queue: JsonFile<Vec<Parcel>>,
    /// Тексты и картинки из буфера: своего файла у них нет.
    drafts: PathBuf,
    touched: Mutex<HashMap<String, Instant>>,
}

impl Outgoing {
    pub fn open(data: &Path) -> io::Result<Self> {
        let queue = JsonFile::open(data.join("outgoing.json"), Vec::new)?;
        Ok(Self {
            queue,
            drafts: data.join("outgoing"),
            touched: Mutex::default(),
        })
    }

    pub fn add_file(&self, phone: &str, path: &Path) -> io::Result<()> {
        let name = path
            .file_name()
            .unwrap_or_default()
            .to_string_lossy()
            .into_owned();
        self.add(phone, name, path.into(), false)
    }

    /// `note` — это текст: телефон предложит скопировать его, а не положит файлом.
    pub fn add_draft(&self, phone: &str, name: &str, bytes: &[u8], note: bool) -> io::Result<()> {
        fs::create_dir_all(&self.drafts)?;
        let path = self.drafts.join(secret::random());
        fs::write(&path, bytes)?;
        self.add(phone, name.into(), path, note)
    }

    fn add(&self, phone: &str, name: String, path: PathBuf, note: bool) -> io::Result<()> {
        let (size, modified) = stamp(&path)?;
        if size == 0 {
            return Err(io::Error::other("файл пустой"));
        }
        let (phone, created_at) = (phone.to_owned(), now_ms());
        let id = secret::random();
        let parcel = Parcel {
            id,
            phone,
            name,
            path,
            size,
            modified,
            note,
            created_at,
        };
        self.queue.update(|queue| queue.push(parcel))
    }

    pub fn waiting(&self, phone: &str) -> Vec<Parcel> {
        self.queue.read(|queue| {
            let mine = queue.iter().filter(|parcel| parcel.phone == phone);
            mine.filter(|parcel| parcel.is_same()).cloned().collect()
        })
    }

    pub fn find(&self, phone: &str, id: &str) -> Option<Parcel> {
        self.waiting(phone)
            .into_iter()
            .find(|parcel| parcel.id == id)
    }

    /// Доставлено или передано серверу. Сам файл хозяина остаётся на месте, черновик удаляем.
    pub fn finish(&self, id: &str) -> io::Result<()> {
        let gone = self.queue.update(|queue| {
            let index = queue.iter().position(|parcel| parcel.id == id)?;
            Some(queue.remove(index))
        })?;
        self.touched.lock().unwrap().remove(id);
        if let Some(parcel) = gone {
            self.drop_draft(&parcel);
        }
        Ok(())
    }

    /// Телефон прямо сейчас качает этот файл по домашней сети.
    pub fn touch(&self, id: &str) {
        self.touched
            .lock()
            .unwrap()
            .insert(id.into(), Instant::now());
    }

    pub fn is_moving(&self, id: &str, within: Duration) -> bool {
        self.touched
            .lock()
            .unwrap()
            .get(id)
            .is_some_and(|at| at.elapsed() < within)
    }

    /// Убирает просроченное и адресованное забытым телефонам. Файл, который поменяли, пока он
    /// ждал, отправляем заново под новым номером.
    pub fn sweep(&self, phones: &[String]) -> io::Result<()> {
        let now = now_ms();
        let changed = self
            .queue
            .read(|queue| queue.iter().any(|parcel| !parcel.is_same()));
        if changed {
            self.queue.update(|queue| {
                for parcel in queue.iter_mut().filter(|parcel| !parcel.is_same()) {
                    if let Ok((size @ 1.., modified)) = stamp(&parcel.path) {
                        (parcel.size, parcel.modified) = (size, modified);
                        parcel.id = secret::random();
                    }
                }
            })?;
        }
        let stale = |parcel: &Parcel| {
            now.saturating_sub(parcel.created_at) > LIFETIME_MS
                || !phones.contains(&parcel.phone)
                || !parcel.is_same()
        };
        let gone: Vec<Parcel> = self
            .queue
            .read(|queue| queue.iter().filter(|p| stale(p)).cloned().collect());
        gone.iter().try_for_each(|parcel| self.finish(&parcel.id))
    }

    fn drop_draft(&self, parcel: &Parcel) {
        if parcel.path.parent() == Some(&self.drafts) {
            let _ = fs::remove_file(&parcel.path);
        }
    }
}

fn stamp(path: &Path) -> io::Result<(u64, u64)> {
    let about = fs::metadata(path)?;
    if !about.is_file() {
        return Err(io::Error::other("папки пока не отправляю"));
    }
    let modified = about
        .modified()?
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default();
    Ok((about.len(), modified.as_millis() as u64))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn owner_files_stay_and_drafts_go() {
        let dir = tempfile::tempdir().unwrap();
        let out = Outgoing::open(dir.path()).unwrap();
        let file = dir.path().join("отчёт.pdf");
        fs::write(&file, "pdf").unwrap();
        out.add_file("p001", &file).unwrap();
        out.add_draft("p001", "Текст.txt", "привет".as_bytes(), true)
            .unwrap();
        assert!(out.waiting("чужой").is_empty());

        let queue = out.waiting("p001");
        assert_eq!(queue.len(), 2);
        for parcel in &queue {
            out.finish(&parcel.id).unwrap();
        }
        assert!(file.exists() && !queue[1].path.exists());
        assert!(out.waiting("p001").is_empty());
    }

    #[test]
    fn changed_file_is_not_sent_under_the_old_number() {
        let dir = tempfile::tempdir().unwrap();
        let out = Outgoing::open(dir.path()).unwrap();
        let file = dir.path().join("a.txt");
        fs::write(&file, "раз").unwrap();
        out.add_file("p001", &file).unwrap();
        fs::write(&file, "раз, два").unwrap();
        assert!(out.waiting("p001").is_empty());
        let old = out.queue.get()[0].id.clone();
        out.sweep(&["p001".into()]).unwrap();
        let again = out.waiting("p001").remove(0);
        assert!(again.id != old && again.size == fs::metadata(&file).unwrap().len());
        fs::remove_file(&file).unwrap();
        out.sweep(&["p001".into()]).unwrap();
        assert!(out.queue.get().is_empty());
    }

    #[test]
    fn folders_and_empty_files_are_refused() {
        let dir = tempfile::tempdir().unwrap();
        let out = Outgoing::open(dir.path()).unwrap();
        assert!(out.add_file("p001", dir.path()).is_err());
        let empty = dir.path().join("пусто.txt");
        fs::write(&empty, "").unwrap();
        assert!(out.add_file("p001", &empty).is_err());
    }
}

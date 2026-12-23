//! Приём файлов. Недокачанное лежит отдельно и появляется в папке одним переименованием.

use std::{
    collections::HashSet,
    fs, io,
    io::Read,
    path::{Path, PathBuf},
    sync::{Arc, Mutex},
    time::{Duration, SystemTime, UNIX_EPOCH},
};

use axum::body::Bytes;
use futures_util::{Stream, StreamExt};
use serde::Deserialize;
use tokio::{io::AsyncWriteExt, time::timeout};

use crate::{file_name, secret};

const STALE_PART: Duration = Duration::from_secs(7 * 24 * 60 * 60);
/// Телефон ушёл из сети молча: отпускаем файл, чтобы он мог продолжить новым подключением.
pub const SILENCE: Duration = Duration::from_secs(10);

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FileMeta {
    pub name: String,
    pub size: u64,
    pub taken_at: Option<u64>,
    #[serde(default = "one")]
    pub batch_size: u32,
    /// Текст, которым поделились: на доске он карточка, а не файл.
    #[serde(default)]
    pub note: bool,
}

fn one() -> u32 {
    1
}

#[derive(Debug, thiserror::Error)]
pub enum ReceiveError {
    #[error("неверный номер передачи")]
    BadId,
    #[error("файл уже принимается")]
    Busy,
    #[error("продолжать нужно с {0}")]
    WrongOffset(u64),
    #[error("размер не сходится")]
    WrongSize,
    #[error("связь оборвалась")]
    Broken,
    #[error(transparent)]
    Disk(#[from] io::Error),
}

pub enum Received {
    Partly(u64),
    /// `ours` — файл положили сейчас, а не нашли на месте точно такой же.
    Whole {
        path: PathBuf,
        ours: bool,
    },
}

pub struct Incoming {
    folder: PathBuf,
    parts: PathBuf,
    busy: Mutex<HashSet<String>>,
    /// Имя выбирают по очереди: иначе два «a.jpg» займут одно место и первый пропадёт.
    naming: Arc<Mutex<()>>,
}

impl Incoming {
    pub fn open(folder: PathBuf) -> io::Result<Self> {
        let parts = folder.join(".incoming");
        fs::create_dir_all(&parts)?;
        hide(&parts);
        drop_stale(&parts);
        Ok(Self {
            folder,
            parts,
            busy: Mutex::default(),
            naming: Arc::default(),
        })
    }

    pub fn folder(&self) -> &Path {
        &self.folder
    }

    /// Переносит сюда уже принятый файл из другой папки, даже с другого диска.
    pub fn adopt(&self, file: &Path) -> io::Result<PathBuf> {
        let name = file.file_name().unwrap_or_default().to_string_lossy();
        // Между дисками это копия. Делаем её в стороне, чтобы в папке не мелькала половина.
        let draft = self.parts.join(format!("{}.part", secret::random()));
        fs::copy(file, &draft)?;
        let _turn = self.naming.lock().unwrap();
        let (path, _) = place(&draft, &self.folder, &name)?;
        fs::remove_file(file)?;
        Ok(path)
    }

    /// Недокачанное больше не понадобится.
    pub fn discard(&self, id: &str) {
        if let Ok(part) = self.part(id) {
            let _ = fs::remove_file(part);
        }
    }

    pub fn received(&self, id: &str) -> Result<u64, ReceiveError> {
        Ok(fs::metadata(self.part(id)?).map_or(0, |meta| meta.len()))
    }

    pub async fn append<E>(
        &self,
        id: &str,
        meta: &FileMeta,
        offset: u64,
        silence: Duration,
        mut body: impl Stream<Item = Result<Bytes, E>> + Unpin,
    ) -> Result<Received, ReceiveError> {
        let part = self.part(id)?;
        let _turn = Turn::take(&self.busy, id)?;
        let mut received = self.received(id)?;
        if offset != received {
            return Err(ReceiveError::WrongOffset(received));
        }
        if meta.size == 0 || received > meta.size {
            return Err(ReceiveError::WrongSize);
        }

        let mut file = tokio::fs::OpenOptions::new()
            .create(true)
            .append(true)
            .open(&part)
            .await?;
        let mut broken = false;
        while let Some(chunk) = timeout(silence, body.next()).await.unwrap_or_else(|_| {
            broken = true;
            None
        }) {
            let Ok(chunk) = chunk else {
                broken = true;
                break;
            };
            if received + chunk.len() as u64 > meta.size {
                drop(file);
                tokio::fs::remove_file(&part).await?;
                return Err(ReceiveError::WrongSize);
            }
            file.write_all(&chunk).await?;
            received += chunk.len() as u64;
        }
        file.flush().await?;
        if received < meta.size {
            return if broken {
                Err(ReceiveError::Broken)
            } else {
                Ok(Received::Partly(received))
            };
        }
        file.sync_all().await?;
        let file = file.into_std().await;
        let taken = meta.taken_at.map(Duration::from_millis);
        if let Some(taken) = taken.and_then(|taken| UNIX_EPOCH.checked_add(taken)) {
            // Дата съёмки — приятная мелочь: не поставилась, файл всё равно принимаем.
            let _ = file.set_modified(taken);
        }
        drop(file);

        let (folder, name) = (self.folder.clone(), file_name::clean(&meta.name));
        let naming = self.naming.clone();
        let (path, ours) = tokio::task::spawn_blocking(move || {
            let _turn = naming.lock().unwrap();
            place(&part, &folder, &name)
        })
        .await
        .map_err(io::Error::other)??;
        Ok(Received::Whole { path, ours })
    }

    // Номер становится именем файла, поэтому пускаем только буквы, цифры и дефис.
    fn part(&self, id: &str) -> Result<PathBuf, ReceiveError> {
        let valid = (8..=64).contains(&id.len())
            && id.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-');
        if valid {
            Ok(self.parts.join(format!("{id}.part")))
        } else {
            Err(ReceiveError::BadId)
        }
    }
}

/// Один файл — одно подключение. Освобождается сам, даже если обработчик отменили.
struct Turn<'a> {
    busy: &'a Mutex<HashSet<String>>,
    id: String,
}

impl<'a> Turn<'a> {
    fn take(busy: &'a Mutex<HashSet<String>>, id: &str) -> Result<Self, ReceiveError> {
        let free = busy.lock().unwrap().insert(id.to_owned());
        if free {
            Ok(Self {
                busy,
                id: id.to_owned(),
            })
        } else {
            Err(ReceiveError::Busy)
        }
    }
}

impl Drop for Turn<'_> {
    fn drop(&mut self) {
        self.busy.lock().unwrap().remove(&self.id);
    }
}

/// Переносит готовый файл в папку. Точная копия под тем же именем второй раз не ложится.
fn place(part: &Path, folder: &Path, name: &str) -> io::Result<(PathBuf, bool)> {
    let named = folder.join(name);
    // Не прочитали старый файл — считаем другим и кладём новый рядом.
    if named.is_file() && same_content(part, &named).unwrap_or(false) {
        fs::remove_file(part)?;
        return Ok((named, false));
    }
    let path = file_name::free_path(folder, name);
    fs::rename(part, &path)?;
    Ok((path, true))
}

fn same_content(a: &Path, b: &Path) -> io::Result<bool> {
    if fs::metadata(a)?.len() != fs::metadata(b)?.len() {
        return Ok(false);
    }
    let (mut a, mut b) = (fs::File::open(a)?, fs::File::open(b)?);
    let (mut left, mut right) = (vec![0; 1 << 18], vec![0; 1 << 18]);
    loop {
        let read = a.read(&mut left)?;
        if read == 0 {
            return Ok(true);
        }
        b.read_exact(&mut right[..read])?;
        if left[..read] != right[..read] {
            return Ok(false);
        }
    }
}

fn drop_stale(parts: &Path) {
    let now = SystemTime::now();
    for entry in fs::read_dir(parts).into_iter().flatten().flatten() {
        let age = entry
            .metadata()
            .and_then(|m| m.modified())
            .map(|at| now.duration_since(at));
        if matches!(age, Ok(Ok(age)) if age > STALE_PART) {
            let _ = fs::remove_file(entry.path());
        }
    }
}

#[cfg(windows)]
fn hide(path: &Path) {
    use windows::{
        Win32::Storage::FileSystem::{FILE_ATTRIBUTE_HIDDEN, SetFileAttributesW},
        core::HSTRING,
    };
    // Не спряталась — некрасиво, но работать не мешает.
    let _ = unsafe { SetFileAttributesW(&HSTRING::from(path), FILE_ATTRIBUTE_HIDDEN) };
}

#[cfg(not(windows))]
fn hide(_: &Path) {}

#[cfg(test)]
mod tests {
    use std::convert::Infallible;

    use futures_util::stream;

    use super::*;

    const ID: &str = "0b7d5a52-1111-4222-8333-944455556666";
    const ID2: &str = "0b7d5a52-1111-4222-8333-944455557777";

    fn meta(name: &str, size: u64) -> FileMeta {
        FileMeta {
            name: name.into(),
            size,
            taken_at: Some(1_700_000_000_000),
            batch_size: 1,
            note: false,
        }
    }

    fn body(text: &'static str) -> impl Stream<Item = Result<Bytes, Infallible>> + Unpin {
        stream::iter([Ok(Bytes::from_static(text.as_bytes()))])
    }

    async fn whole(incoming: &Incoming, id: &str, name: &str, text: &'static str) -> PathBuf {
        match incoming
            .append(id, &meta(name, text.len() as u64), 0, SILENCE, body(text))
            .await
            .unwrap()
        {
            Received::Whole { path, .. } => path,
            Received::Partly(at) => panic!("принято только {at}"),
        }
    }

    #[tokio::test]
    async fn resumes_and_appears_only_when_whole() {
        let dir = tempfile::tempdir().unwrap();
        let incoming = Incoming::open(dir.path().into()).unwrap();
        let meta = meta("a.jpg", 10);
        let first = incoming
            .append(ID, &meta, 0, SILENCE, body("hello"))
            .await
            .unwrap();
        assert!(matches!(first, Received::Partly(5)));
        assert!(!dir.path().join("a.jpg").exists());
        assert_eq!(incoming.received(ID).unwrap(), 5);

        let repeat = incoming.append(ID, &meta, 0, SILENCE, body("hello")).await;
        assert!(matches!(repeat, Err(ReceiveError::WrongOffset(5))));

        let Received::Whole { path, .. } = incoming
            .append(ID, &meta, 5, SILENCE, body("world"))
            .await
            .unwrap()
        else {
            panic!("файл не собрался")
        };
        assert_eq!(fs::read_to_string(&path).unwrap(), "helloworld");
        let modified = fs::metadata(path).unwrap().modified().unwrap();
        assert_eq!(
            modified.duration_since(UNIX_EPOCH).unwrap().as_secs(),
            1_700_000_000
        );
    }

    #[tokio::test]
    async fn keeps_what_arrived_before_a_break() {
        let dir = tempfile::tempdir().unwrap();
        let incoming = Incoming::open(dir.path().into()).unwrap();
        let torn = stream::iter([Ok(Bytes::from_static(b"abc")), Err("обрыв")]);
        let result = incoming
            .append(ID, &meta("a.jpg", 6), 0, SILENCE, torn)
            .await;
        assert!(matches!(result, Err(ReceiveError::Broken)));
        assert_eq!(incoming.received(ID).unwrap(), 3);
    }

    #[tokio::test]
    async fn refuses_more_than_promised() {
        let dir = tempfile::tempdir().unwrap();
        let incoming = Incoming::open(dir.path().into()).unwrap();
        let result = incoming
            .append(ID, &meta("a.jpg", 3), 0, SILENCE, body("abcdef"))
            .await;
        assert!(matches!(result, Err(ReceiveError::WrongSize)));
        assert_eq!(incoming.received(ID).unwrap(), 0);
    }

    #[tokio::test]
    async fn same_file_twice_is_one_file() {
        let dir = tempfile::tempdir().unwrap();
        let incoming = Incoming::open(dir.path().into()).unwrap();
        let first = whole(&incoming, ID, "a.jpg", "same").await;
        assert_eq!(whole(&incoming, ID2, "a.jpg", "same").await, first);
        assert_eq!(
            whole(&incoming, ID2, "a.jpg", "diff").await,
            dir.path().join("a (2).jpg")
        );
    }

    #[tokio::test]
    async fn absurd_date_does_not_lose_the_file() {
        let dir = tempfile::tempdir().unwrap();
        let incoming = Incoming::open(dir.path().into()).unwrap();
        let meta = FileMeta {
            taken_at: Some(u64::MAX),
            ..meta("a.jpg", 3)
        };
        let result = incoming
            .append(ID, &meta, 0, SILENCE, body("abc"))
            .await
            .unwrap();
        assert!(matches!(result, Received::Whole { path, .. } if path.exists()));
    }

    #[tokio::test(flavor = "multi_thread")]
    async fn namesakes_arriving_together_all_survive() {
        let dir = tempfile::tempdir().unwrap();
        let incoming = Arc::new(Incoming::open(dir.path().into()).unwrap());
        let tasks: Vec<_> = (0..24u8)
            .map(|n| {
                let incoming = incoming.clone();
                tokio::spawn(async move {
                    let body = stream::iter([Ok::<_, Infallible>(Bytes::from(vec![n; 9]))]);
                    incoming
                        .append(
                            &format!("transfer-{n}"),
                            &meta("a.jpg", 9),
                            0,
                            SILENCE,
                            body,
                        )
                        .await
                })
            })
            .collect();
        for task in tasks {
            assert!(matches!(task.await.unwrap(), Ok(Received::Whole { .. })));
        }
        let files = fs::read_dir(dir.path())
            .unwrap()
            .flatten()
            .filter(|e| e.path().is_file());
        assert_eq!(files.count(), 24);
    }

    #[test]
    fn id_cannot_become_a_path() {
        let dir = tempfile::tempdir().unwrap();
        let incoming = Incoming::open(dir.path().into()).unwrap();
        for id in ["../../../evil", "a", "", "aaaaaaaa.b", r"aaaaaaaa\b"] {
            assert!(
                matches!(incoming.received(id), Err(ReceiveError::BadId)),
                "{id}"
            );
        }
    }
}

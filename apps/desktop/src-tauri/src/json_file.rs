//! Небольшие данные в JSON. Пишем через временный файл: обрыв питания не оставит половину.

use std::{
    fs, io,
    path::{Path, PathBuf},
    sync::Mutex,
};

use serde::{Serialize, de::DeserializeOwned};

pub struct JsonFile<T> {
    path: PathBuf,
    value: Mutex<T>,
}

impl<T: Serialize + DeserializeOwned + Clone> JsonFile<T> {
    pub fn open(path: PathBuf, default: impl FnOnce() -> T) -> io::Result<Self> {
        let value = match fs::read(&path) {
            Ok(bytes) => serde_json::from_slice(&bytes)?,
            Err(error) if error.kind() == io::ErrorKind::NotFound => {
                let value = default();
                save(&path, &value)?;
                value
            }
            Err(error) => return Err(error),
        };
        Ok(Self {
            path,
            value: Mutex::new(value),
        })
    }

    pub fn get(&self) -> T {
        self.value.lock().unwrap().clone()
    }

    pub fn read<R>(&self, look: impl FnOnce(&T) -> R) -> R {
        look(&self.value.lock().unwrap())
    }

    /// Меняет значение, только если запись на диск удалась.
    pub fn update<R>(&self, change: impl FnOnce(&mut T) -> R) -> io::Result<R> {
        let mut value = self.value.lock().unwrap();
        let mut next = value.clone();
        let result = change(&mut next);
        save(&self.path, &next)?;
        *value = next;
        Ok(result)
    }
}

fn save<T: Serialize>(path: &Path, value: &T) -> io::Result<()> {
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent)?;
    }
    let draft = path.with_extension("tmp");
    fs::write(&draft, serde_json::to_vec_pretty(value)?)?;
    fs::rename(draft, path)
}

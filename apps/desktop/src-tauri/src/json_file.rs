//! Небольшие данные в JSON. Пишем через временный файл: обрыв питания не оставит половину.

use std::{
    fs, io,
    io::Write,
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
            Ok(bytes) => serde_json::from_slice(&bytes).or_else(|error| {
                // Битый файл откладываем и живём дальше: не запуститься совсем хуже.
                eprintln!("{} не читается: {error}", path.display());
                fs::rename(&path, path.with_extension("broken"))?;
                fresh(&path, default)
            })?,
            Err(error) if error.kind() == io::ErrorKind::NotFound => fresh(&path, default)?,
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

fn fresh<T: Serialize>(path: &Path, default: impl FnOnce() -> T) -> io::Result<T> {
    let value = default();
    save(path, &value)?;
    Ok(value)
}

fn save<T: Serialize>(path: &Path, value: &T) -> io::Result<()> {
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent)?;
    }
    let draft = path.with_extension("tmp");
    let mut file = fs::File::create(&draft)?;
    file.write_all(&serde_json::to_vec_pretty(value)?)?;
    file.sync_all()?;
    drop(file);
    fs::rename(draft, path)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn broken_file_is_set_aside() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("a.json");
        fs::write(&path, [0; 40]).unwrap();
        let file = JsonFile::open(path.clone(), || 7).unwrap();
        assert_eq!(file.get(), 7);
        assert!(path.with_extension("broken").exists());
        file.update(|value| *value = 8).unwrap();
        assert_eq!(JsonFile::open(path, || 0).unwrap().get(), 8);
    }
}

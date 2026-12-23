//! Превью для доски по адресу `thumb://…/<номер>`. Готовые лежат в кеше до уборки.

use std::{
    fs, io,
    path::{Path, PathBuf},
};

use crate::{board::Board, pictures, secret};

pub fn load(cache: &Path, board: &Board, id: &str) -> io::Result<Vec<u8>> {
    // Номер ищем среди своих записей и только потом превращаем в имя файла.
    let item = board.find(id).ok_or(io::ErrorKind::NotFound)?;
    let ready = file(cache, &item.id);
    if let Ok(bytes) = fs::read(&ready) {
        return Ok(bytes);
    }
    let bytes = pictures::thumbnail(&item.path)?;
    fs::create_dir_all(cache)?;
    // Через временный файл: обрезанное превью показывалось бы целые сутки.
    let draft = cache.join(format!("{}.{}.tmp", item.id, secret::random()));
    fs::write(&draft, &bytes)?;
    fs::rename(draft, ready)?;
    Ok(bytes)
}

pub fn sweep(cache: &Path, board: &Board) {
    let keep: Vec<PathBuf> = board
        .items()
        .iter()
        .map(|item| file(cache, &item.id))
        .collect();
    for entry in fs::read_dir(cache).into_iter().flatten().flatten() {
        if !keep.contains(&entry.path()) {
            let _ = fs::remove_file(entry.path());
        }
    }
}

fn file(cache: &Path, id: &str) -> PathBuf {
    cache.join(format!("{id}.jpg"))
}

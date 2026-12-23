//! Имя файла пришло с телефона, поэтому считаем его чужим и приводим к правилам Windows.

use std::path::{Path, PathBuf};

const MAX_CHARS: usize = 120;
const RESERVED: [&str; 4] = ["CON", "PRN", "AUX", "NUL"];

pub fn clean(raw: &str) -> String {
    let safe: String = raw
        .chars()
        .map(|c| {
            if c.is_control() || r#"<>:"/\|?*"#.contains(c) {
                '_'
            } else {
                c
            }
        })
        .collect();
    let safe = safe.trim_matches(['.', ' ']);
    let (stem, ext) = split(safe);
    let ext: String = ext.chars().take(12).collect();
    let stem: String = stem.chars().take(MAX_CHARS).collect();
    let stem = match stem.trim_end_matches(['.', ' ']) {
        "" => "файл".to_owned(),
        s if is_reserved(s) => format!("_{s}"),
        s => s.to_owned(),
    };
    if ext.is_empty() {
        stem
    } else {
        format!("{stem}.{ext}")
    }
}

/// Свободный путь: «фото.jpg», затем «фото (2).jpg» и так далее.
pub fn free_path(folder: &Path, name: &str) -> PathBuf {
    let (stem, ext) = split(name);
    let numbered = |n: u32| match ext {
        "" => format!("{stem} ({n})"),
        ext => format!("{stem} ({n}).{ext}"),
    };
    std::iter::once(name.to_owned())
        .chain((2..).map(numbered))
        .map(|candidate| folder.join(candidate))
        .find(|path| !path.exists())
        .expect("счётчик бесконечный")
}

fn split(name: &str) -> (&str, &str) {
    match name.rsplit_once('.') {
        Some((stem, ext)) if !stem.is_empty() => (stem, ext),
        _ => (name, ""),
    }
}

// «CON.jpg» и «CON.tar.jpg» для Windows — всё то же устройство CON.
fn is_reserved(stem: &str) -> bool {
    let head = stem
        .split('.')
        .next()
        .unwrap_or_default()
        .trim_end()
        .to_ascii_uppercase();
    let numbered = (head.starts_with("COM") || head.starts_with("LPT"))
        && head.chars().count() == 4
        && head.ends_with(|c: char| c.is_ascii_digit() || "¹²³".contains(c));
    RESERVED.contains(&head.as_str()) || numbered
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn keeps_normal_names() {
        assert_eq!(clean("IMG_2026.jpg"), "IMG_2026.jpg");
        assert_eq!(clean("Котик на даче.HEIC"), "Котик на даче.HEIC");
        assert_eq!(clean("архив.tar.gz"), "архив.tar.gz");
    }

    #[test]
    fn never_leaves_the_folder() {
        for raw in [
            "../../evil.jpg",
            r"C:\Windows\a.jpg",
            "a/b.jpg",
            "..",
            "",
            "фото.jpg:поток",
        ] {
            let name = clean(raw);
            assert!(
                !name.contains(['/', '\\', ':']) && name != ".." && !name.is_empty(),
                "{raw} → {name}"
            );
        }
    }

    #[test]
    fn survives_windows_quirks() {
        assert_eq!(clean("CON.jpg"), "_CON.jpg");
        assert_eq!(clean("com1.tar.jpg"), "_com1.tar.jpg");
        assert_eq!(clean("фото.jpg. . "), "фото.jpg");
        assert_eq!(clean("community.jpg"), "community.jpg");
        assert!(clean(&format!("{}.jpg", "я".repeat(500))).chars().count() < 130);
    }

    #[test]
    fn numbers_taken_names() {
        let dir = tempfile::tempdir().unwrap();
        std::fs::write(dir.path().join("a.jpg"), "1").unwrap();
        assert_eq!(free_path(dir.path(), "a.jpg"), dir.path().join("a (2).jpg"));
        std::fs::write(dir.path().join("a (2).jpg"), "2").unwrap();
        assert_eq!(free_path(dir.path(), "a.jpg"), dir.path().join("a (3).jpg"));
    }
}

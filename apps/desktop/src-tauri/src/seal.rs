//! Конверт для сервера. Он хранит посылку, но не может прочитать ни имени, ни содержимого.
//!
//! Файл режется на куски по мегабайту, у каждого своя печать с номером. Куски не переставить,
//! не выкинуть и не оборвать на середине, а докачка продолжается с любого места.

use std::fmt;

use aws_lc_rs::{
    aead::{AES_256_GCM, Aad, LessSafeKey, Nonce, UnboundKey},
    hkdf::{HKDF_SHA256, Salt},
};
use base64::{Engine as _, engine::general_purpose::URL_SAFE_NO_PAD};
use rand::RngCore;

pub const CHUNK: u64 = 1 << 20;
pub const SEALED_CHUNK: u64 = CHUNK + TAG;
const TAG: u64 = 16;
const NONCE: usize = 12;

/// Кому посылка. Входит в ключ: сервер не сможет вернуть её отправителю под видом чужой.
#[derive(Clone, Copy)]
pub enum To {
    Pc,
    Phone,
}

pub struct Seal {
    file: LessSafeKey,
    label: LessSafeKey,
}

#[derive(Debug, PartialEq)]
pub struct Tampered;

impl fmt::Display for Tampered {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("посылку подменили или повредили")
    }
}

impl std::error::Error for Tampered {}

impl Seal {
    /// Ключ у каждой посылки свой, поэтому номера кусков могут начинаться с нуля.
    pub fn new(link_key: &[u8], parcel: &str, to: To) -> Self {
        let to = match to {
            To::Pc => "pc",
            To::Phone => "phone",
        };
        let root = Salt::new(HKDF_SHA256, parcel.as_bytes()).extract(link_key);
        let key = |what: &str| {
            let purpose = format!("pikin/1/{to}/{what}");
            let info = [purpose.as_bytes()];
            let secret = root
                .expand(&info, &AES_256_GCM)
                .expect("длина ключа постоянная");
            LessSafeKey::new(UnboundKey::from(secret))
        };
        Self {
            file: key("file"),
            label: key("label"),
        }
    }

    pub fn seal_label(&self, label: &[u8]) -> String {
        let mut nonce = [0u8; NONCE];
        rand::rng().fill_bytes(&mut nonce);
        let mut sealed = label.to_vec();
        self.label
            .seal_in_place_append_tag(
                Nonce::assume_unique_for_key(nonce),
                Aad::empty(),
                &mut sealed,
            )
            .expect("подпись короткая");
        URL_SAFE_NO_PAD.encode([&nonce[..], &sealed].concat())
    }

    pub fn open_label(&self, sealed: &str) -> Result<Vec<u8>, Tampered> {
        let bytes = URL_SAFE_NO_PAD.decode(sealed).map_err(|_| Tampered)?;
        let (nonce, sealed) = bytes.split_at_checked(NONCE).ok_or(Tampered)?;
        let nonce = Nonce::try_assume_unique_for_key(nonce).map_err(|_| Tampered)?;
        let mut sealed = sealed.to_vec();
        let open = self.label.open_in_place(nonce, Aad::empty(), &mut sealed);
        open.map(|label| label.to_vec()).map_err(|_| Tampered)
    }

    pub fn seal_chunk(&self, index: u64, last: bool, chunk: &mut Vec<u8>) {
        self.file
            .seal_in_place_append_tag(chunk_nonce(index, last), Aad::empty(), chunk)
            .expect("кусок не больше мегабайта");
    }

    pub fn open_chunk(&self, index: u64, last: bool, chunk: &mut Vec<u8>) -> Result<(), Tampered> {
        let open = self
            .file
            .open_in_place(chunk_nonce(index, last), Aad::empty(), chunk);
        let size = open.map_err(|_| Tampered)?.len();
        chunk.truncate(size);
        Ok(())
    }
}

/// Последний кусок помечен: обрезанный файл не сойдёт за целый.
fn chunk_nonce(index: u64, last: bool) -> Nonce {
    let mut nonce = [0u8; NONCE];
    nonce[0] = last.into();
    nonce[4..].copy_from_slice(&index.to_be_bytes());
    Nonce::assume_unique_for_key(nonce)
}

pub fn chunks(size: u64) -> u64 {
    size.div_ceil(CHUNK)
}

pub fn sealed_size(size: u64) -> u64 {
    size + chunks(size) * TAG
}

#[cfg(test)]
mod tests {
    use super::*;

    const KEY: [u8; 32] = [7; 32];

    #[test]
    fn opens_only_what_was_sealed_for_you() {
        let seal = Seal::new(&KEY, "parcel-1", To::Pc);
        let mut chunk = b"hello".to_vec();
        seal.seal_chunk(3, true, &mut chunk);
        assert_eq!(chunk.len() as u64, sealed_size(5));

        let open = |seal: &Seal, index, last| {
            let mut copy = chunk.clone();
            seal.open_chunk(index, last, &mut copy).map(|()| copy)
        };
        assert_eq!(open(&seal, 3, true).unwrap(), b"hello");
        assert_eq!(open(&seal, 2, true), Err(Tampered), "кусок переставили");
        assert_eq!(open(&seal, 3, false), Err(Tampered), "файл обрезали");
        for other in [
            Seal::new(&KEY, "parcel-2", To::Pc),
            Seal::new(&KEY, "parcel-1", To::Phone),
            Seal::new(&[8; 32], "parcel-1", To::Pc),
        ] {
            assert_eq!(open(&other, 3, true), Err(Tampered));
        }
    }

    #[test]
    fn label_round_trip() {
        let seal = Seal::new(&KEY, "parcel-1", To::Phone);
        let sealed = seal.seal_label("Котик.jpg".as_bytes());
        assert_eq!(seal.open_label(&sealed).unwrap(), "Котик.jpg".as_bytes());
        assert_ne!(sealed, seal.seal_label("Котик.jpg".as_bytes()));
        assert_eq!(seal.open_label("AAAA"), Err(Tampered));
    }

    /// Эти же числа проверяет телефон (`SealTest.kt`): две реализации обязаны совпасть.
    #[test]
    fn matches_the_phone() {
        let seal = Seal::new(&KEY, "0b7d5a52-1111-4222-8333-944455556666", To::Pc);
        let mut chunk = "Пикинь".as_bytes().to_vec();
        seal.seal_chunk(1, true, &mut chunk);
        assert_eq!(URL_SAFE_NO_PAD.encode(chunk), SAMPLE);
    }

    const SAMPLE: &str = "bSTCsD7HjN7uZHQc4AhkGTEW8J5lfu3C7wPgcA";
}

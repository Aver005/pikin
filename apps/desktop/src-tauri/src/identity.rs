//! Свой сертификат компа. Телефон получает его отпечаток из QR и верит только ему.

use std::{fs, io, path::Path};

use crate::secret;

pub struct Identity {
    pub cert: Vec<u8>,
    pub key: Vec<u8>,
    pub fingerprint: String,
}

impl Identity {
    pub fn open(dir: &Path) -> io::Result<Self> {
        let (cert_path, key_path) = (dir.join("cert.der"), dir.join("key.der"));
        if !cert_path.exists() || !key_path.exists() {
            fs::create_dir_all(dir)?;
            let made = rcgen::generate_simple_self_signed(vec!["pikin.local".into()])
                .map_err(io::Error::other)?;
            fs::write(&key_path, made.signing_key.serialize_der())?;
            fs::write(&cert_path, made.cert.der())?;
        }
        let cert = fs::read(cert_path)?;
        Ok(Self {
            fingerprint: secret::hash(&cert),
            key: fs::read(key_path)?,
            cert,
        })
    }
}

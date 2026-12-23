//! Связка с телефоном: одноразовый код живёт в QR пять минут и сгорает после первого входа.

use std::{
    io,
    sync::Mutex,
    time::{Duration, Instant},
};

use crate::secret;

const LIFETIME: Duration = Duration::from_secs(5 * 60);

#[derive(Default)]
pub struct Pairing(Mutex<Option<Offer>>);

struct Offer {
    code_hash: String,
    expires: Instant,
}

impl Pairing {
    pub fn offer(&self) -> String {
        let code = secret::random();
        *self.0.lock().unwrap() = Some(Offer {
            code_hash: secret::hash(&code),
            expires: Instant::now() + LIFETIME,
        });
        code
    }

    pub fn cancel(&self) {
        *self.0.lock().unwrap() = None;
    }

    /// Код сгорает, только когда `save` удался: иначе на экране остался бы мёртвый QR.
    pub fn redeem<T>(
        &self,
        code: &str,
        save: impl FnOnce() -> io::Result<T>,
    ) -> io::Result<Option<T>> {
        let mut slot = self.0.lock().unwrap();
        let valid = slot
            .as_ref()
            .is_some_and(|o| o.expires > Instant::now() && o.code_hash == secret::hash(code));
        if !valid {
            return Ok(None);
        }
        let saved = save()?;
        *slot = None;
        Ok(Some(saved))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn redeem(pairing: &Pairing, code: &str) -> bool {
        pairing.redeem(code, || Ok(())).unwrap().is_some()
    }

    #[test]
    fn code_survives_a_failed_save() {
        let pairing = Pairing::default();
        let code = pairing.offer();
        assert!(
            pairing
                .redeem(&code, || Err::<(), _>(io::Error::other("диск")))
                .is_err()
        );
        assert!(redeem(&pairing, &code));
    }

    #[test]
    fn code_works_once() {
        let pairing = Pairing::default();
        let code = pairing.offer();
        assert!(!redeem(&pairing, "чужой"));
        assert!(redeem(&pairing, &code));
        assert!(!redeem(&pairing, &code));
    }

    #[test]
    fn new_code_replaces_the_old_one() {
        let pairing = Pairing::default();
        let old = pairing.offer();
        let new = pairing.offer();
        assert!(!redeem(&pairing, &old));
        assert!(redeem(&pairing, &new));
    }

    #[test]
    fn expired_or_cancelled_code_is_refused() {
        let pairing = Pairing::default();
        let code = pairing.offer();
        pairing.0.lock().unwrap().as_mut().unwrap().expires = Instant::now();
        assert!(!redeem(&pairing, &code));
        let code = pairing.offer();
        pairing.cancel();
        assert!(!redeem(&pairing, &code));
    }
}

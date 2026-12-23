//! Связка с телефоном: одноразовый код живёт в QR пять минут и сгорает после первого входа.

use std::{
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

    pub fn redeem(&self, code: &str) -> bool {
        let mut slot = self.0.lock().unwrap();
        let valid = slot
            .as_ref()
            .is_some_and(|o| o.expires > Instant::now() && o.code_hash == secret::hash(code));
        if valid {
            *slot = None;
        }
        valid
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn code_works_once() {
        let pairing = Pairing::default();
        let code = pairing.offer();
        assert!(!pairing.redeem("чужой"));
        assert!(pairing.redeem(&code));
        assert!(!pairing.redeem(&code));
    }

    #[test]
    fn new_code_replaces_the_old_one() {
        let pairing = Pairing::default();
        let old = pairing.offer();
        let new = pairing.offer();
        assert!(!pairing.redeem(&old));
        assert!(pairing.redeem(&new));
    }

    #[test]
    fn expired_or_cancelled_code_is_refused() {
        let pairing = Pairing::default();
        let code = pairing.offer();
        pairing.0.lock().unwrap().as_mut().unwrap().expires = Instant::now();
        assert!(!pairing.redeem(&code));
        let code = pairing.offer();
        pairing.cancel();
        assert!(!pairing.redeem(&code));
    }
}

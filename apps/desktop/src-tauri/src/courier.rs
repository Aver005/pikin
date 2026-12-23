//! Почтальон. Забирает с сервера то, что телефон прислал издалека, и отвозит туда то,
//! за чем телефон не пришёл по домашней сети.

use std::{
    io,
    sync::{Arc, Mutex},
    time::{Duration, Instant},
};

use base64::{Engine as _, engine::general_purpose::URL_SAFE_NO_PAD};
use futures_util::{Stream, StreamExt, stream};
use reqwest::Body;
use tokio::{
    fs::File,
    io::{AsyncReadExt, AsyncSeekExt},
    task::JoinSet,
    time::{sleep, timeout},
};

use crate::{
    engine::Engine,
    incoming::{FileMeta, Received},
    outgoing::Parcel,
    relay::{Link, Relay, RelaySettings},
    seal::{CHUNK, SEALED_CHUNK, Seal, Tampered, To, chunks, sealed_size},
};

/// Столько телефону хватает, чтобы проснуться и найти комп дома.
const GRACE: Duration = Duration::from_secs(12);
const TICK: Duration = Duration::from_secs(60);
/// Сервер шлёт «тук» каждые 25 секунд. Дольше тишины не бывает у живой связи.
const DEAF: Duration = Duration::from_secs(70);
const RETRY: [u64; 6] = [2, 5, 10, 20, 40, 60];
/// По мобильной сети мегабайтный кусок может ехать долго.
const SLOW: Duration = Duration::from_secs(90);

#[derive(Clone, Debug, PartialEq)]
pub enum Status {
    Off,
    Connecting,
    Online,
    Failed(String),
}

pub async fn run(engine: Arc<Engine>) {
    loop {
        let mut work = JoinSet::new();
        match engine.links() {
            Ok(Some((settings, links))) => {
                engine.set_relay_status(Status::Connecting);
                for (phone, link) in links {
                    work.spawn(serve(engine.clone(), settings.clone(), phone, link));
                }
            }
            Ok(None) => engine.set_relay_status(Status::Off),
            Err(error) => engine.set_relay_status(Status::Failed(error.to_string())),
        }
        // Поменяли сервер или телефоны: бросаем прежние связи и начинаем заново.
        engine.relay_changed.notified().await;
        work.shutdown().await;
    }
}

async fn serve(engine: Arc<Engine>, settings: RelaySettings, phone: String, link: Link) {
    let mut failures = 0;
    loop {
        let result = talk(&engine, &settings, &phone, &link, &mut failures).await;
        if let Err(error) = result {
            engine.set_relay_status(Status::Failed(error.to_string()));
        }
        sleep(Duration::from_secs(RETRY[failures.min(RETRY.len() - 1)])).await;
        failures += 1;
    }
}

async fn talk(
    engine: &Arc<Engine>,
    settings: &RelaySettings,
    phone: &str,
    link: &Link,
    failures: &mut usize,
) -> io::Result<()> {
    let relay = Relay::new(settings.clone(), link.clone())?;
    let key = URL_SAFE_NO_PAD
        .decode(&link.key)
        .map_err(io::Error::other)?;
    relay.register().await?;
    let mut events = relay.events().await?.bytes_stream();
    engine.set_relay_status(Status::Online);
    *failures = 0;

    let outgoing = deliver_forever(engine, &relay, &key, phone);
    let incoming = async {
        let mut heard = Vec::new();
        loop {
            let event = timeout(DEAF, events.next()).await;
            let event = event.map_err(|_| io::Error::other("связь с сервером пропала"))?;
            let Some(Ok(bytes)) = event else {
                return Err(io::Error::other("сервер закрыл связь"));
            };
            heard.extend_from_slice(&bytes);
            if is_inbox(&mut heard) {
                collect(engine, &relay, &key).await?;
            }
        }
    };
    tokio::select! {
        result = incoming => result,
        never = outgoing => match never {},
    }
}

/// Слово может прийти разорванным между двумя пакетами, поэтому недослушанную строку оставляем.
fn is_inbox(heard: &mut Vec<u8>) -> bool {
    let Some(end) = heard.iter().rposition(|&byte| byte == b'\n') else {
        return false;
    };
    let rest = heard.split_off(end + 1);
    let lines = std::mem::replace(heard, rest);
    lines
        .split(|&byte| byte == b'\n')
        .any(|line| line == b"event: inbox")
}

/// Забирает всё, что ждёт. Битая посылка не должна загораживать остальные.
async fn collect(engine: &Arc<Engine>, relay: &Relay, key: &[u8]) -> io::Result<()> {
    for waiting in relay.inbox().await? {
        if !engine.board.is_done(&waiting.id) {
            let seal = Seal::new(key, &waiting.id, To::Pc);
            let Some(meta) = read_label(&seal, &waiting.meta, waiting.size) else {
                eprintln!("посылку {} не открыть, выбрасываю", waiting.id);
                relay.remove(&waiting.id).await?;
                continue;
            };
            if let Err(error) = take(engine, relay, &waiting.id, &meta, seal).await {
                if !is_tampered(&error) {
                    return Err(error);
                }
                eprintln!("посылка {} испорчена, выбрасываю", waiting.id);
                engine.incoming().discard(&waiting.id);
            }
        }
        relay.remove(&waiting.id).await?;
    }
    Ok(())
}

/// Подменённое не станет целым от повторов, в отличие от обрыва связи.
fn is_tampered(error: &io::Error) -> bool {
    let mut cause = error
        .get_ref()
        .map(|error| error as &(dyn std::error::Error + 'static));
    while let Some(error) = cause {
        if error.is::<Tampered>() {
            return true;
        }
        let inner = error
            .downcast_ref::<io::Error>()
            .and_then(io::Error::get_ref);
        cause = inner.map(|inner| inner as _).or_else(|| error.source());
    }
    false
}

fn read_label(seal: &Seal, label: &str, size: u64) -> Option<FileMeta> {
    let meta: FileMeta = serde_json::from_slice(&seal.open_label(label).ok()?).ok()?;
    (sealed_size(meta.size) == size).then_some(meta)
}

async fn take(
    engine: &Arc<Engine>,
    relay: &Relay,
    id: &str,
    meta: &FileMeta,
    seal: Seal,
) -> io::Result<()> {
    let incoming = engine.incoming();
    let have = incoming.received(id).map_err(io::Error::other)?;
    // Начало могло прийти по домашней сети и оборваться посреди куска.
    let (first, skip) = (have / CHUNK, (have % CHUNK) as usize);
    let sealed = relay.download(id, first * SEALED_CHUNK).await?;
    // Приём для любой ошибки говорит одно: «оборвалось». Настоящую причину запоминаем сами.
    let fault = Arc::new(Mutex::new(None));
    let noted = fault.clone();
    let body = opened(sealed.bytes_stream().boxed(), seal, first, meta.size, skip);
    let body = body.map(move |bytes| {
        bytes.map_err(|error| {
            let kind = error.kind();
            *noted.lock().unwrap() = Some(error);
            io::Error::from(kind)
        })
    });
    let result = incoming.append(id, meta, have, SLOW, Box::pin(body)).await;
    if let Some(error) = fault.lock().unwrap().take() {
        return Err(error);
    }
    match result {
        Ok(Received::Whole { path, ours }) => engine.arrived(id, meta, path, ours),
        Ok(Received::Partly(_)) => Err(io::Error::other("посылка пришла не целиком")),
        Err(error) => Err(io::Error::other(error)),
    }
}

/// Собирает из сетевых крошек целые куски и вскрывает их. Наружу идёт только проверенное.
fn opened<E: std::error::Error + Send + Sync + 'static>(
    source: impl Stream<Item = Result<axum::body::Bytes, E>> + Unpin,
    seal: Seal,
    first: u64,
    size: u64,
    skip: usize,
) -> impl Stream<Item = io::Result<axum::body::Bytes>> {
    let total = chunks(size);
    let state = (source, seal, Vec::new(), first, skip);
    stream::try_unfold(
        state,
        move |(mut source, seal, mut buffer, index, skip)| async move {
            if index >= total {
                return Ok(None);
            }
            let last = index + 1 == total;
            let plain = if last { size - index * CHUNK } else { CHUNK };
            let need = sealed_size(plain) as usize;
            while buffer.len() < need {
                let Some(bytes) = source.next().await else {
                    return Err(io::Error::other("посылка оборвалась"));
                };
                buffer.extend_from_slice(&bytes.map_err(io::Error::other)?);
            }
            let rest = buffer.split_off(need);
            seal.open_chunk(index, last, &mut buffer)
                .map_err(io::Error::other)?;
            let bytes = axum::body::Bytes::from(buffer).slice(skip..);
            Ok(Some((bytes, (source, seal, rest, index + 1, 0))))
        },
    )
}

async fn deliver_forever(
    engine: &Arc<Engine>,
    relay: &Relay,
    key: &[u8],
    phone: &str,
) -> std::convert::Infallible {
    loop {
        if !engine.outgoing.waiting(phone).is_empty() {
            // Сначала даём телефону прийти самому: дома это быстрее и мимо интернета.
            let _ = relay.wake().await;
            sleep(GRACE).await;
            for parcel in engine.outgoing.waiting(phone) {
                if engine.outgoing.is_moving(&parcel.id, GRACE) {
                    continue;
                }
                match upload(relay, key, &parcel).await {
                    Ok(()) => engine.handed_over(&parcel),
                    Err(error) => eprintln!("на сервер не ушло: {error}"),
                }
            }
        }
        tokio::select! {
            () = engine.outgoing_added.notified() => {}
            () = sleep(TICK) => {}
        }
    }
}

async fn upload(relay: &Relay, key: &[u8], parcel: &Parcel) -> io::Result<()> {
    let seal = Seal::new(key, &parcel.id, To::Phone);
    let label = seal.seal_label(&serde_json::to_vec(&parcel.notice())?);
    let done = relay.uploaded(&parcel.id).await?;
    let size = sealed_size(parcel.size);
    if done == size {
        return Ok(());
    }
    let (first, skip) = (done / SEALED_CHUNK, (done % SEALED_CHUNK) as usize);
    let mut file = File::open(&parcel.path).await?;
    file.seek(io::SeekFrom::Start(first * CHUNK)).await?;
    // Общего срока у большого файла быть не может, поэтому следим, что он вообще движется.
    let moved = Arc::new(Mutex::new(Instant::now()));
    let ticks = moved.clone();
    let body = sealed(file, seal, first, parcel.size, skip);
    let body = Body::wrap_stream(body.inspect(move |_| *ticks.lock().unwrap() = Instant::now()));
    let stalled = async {
        while moved.lock().unwrap().elapsed() < SLOW {
            sleep(Duration::from_secs(5)).await;
        }
    };
    tokio::select! {
        result = relay.upload(&parcel.id, &label, size, done, body) => result,
        () = stalled => Err(io::Error::other("сервер перестал принимать")),
    }
}

fn sealed(
    file: File,
    seal: Seal,
    first: u64,
    size: u64,
    skip: usize,
) -> impl Stream<Item = io::Result<axum::body::Bytes>> {
    let total = chunks(size);
    stream::try_unfold(
        (file, seal, first, skip),
        move |(mut file, seal, index, skip)| async move {
            if index >= total {
                return Ok(None);
            }
            let last = index + 1 == total;
            let plain = if last { size - index * CHUNK } else { CHUNK };
            let mut chunk = vec![0; plain as usize];
            file.read_exact(&mut chunk).await?;
            seal.seal_chunk(index, last, &mut chunk);
            let bytes = axum::body::Bytes::from(chunk).slice(skip..);
            Ok(Some((bytes, (file, seal, index + 1, 0))))
        },
    )
}

/// Прощается с сервером: забытый телефон не должен и дальше слать туда посылки.
pub async fn part(settings: RelaySettings, links: Vec<Link>) {
    for link in links {
        let gone = async { Relay::new(settings.clone(), link)?.unregister().await };
        if let Err(error) = gone.await {
            eprintln!("связка на сервере осталась: {error}");
        }
    }
}

/// Проверяет адрес и ключ, заведя и сразу убрав пробную связку.
pub async fn try_out(settings: &RelaySettings) -> io::Result<()> {
    let relay = Relay::new(settings.clone(), Link::fresh())?;
    relay.register().await?;
    relay.unregister().await
}

#[cfg(test)]
mod tests {
    use super::*;

    async fn all(stream: impl Stream<Item = io::Result<axum::body::Bytes>>) -> io::Result<Vec<u8>> {
        let mut stream = std::pin::pin!(stream);
        let mut out = Vec::new();
        while let Some(bytes) = stream.next().await {
            out.extend_from_slice(&bytes?);
        }
        Ok(out)
    }

    fn crumbs(bytes: &[u8]) -> impl Stream<Item = io::Result<axum::body::Bytes>> + Unpin {
        let parts: Vec<_> = bytes
            .chunks(70_001)
            .map(|part| Ok(axum::body::Bytes::copy_from_slice(part)))
            .collect();
        stream::iter(parts)
    }

    #[test]
    fn word_torn_between_packets_is_still_heard() {
        let mut heard = b"event: inb".to_vec();
        assert!(!is_inbox(&mut heard));
        heard.extend_from_slice(b"ox\ndata: {}\n\n: \xd1");
        assert!(is_inbox(&mut heard));
        heard.extend_from_slice(b"\x82\n\n");
        assert!(!is_inbox(&mut heard));
    }

    #[tokio::test]
    async fn tampering_is_told_from_a_broken_road() {
        let seal = || Seal::new(&[9; 32], "parcel-1", To::Pc);
        let mut chunk = b"hello".to_vec();
        seal().seal_chunk(0, true, &mut chunk);
        let cut = all(opened(crumbs(&chunk[..8]), seal(), 0, 5, 0))
            .await
            .unwrap_err();
        assert!(!is_tampered(&cut));
        chunk[2] ^= 1;
        let bad = all(opened(crumbs(&chunk), seal(), 0, 5, 0))
            .await
            .unwrap_err();
        assert!(is_tampered(&bad));
    }

    #[tokio::test]
    async fn envelope_survives_the_road_and_resumes_anywhere() {
        let dir = tempfile::tempdir().unwrap();
        for size in [1, CHUNK - 1, CHUNK, CHUNK + 1, 3 * CHUNK + 17] {
            let plain: Vec<u8> = (0..size).map(|n| (n * 31 % 251) as u8).collect();
            let path = dir.path().join("f");
            std::fs::write(&path, &plain).unwrap();
            let seal = || Seal::new(&[9; 32], "parcel-1", To::Pc);
            let pack = |done: u64| {
                let path = path.clone();
                async move {
                    let first = done / SEALED_CHUNK;
                    let mut file = File::open(path).await.unwrap();
                    file.seek(io::SeekFrom::Start(first * CHUNK)).await.unwrap();
                    let skip = (done % SEALED_CHUNK) as usize;
                    all(sealed(file, seal(), first, size, skip)).await.unwrap()
                }
            };
            let whole = pack(0).await;
            assert_eq!(whole.len() as u64, sealed_size(size));
            for done in [0, 1, sealed_size(size) / 2, sealed_size(size) - 1] {
                assert_eq!(
                    pack(done).await,
                    whole[done as usize..],
                    "отправка с {done}"
                );
            }
            for have in [0, size / 2, size - 1] {
                let first = have / CHUNK;
                let from = crumbs(&whole[(first * SEALED_CHUNK) as usize..]);
                let body = opened(from, seal(), first, size, (have % CHUNK) as usize);
                assert_eq!(
                    all(body).await.unwrap(),
                    plain[have as usize..],
                    "приём с {have}"
                );
            }
            let cut = crumbs(&whole[..whole.len() - 1]);
            assert!(all(opened(cut, seal(), 0, size, 0)).await.is_err());
        }
    }

    /// Весь путь через живой сервер. Запуск: `PIKIN_RELAY=http://localhost:… PIKIN_KEY=… cargo test -- --ignored courier`.
    #[tokio::test(flavor = "multi_thread")]
    #[ignore]
    async fn parcels_travel_both_ways_through_a_real_relay() {
        let _ = rustls::crypto::aws_lc_rs::default_provider().install_default();
        let settings = RelaySettings {
            url: std::env::var("PIKIN_RELAY").unwrap(),
            key: std::env::var("PIKIN_KEY").unwrap(),
        };
        try_out(&settings).await.unwrap();
        let wrong = RelaySettings {
            key: "не тот".into(),
            ..settings.clone()
        };
        assert_eq!(
            try_out(&wrong).await.unwrap_err().to_string(),
            "ключ не подошёл"
        );

        let dir = tempfile::tempdir().unwrap();
        let engine = Engine::open(&dir.path().join("data"), dir.path(), "Комп".into(), |_| {});
        let engine = Arc::new(engine.unwrap());
        let code = engine.pairing.offer();
        engine
            .pair(&code, "p1".into(), "Тест".into())
            .unwrap()
            .unwrap();
        engine.set_relay(Some(settings.clone())).unwrap();
        let link = engine.links().unwrap().unwrap().1.remove(0).1;
        let key = URL_SAFE_NO_PAD.decode(&link.key).unwrap();
        let work = tokio::spawn(run(engine.clone()));
        wait_for(|| engine.relay_status() == Status::Online).await;

        // Телефон шлёт на комп. Он отличается только своим ключом и направлением печати.
        let phone_link = Link {
            pc_token: link.phone_token.clone(),
            ..link
        };
        let phone = Relay::new(settings, phone_link).unwrap();
        let plain: Vec<u8> = (0..3 * CHUNK + 5).map(|n| (n % 253) as u8).collect();
        let source = dir.path().join("source");
        std::fs::write(&source, &plain).unwrap();
        let seal = || Seal::new(&key, "from-phone-1", To::Pc);
        let label = serde_json::json!({ "name": "Котик.jpg", "size": plain.len(), "batchSize": 2 });
        let label = seal().seal_label(label.to_string().as_bytes());
        let size = sealed_size(plain.len() as u64);
        let whole = all(sealed(
            File::open(&source).await.unwrap(),
            seal(),
            0,
            plain.len() as u64,
            0,
        ));
        let whole = whole.await.unwrap();
        let half = whole.len() / 2;
        phone
            .upload(
                "from-phone-1",
                &label,
                size,
                0,
                whole[..half].to_vec().into(),
            )
            .await
            .unwrap();
        assert_eq!(phone.uploaded("from-phone-1").await.unwrap(), half as u64);
        let rest = whole[half..].to_vec();
        phone
            .upload("from-phone-1", &label, size, half as u64, rest.into())
            .await
            .unwrap();
        wait_for(|| engine.board.is_done("from-phone-1")).await;
        assert_eq!(
            std::fs::read(engine.folder().join("Котик.jpg")).unwrap(),
            plain
        );
        sleep(Duration::from_millis(300)).await;
        assert_eq!(
            phone.uploaded("from-phone-1").await.unwrap(),
            0,
            "сервер всё забыл"
        );

        // Комп шлёт на телефон, а тот не приходит: посылка должна оказаться на сервере.
        engine.outgoing.add_file("p1", &source).unwrap();
        let id = engine.outgoing.waiting("p1")[0].id.clone();
        engine.outgoing_added.notify_one();
        wait_for(|| engine.outgoing.waiting("p1").is_empty()).await;
        let waiting = phone.inbox().await.unwrap().remove(0);
        assert_eq!((waiting.id.as_str(), waiting.size), (id.as_str(), size));
        let seal = Seal::new(&key, &id, To::Phone);
        let label = String::from_utf8(seal.open_label(&waiting.meta).unwrap()).unwrap();
        assert!(label.contains("\"source\""), "{label}");
        let body = phone.download(&id, 0).await.unwrap().bytes_stream().boxed();
        let got = all(opened(body, seal, 0, plain.len() as u64, 0))
            .await
            .unwrap();
        assert_eq!(got, plain);
        phone.remove(&id).await.unwrap();
        work.abort();
    }

    async fn wait_for(ready: impl Fn() -> bool) {
        let poll = async {
            while !ready() {
                sleep(Duration::from_millis(100)).await;
            }
        };
        timeout(Duration::from_secs(40), poll)
            .await
            .expect("не дождались");
    }
}

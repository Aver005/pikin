//! Дверь для телефона: TLS со своим сертификатом, дальше ключ из связки.

use std::{
    io::{self, SeekFrom},
    net::{IpAddr, Ipv4Addr, SocketAddr, TcpListener},
    sync::Arc,
};

use axum::{
    Extension, Json, Router,
    body::Body,
    extract::{ConnectInfo, DefaultBodyLimit, Path, Query, Request, State},
    http::{
        HeaderMap, StatusCode,
        header::{AUTHORIZATION, CONTENT_LENGTH},
    },
    middleware::{self, Next},
    response::{IntoResponse, Response},
    routing::{get, post},
};
use axum_server::tls_rustls::RustlsConfig;
use base64::{Engine as _, engine::general_purpose::URL_SAFE_NO_PAD};
use futures_util::StreamExt;
use serde::{Deserialize, Serialize};
use serde_json::json;
use tokio::{
    fs::File,
    io::{AsyncReadExt, AsyncSeekExt},
};
use tokio_util::io::ReaderStream;

use crate::{
    engine::{Engine, addresses},
    incoming::{FileMeta, ReceiveError, Received, SILENCE},
    outgoing::Parcel,
    secret,
    settings::Phone,
};

const MAX_LABEL: usize = 80;
/// Сюда стучатся незнакомцы: больше пары килобайт памяти им не даём.
const MAX_PAIR_BODY: usize = 4096;
const HAND_OUT: usize = 256 * 1024;

pub async fn serve(core: Arc<Engine>, listener: TcpListener) -> io::Result<()> {
    let tls =
        RustlsConfig::from_der(vec![core.identity.cert.clone()], core.identity.key.clone()).await?;
    axum_server::from_tcp_rustls(listener, tls)?
        .serve(router(core).into_make_service_with_connect_info::<SocketAddr>())
        .await
}

/// Порт записан в телефоне, поэтому занятый порт — ошибка, а не повод взять соседний.
pub fn listen(port: u16) -> io::Result<TcpListener> {
    let listener = TcpListener::bind((Ipv4Addr::UNSPECIFIED, port))?;
    listener.set_nonblocking(true)?;
    Ok(listener)
}

pub fn router(core: Arc<Engine>) -> Router {
    Router::new()
        .route("/v1/hello", get(hello))
        .route("/v1/files/{id}", get(progress).put(receive))
        .route("/v1/relay", get(relay))
        .route("/v1/outbox", get(outbox))
        .route("/v1/outbox/{id}", get(hand_out).delete(handed))
        .route_layer(middleware::from_fn_with_state(core.clone(), known_phone))
        .route(
            "/v1/pair",
            post(pair).layer(DefaultBodyLimit::max(MAX_PAIR_BODY)),
        )
        .layer(middleware::from_fn(from_home))
        .with_state(core)
}

/// Слушаем все сетевые карты, но отвечаем только соседям по частной сети.
async fn from_home(
    ConnectInfo(peer): ConnectInfo<SocketAddr>,
    request: Request,
    next: Next,
) -> Response {
    let near = matches!(peer.ip(), IpAddr::V4(ip) if ip.is_private() || ip.is_loopback());
    if near {
        next.run(request).await
    } else {
        StatusCode::NOT_FOUND.into_response()
    }
}

async fn known_phone(
    State(core): State<Arc<Engine>>,
    mut request: Request,
    next: Next,
) -> Response {
    let token = request
        .headers()
        .get(AUTHORIZATION)
        .and_then(|value| value.to_str().ok())
        .and_then(|value| value.strip_prefix("Bearer "));
    let Some(phone) = token.and_then(|token| core.phone_by(token)) else {
        return ApiError::Stranger.into_response();
    };
    request.extensions_mut().insert(phone);
    next.run(request).await
}

async fn hello(
    State(core): State<Arc<Engine>>,
    Extension(phone): Extension<Phone>,
) -> impl IntoResponse {
    let settings = core.settings.get();
    // Отпечаток связки: по нему телефон видит, что адрес сервера пора спросить заново.
    let relay = settings.relay.as_ref().zip(phone.link.as_ref());
    let relay = relay.map(|(relay, link)| secret::hash(format!("{} {}", relay.url, link.id)));
    Json(json!({
        "id": settings.device_id,
        "name": settings.name,
        "addresses": addresses(settings.port),
        "relay": relay,
        "waiting": core.outgoing.waiting(&phone.id).len(),
    }))
}

/// Как найти комп вне дома. Ключ шифрования едет только здесь, по домашней сети и под TLS.
async fn relay(
    State(core): State<Arc<Engine>>,
    Extension(phone): Extension<Phone>,
) -> Result<impl IntoResponse, ApiError> {
    let relay = core.settings.read(|settings| settings.relay.clone());
    let (relay, link) = relay.zip(phone.link).ok_or(ApiError::Nothing)?;
    Ok(Json(json!({
        "url": relay.url,
        "link": link.id,
        "key": link.key,
        "token": link.phone_token,
    })))
}

async fn outbox(
    State(core): State<Arc<Engine>>,
    Extension(phone): Extension<Phone>,
) -> impl IntoResponse {
    let parcels = core.outgoing.waiting(&phone.id);
    Json(json!(
        parcels.iter().map(Parcel::notice).collect::<Vec<_>>()
    ))
}

async fn hand_out(
    State(core): State<Arc<Engine>>,
    Extension(phone): Extension<Phone>,
    Path(id): Path<String>,
    Query(Offset { offset }): Query<Offset>,
) -> Result<Response, ApiError> {
    let parcel = core
        .outgoing
        .find(&phone.id, &id)
        .ok_or(ApiError::Nothing)?;
    let mut file = File::open(&parcel.path)
        .await
        .map_err(|_| ApiError::Nothing)?;
    let offset = offset.min(parcel.size);
    file.seek(SeekFrom::Start(offset))
        .await
        .map_err(|_| ApiError::Nothing)?;
    // Файл могут дописывать прямо сейчас: отдаём ровно обещанное.
    let left = parcel.size - offset;
    let stream = ReaderStream::with_capacity(file.take(left), HAND_OUT);
    let stream = stream.inspect(move |_| core.outgoing.touch(&id));
    Ok(([(CONTENT_LENGTH, left)], Body::from_stream(stream)).into_response())
}

async fn handed(
    State(core): State<Arc<Engine>>,
    Extension(phone): Extension<Phone>,
    Path(id): Path<String>,
) -> Result<impl IntoResponse, ApiError> {
    core.outgoing
        .find(&phone.id, &id)
        .ok_or(ApiError::Nothing)?;
    core.delivered(&phone, &id).map_err(ReceiveError::Disk)?;
    Ok(Json(json!({ "ok": true })))
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct PairRequest {
    code: String,
    phone_id: String,
    phone_name: String,
}

async fn pair(
    State(core): State<Arc<Engine>>,
    Json(request): Json<PairRequest>,
) -> Result<impl IntoResponse, ApiError> {
    let short = |text: &str| text.chars().take(MAX_LABEL).collect::<String>();
    let token = core
        .pair(
            &request.code,
            short(&request.phone_id),
            short(&request.phone_name),
        )
        .map_err(ReceiveError::Disk)?
        .ok_or(ApiError::OldCode)?;
    Ok(Json(
        json!({ "token": token, "name": core.settings.get().name }),
    ))
}

#[derive(Serialize)]
struct Progress {
    received: u64,
    done: bool,
}

async fn progress(
    State(core): State<Arc<Engine>>,
    Path(id): Path<String>,
) -> Result<Json<Progress>, ApiError> {
    let received = core.incoming().received(&id)?;
    Ok(Json(Progress {
        received,
        done: core.board.is_done(&id),
    }))
}

#[derive(Deserialize)]
struct Offset {
    #[serde(default)]
    offset: u64,
}

async fn receive(
    State(core): State<Arc<Engine>>,
    Path(id): Path<String>,
    Query(Offset { offset }): Query<Offset>,
    headers: HeaderMap,
    body: Body,
) -> Result<Json<Progress>, ApiError> {
    let meta = file_meta(&headers).ok_or(ApiError::BadMeta)?;
    if core.board.is_done(&id) {
        return Ok(Json(Progress {
            received: meta.size,
            done: true,
        }));
    }
    let incoming = core.incoming();
    match incoming
        .append(&id, &meta, offset, SILENCE, body.into_data_stream())
        .await?
    {
        Received::Partly(received) => Ok(Json(Progress {
            received,
            done: false,
        })),
        Received::Whole { path, ours } => {
            core.arrived(&id, &meta, path, ours)
                .map_err(ReceiveError::Disk)?;
            Ok(Json(Progress {
                received: meta.size,
                done: true,
            }))
        }
    }
}

// Имя бывает на любом языке, а заголовок — только ASCII. Отсюда base64.
fn file_meta(headers: &HeaderMap) -> Option<FileMeta> {
    let bytes = URL_SAFE_NO_PAD.decode(headers.get("x-file")?).ok()?;
    serde_json::from_slice(&bytes).ok()
}

enum ApiError {
    Stranger,
    OldCode,
    BadMeta,
    Nothing,
    Receive(ReceiveError),
}

impl From<ReceiveError> for ApiError {
    fn from(error: ReceiveError) -> Self {
        Self::Receive(error)
    }
}

impl IntoResponse for ApiError {
    fn into_response(self) -> Response {
        let (status, code) = match &self {
            Self::Stranger => (StatusCode::UNAUTHORIZED, "stranger"),
            Self::OldCode => (StatusCode::FORBIDDEN, "old_code"),
            Self::Nothing => (StatusCode::NOT_FOUND, "nothing"),
            Self::BadMeta => (StatusCode::BAD_REQUEST, "bad_meta"),
            Self::Receive(error) => match error {
                ReceiveError::BadId => (StatusCode::BAD_REQUEST, "bad_id"),
                ReceiveError::WrongSize => (StatusCode::BAD_REQUEST, "wrong_size"),
                ReceiveError::Busy => (StatusCode::CONFLICT, "busy"),
                ReceiveError::WrongOffset(received) => {
                    let body = json!({ "error": "wrong_offset", "received": received });
                    return (StatusCode::CONFLICT, Json(body)).into_response();
                }
                ReceiveError::Broken => (StatusCode::REQUEST_TIMEOUT, "broken"),
                ReceiveError::Disk(error) => {
                    eprintln!("не записали файл: {error}");
                    (StatusCode::INSUFFICIENT_STORAGE, "disk")
                }
            },
        };
        (status, Json(json!({ "error": code }))).into_response()
    }
}

#[cfg(test)]
mod tests {
    use std::sync::{
        Mutex,
        atomic::{AtomicUsize, Ordering},
    };

    use axum::{body::to_bytes, http::Method};
    use serde_json::Value;
    use tower::ServiceExt;

    use super::*;
    use crate::engine::Event;

    const ID: &str = "0b7d5a52-1111-4222-8333-944455556666";

    struct Home {
        _dir: tempfile::TempDir,
        core: Arc<Engine>,
        alone: Arc<AtomicUsize>,
        peer: Mutex<SocketAddr>,
    }

    impl Home {
        fn new() -> Self {
            let dir = tempfile::tempdir().unwrap();
            let alone = Arc::new(AtomicUsize::new(0));
            let seen = alone.clone();
            let core = Engine::open(
                &dir.path().join("data"),
                dir.path(),
                "Комп".into(),
                move |event| {
                    if matches!(event, Event::ArrivedAlone(_)) {
                        seen.fetch_add(1, Ordering::Relaxed);
                    }
                },
            )
            .unwrap();
            let peer = Mutex::new("192.168.1.65:5000".parse().unwrap());
            Self {
                _dir: dir,
                core: Arc::new(core),
                alone,
                peer,
            }
        }

        async fn call(
            &self,
            method: Method,
            path: &str,
            headers: &[(&str, String)],
            body: impl Into<Body>,
        ) -> (StatusCode, Value) {
            let mut request = Request::builder().method(method).uri(path);
            for (name, value) in headers {
                request = request.header(*name, value);
            }
            let mut request = request.body(body.into()).unwrap();
            request
                .extensions_mut()
                .insert(ConnectInfo(*self.peer.lock().unwrap()));
            let response = router(self.core.clone()).oneshot(request).await.unwrap();
            let status = response.status();
            let bytes = to_bytes(response.into_body(), 10_000).await.unwrap();
            (status, serde_json::from_slice(&bytes).unwrap_or_default())
        }

        async fn pair(&self) -> (&'static str, String) {
            let invite = tauri::Url::parse(&self.core.invite()).unwrap();
            let code = invite
                .query_pairs()
                .find(|(k, _)| k == "code")
                .unwrap()
                .1
                .into_owned();
            let body = json!({ "code": code, "phoneId": "p1", "phoneName": "Тест 1" }).to_string();
            let json = [("content-type", "application/json".to_owned())];
            let (status, reply) = self
                .call(Method::POST, "/v1/pair", &json, body.clone())
                .await;
            assert_eq!(status, StatusCode::OK);
            let (again, _) = self.call(Method::POST, "/v1/pair", &json, body).await;
            assert_eq!(again, StatusCode::FORBIDDEN, "код должен сгорать");
            (
                "authorization",
                format!("Bearer {}", reply["token"].as_str().unwrap()),
            )
        }
    }

    fn about(name: &str, size: usize, batch: u32) -> (&'static str, String) {
        let meta = json!({ "name": name, "size": size, "batchSize": batch }).to_string();
        ("x-file", URL_SAFE_NO_PAD.encode(meta))
    }

    #[tokio::test]
    async fn strangers_get_nothing() {
        let home = Home::new();
        let put = format!("/v1/files/{ID}");
        for (method, path) in [(Method::GET, "/v1/hello"), (Method::PUT, put.as_str())] {
            let (status, _) = home.call(method, path, &[about("a.jpg", 1, 1)], "x").await;
            assert_eq!(status, StatusCode::UNAUTHORIZED);
        }
        let key = home.pair().await;
        *home.peer.lock().unwrap() = "26.1.2.3:5000".parse().unwrap();
        let (status, _) = home.call(Method::GET, "/v1/hello", &[key], "").await;
        assert_eq!(
            status,
            StatusCode::NOT_FOUND,
            "чужая сеть не должна видеть комп"
        );
    }

    #[tokio::test]
    async fn file_lands_on_the_board_once() {
        let home = Home::new();
        let key = home.pair().await;
        let path = format!("/v1/files/{ID}");
        let headers = [key, about("Котик.jpg", 6, 1)];
        let (_, half) = home.call(Method::PUT, &path, &headers, "abc").await;
        assert_eq!(half, json!({ "received": 3, "done": false }));
        assert!(home.core.board.items().is_empty());

        let (status, reply) = home.call(Method::PUT, &path, &headers, "abc").await;
        assert_eq!(
            (status, &reply["received"]),
            (StatusCode::CONFLICT, &json!(3))
        );

        let rest = format!("{path}?offset=3");
        let (_, whole) = home.call(Method::PUT, &rest, &headers, "def").await;
        assert_eq!(whole["done"], true);
        // Ответ потерялся, телефон спросил ещё раз.
        let (_, repeat) = home.call(Method::PUT, &path, &headers, "abcdef").await;
        assert_eq!(repeat["done"], true);

        let items = home.core.board.items();
        assert_eq!(items.len(), 1);
        assert_eq!(items[0].name, "Котик.jpg");
        assert_eq!(home.alone.load(Ordering::Relaxed), 1);
    }

    #[tokio::test]
    async fn phone_takes_what_waits_for_it() {
        let home = Home::new();
        let key = home.pair().await;
        let phone = home.core.receiver().unwrap();
        let file = home._dir.path().join("отчёт.pdf");
        std::fs::write(&file, "0123456789").unwrap();
        home.core.outgoing.add_file(&phone.id, &file).unwrap();

        let (_, hello) = home
            .call(Method::GET, "/v1/hello", std::slice::from_ref(&key), "")
            .await;
        assert_eq!(
            (&hello["waiting"], &hello["relay"]),
            (&json!(1), &Value::Null)
        );
        let (_, list) = home
            .call(Method::GET, "/v1/outbox", std::slice::from_ref(&key), "")
            .await;
        assert_eq!(
            (&list[0]["name"], &list[0]["size"]),
            (&json!("отчёт.pdf"), &json!(10))
        );
        let path = format!("/v1/outbox/{}", list[0]["id"].as_str().unwrap());
        // Хвост «89» — это ещё и правильный JSON, поэтому читается тем же помощником.
        let (_, tail) = home
            .call(
                Method::GET,
                &format!("{path}?offset=8"),
                std::slice::from_ref(&key),
                "",
            )
            .await;
        assert_eq!(tail, json!(89));
        assert!(
            home.core
                .outgoing
                .is_moving(list[0]["id"].as_str().unwrap(), SILENCE)
        );
        home.call(Method::DELETE, &path, std::slice::from_ref(&key), "")
            .await;
        let (gone, _) = home.call(Method::GET, &path, &[key], "").await;
        assert_eq!(gone, StatusCode::NOT_FOUND);
        assert!(file.exists());
    }

    #[tokio::test]
    async fn relay_address_is_told_only_when_there_is_one() {
        let home = Home::new();
        let key = home.pair().await;
        let (none, _) = home
            .call(Method::GET, "/v1/relay", std::slice::from_ref(&key), "")
            .await;
        assert_eq!(none, StatusCode::NOT_FOUND);
        let settings = crate::relay::RelaySettings {
            url: "https://r".into(),
            key: "секрет".into(),
        };
        home.core.set_relay(Some(settings)).unwrap();
        home.core.links().unwrap();
        let (_, relay) = home.call(Method::GET, "/v1/relay", &[key], "").await;
        assert_eq!(relay["url"], "https://r");
        assert!(
            !relay.to_string().contains("секрет"),
            "ключ сервера телефону не нужен"
        );
    }

    #[tokio::test]
    async fn note_keeps_its_text() {
        let home = Home::new();
        let text = "Купить молоко\nи хлеб";
        let meta = json!({ "name": "Купить молоко.txt", "size": text.len(), "note": true });
        let headers = [
            home.pair().await,
            ("x-file", URL_SAFE_NO_PAD.encode(meta.to_string())),
        ];
        home.call(Method::PUT, &format!("/v1/files/{ID}"), &headers, text)
            .await;
        let item = home.core.board.items().remove(0);
        assert_eq!(
            (item.kind, item.text.as_deref()),
            (crate::board::Kind::Note, Some(text))
        );
    }

    #[tokio::test]
    async fn batch_leaves_the_clipboard_alone() {
        let home = Home::new();
        let headers = [home.pair().await, about("a.jpg", 3, 2)];
        home.call(Method::PUT, &format!("/v1/files/{ID}"), &headers, "abc")
            .await;
        assert_eq!(home.core.board.items().len(), 1);
        assert_eq!(home.alone.load(Ordering::Relaxed), 0);
    }
}

//! Разговор с сервером-передатчиком от имени одной связки «этот комп — этот телефон».

use std::{io, time::Duration};

use reqwest::{Client, Method, RequestBuilder, Response, StatusCode, Url};
use serde::{Deserialize, Serialize};
use serde_json::json;
use tokio::time::timeout;

use crate::secret;

const CONNECT: Duration = Duration::from_secs(10);
const ANSWER: Duration = Duration::from_secs(20);

/// Адрес своего сервера и ключ, с которым он разрешает заводить связки.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct RelaySettings {
    pub url: String,
    pub key: String,
}

/// Общее у компа и телефона на сервере. `key` шифрует файлы, серверу он не известен.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Link {
    pub id: String,
    pub key: String,
    pub pc_token: String,
    pub phone_token: String,
}

impl Link {
    pub fn fresh() -> Self {
        let [id, key, pc_token, phone_token] = std::array::from_fn(|_| secret::random());
        Self {
            id,
            key,
            pc_token,
            phone_token,
        }
    }
}

#[derive(Deserialize)]
pub struct Waiting {
    pub id: String,
    pub size: u64,
    pub meta: String,
}

#[derive(Clone)]
pub struct Relay {
    http: Client,
    settings: RelaySettings,
    link: Link,
}

impl Relay {
    pub fn new(settings: RelaySettings, link: Link) -> io::Result<Self> {
        let http = Client::builder()
            .user_agent("pikin")
            .connect_timeout(CONNECT)
            .build()
            .map_err(io::Error::other)?;
        Ok(Self {
            http,
            settings,
            link,
        })
    }

    pub async fn register(&self) -> io::Result<()> {
        let body = json!({
            "pc": secret::hash(&self.link.pc_token),
            "phone": secret::hash(&self.link.phone_token),
        });
        let request = self
            .request(Method::PUT, "")
            .header("x-access-key", &self.settings.key);
        let request = request
            .header("content-type", "application/json")
            .body(body.to_string());
        send(request).await.map(drop)
    }

    pub async fn unregister(&self) -> io::Result<()> {
        send(self.request(Method::DELETE, "")).await.map(drop)
    }

    pub async fn inbox(&self) -> io::Result<Vec<Waiting>> {
        let answer = send(self.request(Method::GET, "/inbox")).await?;
        serde_json::from_slice(&answer.bytes().await.map_err(io::Error::other)?)
            .map_err(io::Error::other)
    }

    /// Открытый поток событий: без общего срока, живость проверяет вызвавший.
    pub async fn events(&self) -> io::Result<Response> {
        open(self.request(Method::GET, "/events")).await
    }

    pub async fn download(&self, id: &str, offset: u64) -> io::Result<Response> {
        let path = format!("/parcels/{id}?offset={offset}");
        open(self.request(Method::GET, &path)).await
    }

    pub async fn remove(&self, id: &str) -> io::Result<()> {
        send(self.request(Method::DELETE, &format!("/parcels/{id}")))
            .await
            .map(drop)
    }

    pub async fn wake(&self) -> io::Result<()> {
        send(self.request(Method::POST, "/wake")).await.map(drop)
    }

    /// Сколько байт конверта уже на сервере.
    pub async fn uploaded(&self, id: &str) -> io::Result<u64> {
        let request = self.request(Method::HEAD, &format!("/parcels/{id}"));
        let answer = request
            .timeout(ANSWER)
            .send()
            .await
            .map_err(io::Error::other)?;
        if answer.status() == StatusCode::NOT_FOUND {
            return Ok(0);
        }
        let answer = accept(Ok(answer))?;
        let received = answer
            .headers()
            .get("x-received")
            .and_then(|v| v.to_str().ok());
        Ok(received.and_then(|v| v.parse().ok()).unwrap_or(0))
    }

    pub async fn upload(
        &self,
        id: &str,
        label: &str,
        size: u64,
        offset: u64,
        body: reqwest::Body,
    ) -> io::Result<()> {
        let request = self.request(Method::PUT, &format!("/parcels/{id}?offset={offset}"));
        let request = request
            .header("x-size", size)
            .header("x-meta", label)
            .body(body);
        accept(request.send().await).map(drop)
    }

    fn request(&self, method: Method, path: &str) -> RequestBuilder {
        let url = format!("{}/v1/links/{}{path}", self.settings.url, self.link.id);
        self.http
            .request(method, url)
            .bearer_auth(&self.link.pc_token)
    }
}

/// Ждём только начала ответа: само тело может ехать сколько угодно.
async fn open(request: RequestBuilder) -> io::Result<Response> {
    let answer = timeout(ANSWER, request.send()).await;
    accept(answer.map_err(|_| io::Error::other("сервер молчит"))?)
}

async fn send(request: RequestBuilder) -> io::Result<Response> {
    accept(request.timeout(ANSWER).send().await)
}

fn accept(answer: reqwest::Result<Response>) -> io::Result<Response> {
    let answer = answer.map_err(|error| {
        io::Error::other(if error.is_connect() || error.is_timeout() {
            "сервер не отвечает".to_owned()
        } else if error.is_builder() {
            // Русскую букву в заголовок не вписать, а в настоящем ключе её и не бывает.
            "ключ не подошёл".to_owned()
        } else {
            error.to_string()
        })
    })?;
    match answer.status() {
        StatusCode::UNAUTHORIZED => Err(io::Error::other("ключ не подошёл")),
        status if status.is_success() => Ok(answer),
        status => Err(io::Error::other(format!("сервер ответил {status}"))),
    }
}

/// Приводит адрес к виду `https://имя`. Без шифрования пускаем только на этот же комп.
pub fn clean_url(raw: &str) -> Result<String, String> {
    let raw = raw.trim().trim_end_matches('/');
    let full = if raw.contains("://") {
        raw.to_owned()
    } else {
        format!("https://{raw}")
    };
    let url = Url::parse(&full).map_err(|_| "это не похоже на адрес".to_owned())?;
    let local = matches!(url.host_str(), Some("localhost" | "127.0.0.1"));
    if url.host_str().is_none() || !(url.scheme() == "https" || url.scheme() == "http" && local) {
        return Err("нужен адрес с https".into());
    }
    Ok(url.as_str().trim_end_matches('/').to_owned())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn address_is_forgiving_but_encrypted() {
        assert_eq!(
            clean_url(" pikin.example.com/ ").unwrap(),
            "https://pikin.example.com"
        );
        assert_eq!(
            clean_url("http://localhost:3000").unwrap(),
            "http://localhost:3000"
        );
        assert!(clean_url("http://pikin.example.com").is_err());
        assert!(clean_url("ftp://a").is_err());
        assert!(clean_url("").is_err());
    }
}

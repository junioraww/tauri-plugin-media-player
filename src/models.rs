use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Deserialize, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct LoadAndPlayRequest {
    pub id: String,
    pub url: Option<String>,
    pub title: String,
    pub subtitle: Option<String>,
    pub artwork_url: Option<String>,
    pub duration_sec: Option<f64>,
    pub speed: Option<f64>,
    pub has_prev: Option<bool>,
    pub has_next: Option<bool>,
    pub chat_id: Option<String>,
    pub message_id: Option<String>,
    pub sender_id: Option<String>,
    pub account_id: Option<String>,
    /// "native" (Android/iOS native engine) or "metadataOnly" (WebView plays audio, OS shows controls)
    pub mode: Option<String>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SeekRequest {
    pub position_sec: f64,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SetSpeedRequest {
    pub speed: f64,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct UpdateMetadataRequest {
    pub id: Option<String>,
    pub title: Option<String>,
    pub subtitle: Option<String>,
    pub artwork_url: Option<String>,
    pub duration_sec: Option<f64>,
    pub has_prev: Option<bool>,
    pub has_next: Option<bool>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncStateRequest {
    pub id: Option<String>,
    pub is_playing: bool,
    pub position_sec: f64,
    pub duration_sec: Option<f64>,
    pub speed: Option<f64>,
}

#[derive(Debug, Clone, Default, Deserialize, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ActionResponse {
    pub ok: bool,
}

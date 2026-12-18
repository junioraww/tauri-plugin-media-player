use serde::de::DeserializeOwned;
use serde::Serialize;
use souvlaki::{
    MediaControlEvent, MediaControls, MediaMetadata, MediaPlayback, MediaPosition, PlatformConfig,
    SeekDirection,
};
use std::sync::Mutex;
use std::time::Duration;
use tauri::{plugin::PluginApi, AppHandle, Emitter, Manager, Runtime};

use crate::{
    ActionResponse, LoadAndPlayRequest, Result, SeekRequest, SetSpeedRequest, SyncStateRequest,
    UpdateMetadataRequest,
};

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
struct MediaActionEvent {
    action: String,
    position_sec: Option<f64>,
    offset_sec: Option<f64>,
    volume: Option<f64>,
}

#[derive(Default)]
struct CachedMeta {
    id: Option<String>,
    title: String,
    subtitle: Option<String>,
    artwork_url: Option<String>,
    duration_sec: Option<f64>,
}

pub struct MediaPlayer<R: Runtime> {
    app: AppHandle<R>,
    controls: Mutex<Option<MediaControls>>,
    meta: Mutex<CachedMeta>,
}

pub fn init<R: Runtime, C: DeserializeOwned>(
    app: &AppHandle<R>,
    _api: PluginApi<R, C>,
) -> Result<MediaPlayer<R>> {
    let controls = create_controls(app);
    Ok(MediaPlayer {
        app: app.clone(),
        controls: Mutex::new(controls),
        meta: Mutex::new(CachedMeta::default()),
    })
}

fn create_controls<R: Runtime>(app: &AppHandle<R>) -> Option<MediaControls> {
    #[cfg(not(target_os = "windows"))]
    let hwnd = None;

    #[cfg(target_os = "windows")]
    let hwnd = {
        use raw_window_handle::{HasWindowHandle, RawWindowHandle};
        app.get_webview_window("main").and_then(|win| {
            win.window_handle().ok().and_then(|h| match h.as_raw() {
                RawWindowHandle::Win32(handle) => {
                    Some(handle.hwnd.get() as *mut std::ffi::c_void)
                }
                _ => None,
            })
        })
    };

    let display_name: &'static str = Box::leak(
        app.config()
            .product_name
            .clone()
            .unwrap_or_else(|| "Tauri App".to_string())
            .into_boxed_str(),
    );
    let dbus_name: &'static str = Box::leak(
        app.config()
            .identifier
            .replace('-', "_")
            .into_boxed_str(),
    );

    let config = PlatformConfig {
        dbus_name,
        display_name,
        hwnd,
    };

    let mut controls = match MediaControls::new(config) {
        Ok(c) => c,
        Err(e) => {
            eprintln!("[media-player] failed to initialize souvlaki MediaControls: {e:?}");
            return None;
        }
    };

    let app_handle = app.clone();
    if let Err(e) = controls.attach(move |event: MediaControlEvent| {
        let payload = match event {
            MediaControlEvent::Play => MediaActionEvent {
                action: "play".into(),
                position_sec: None,
                offset_sec: None,
                volume: None,
            },
            MediaControlEvent::Pause => MediaActionEvent {
                action: "pause".into(),
                position_sec: None,
                offset_sec: None,
                volume: None,
            },
            MediaControlEvent::Toggle => MediaActionEvent {
                action: "toggle".into(),
                position_sec: None,
                offset_sec: None,
                volume: None,
            },
            MediaControlEvent::Next => MediaActionEvent {
                action: "next".into(),
                position_sec: None,
                offset_sec: None,
                volume: None,
            },
            MediaControlEvent::Previous => MediaActionEvent {
                action: "prev".into(),
                position_sec: None,
                offset_sec: None,
                volume: None,
            },
            MediaControlEvent::Stop => MediaActionEvent {
                action: "stop".into(),
                position_sec: None,
                offset_sec: None,
                volume: None,
            },
            MediaControlEvent::Seek(dir) => MediaActionEvent {
                action: "seekBy".into(),
                position_sec: None,
                offset_sec: Some(match dir {
                    SeekDirection::Forward => 10.0,
                    SeekDirection::Backward => -10.0,
                }),
                volume: None,
            },
            MediaControlEvent::SeekBy(dir, dur) => {
                let secs = dur.as_secs_f64();
                MediaActionEvent {
                    action: "seekBy".into(),
                    position_sec: None,
                    offset_sec: Some(match dir {
                        SeekDirection::Forward => secs,
                        SeekDirection::Backward => -secs,
                    }),
                    volume: None,
                }
            }
            MediaControlEvent::SetPosition(pos) => MediaActionEvent {
                action: "seek".into(),
                position_sec: Some(pos.0.as_secs_f64()),
                offset_sec: None,
                volume: None,
            },
            MediaControlEvent::SetVolume(vol) => MediaActionEvent {
                action: "setVolume".into(),
                position_sec: None,
                offset_sec: None,
                volume: Some(vol),
            },
            MediaControlEvent::Raise => {
                if let Some(win) = app_handle.get_webview_window("main") {
                    let _ = win.show();
                    let _ = win.set_focus();
                }
                return;
            }
            MediaControlEvent::Quit | MediaControlEvent::OpenUri(_) => return,
        };
        let _ = app_handle.emit("media://action", payload);
    }) {
        eprintln!("[media-player] failed to attach souvlaki listener: {e:?}");
    }

    Some(controls)
}

fn apply_metadata(controls: &mut MediaControls, meta: &CachedMeta) {
    let duration = meta
        .duration_sec
        .filter(|d| d.is_finite() && *d > 0.0)
        .map(Duration::from_secs_f64);

    let _ = controls.set_metadata(MediaMetadata {
        title: Some(meta.title.as_str()),
        artist: meta.subtitle.as_deref(),
        album: None,
        cover_url: meta.artwork_url.as_deref(),
        duration,
    });
}

impl<R: Runtime> MediaPlayer<R> {
    fn ensure_controls(&self) -> std::sync::MutexGuard<'_, Option<MediaControls>> {
        let mut guard = self.controls.lock().unwrap();
        if guard.is_none() {
            *guard = create_controls(&self.app);
        }
        guard
    }

    pub fn load_and_play(&self, req: LoadAndPlayRequest) -> Result<ActionResponse> {
        {
            let mut meta = self.meta.lock().unwrap();
            meta.id = Some(req.id);
            meta.title = req.title;
            meta.subtitle = req.subtitle;
            meta.artwork_url = req.artwork_url;
            meta.duration_sec = req.duration_sec;
        }

        let mut guard = self.ensure_controls();
        if let Some(controls) = guard.as_mut() {
            let meta = self.meta.lock().unwrap();
            apply_metadata(controls, &meta);
            let _ = controls.set_playback(MediaPlayback::Playing {
                progress: Some(MediaPosition(Duration::ZERO)),
            });
        }
        Ok(ActionResponse { ok: true })
    }

    pub fn pause(&self) -> Result<ActionResponse> {
        let mut guard = self.controls.lock().unwrap();
        if let Some(controls) = guard.as_mut() {
            let _ = controls.set_playback(MediaPlayback::Paused { progress: None });
        }
        Ok(ActionResponse { ok: true })
    }

    pub fn resume(&self) -> Result<ActionResponse> {
        let mut guard = self.controls.lock().unwrap();
        if let Some(controls) = guard.as_mut() {
            let _ = controls.set_playback(MediaPlayback::Playing { progress: None });
        }
        Ok(ActionResponse { ok: true })
    }

    pub fn stop(&self) -> Result<ActionResponse> {
        {
            let mut meta = self.meta.lock().unwrap();
            *meta = CachedMeta::default();
        }
        let mut guard = self.controls.lock().unwrap();
        if let Some(controls) = guard.as_mut() {
            let _ = controls.set_playback(MediaPlayback::Stopped);
        }
        Ok(ActionResponse { ok: true })
    }

    pub fn seek(&self, _req: SeekRequest) -> Result<ActionResponse> {
        Ok(ActionResponse { ok: true })
    }

    pub fn set_speed(&self, _req: SetSpeedRequest) -> Result<ActionResponse> {
        Ok(ActionResponse { ok: true })
    }

    pub fn update_metadata(&self, req: UpdateMetadataRequest) -> Result<ActionResponse> {
        {
            let mut meta = self.meta.lock().unwrap();
            if let (Some(cur_id), Some(req_id)) = (&meta.id, &req.id) {
                if cur_id != req_id {
                    return Ok(ActionResponse { ok: false });
                }
            }
            if let Some(title) = req.title {
                meta.title = title;
            }
            if req.subtitle.is_some() {
                meta.subtitle = req.subtitle;
            }
            if req.artwork_url.is_some() {
                meta.artwork_url = req.artwork_url;
            }
            if req.duration_sec.is_some() {
                meta.duration_sec = req.duration_sec;
            }
        }
        let mut guard = self.controls.lock().unwrap();
        if let Some(controls) = guard.as_mut() {
            let meta = self.meta.lock().unwrap();
            if meta.id.is_some() {
                apply_metadata(controls, &meta);
            }
        }
        Ok(ActionResponse { ok: true })
    }

    pub fn sync_state(&self, req: SyncStateRequest) -> Result<ActionResponse> {
        if let Some(dur) = req.duration_sec {
            let mut meta = self.meta.lock().unwrap();
            if meta.duration_sec != Some(dur) && dur.is_finite() && dur > 0.0 {
                meta.duration_sec = Some(dur);
                let mut guard = self.controls.lock().unwrap();
                if let Some(controls) = guard.as_mut() {
                    apply_metadata(controls, &meta);
                }
            }
        }

        let pos = if req.position_sec.is_finite() && req.position_sec >= 0.0 {
            Some(MediaPosition(Duration::from_secs_f64(req.position_sec)))
        } else {
            None
        };

        let mut guard = self.controls.lock().unwrap();
        if let Some(controls) = guard.as_mut() {
            let playback = if req.is_playing {
                MediaPlayback::Playing { progress: pos }
            } else {
                MediaPlayback::Paused { progress: pos }
            };
            let _ = controls.set_playback(playback);
        }
        Ok(ActionResponse { ok: true })
    }
}

use serde::de::DeserializeOwned;
use tauri::{
    plugin::{PluginApi, PluginHandle},
    AppHandle, Runtime,
};

use crate::{
    ActionResponse, LoadAndPlayRequest, Result, SeekRequest, SetSpeedRequest, SyncStateRequest,
    UpdateMetadataRequest,
};

#[cfg(target_os = "android")]
const PLUGIN_IDENTIFIER: &str = "app.tauri.mediaplayer";

#[cfg(target_os = "ios")]
tauri::ios_plugin_binding!(init_plugin_media_player);

pub fn init<R: Runtime, C: DeserializeOwned>(
    _app: &AppHandle<R>,
    api: PluginApi<R, C>,
) -> Result<MediaPlayer<R>> {
    #[cfg(target_os = "android")]
    let handle = api.register_android_plugin(PLUGIN_IDENTIFIER, "MediaPlayerPlugin")?;
    #[cfg(target_os = "ios")]
    let handle = api.register_ios_plugin(init_plugin_media_player)?;
    Ok(MediaPlayer(handle))
}

pub struct MediaPlayer<R: Runtime>(PluginHandle<R>);

impl<R: Runtime> MediaPlayer<R> {
    pub fn load_and_play(&self, req: LoadAndPlayRequest) -> Result<ActionResponse> {
        self.0
            .run_mobile_plugin("loadAndPlay", req)
            .map_err(Into::into)
    }

    pub fn pause(&self) -> Result<ActionResponse> {
        self.0.run_mobile_plugin("pause", ()).map_err(Into::into)
    }

    pub fn resume(&self) -> Result<ActionResponse> {
        self.0.run_mobile_plugin("resume", ()).map_err(Into::into)
    }

    pub fn stop(&self) -> Result<ActionResponse> {
        self.0.run_mobile_plugin("stop", ()).map_err(Into::into)
    }

    pub fn seek(&self, req: SeekRequest) -> Result<ActionResponse> {
        self.0.run_mobile_plugin("seek", req).map_err(Into::into)
    }

    pub fn set_speed(&self, req: SetSpeedRequest) -> Result<ActionResponse> {
        self.0
            .run_mobile_plugin("setSpeed", req)
            .map_err(Into::into)
    }

    pub fn update_metadata(&self, req: UpdateMetadataRequest) -> Result<ActionResponse> {
        self.0
            .run_mobile_plugin("updateMetadata", req)
            .map_err(Into::into)
    }

    pub fn sync_state(&self, req: SyncStateRequest) -> Result<ActionResponse> {
        self.0
            .run_mobile_plugin("syncState", req)
            .map_err(Into::into)
    }
}

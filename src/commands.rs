use tauri::{command, AppHandle, Runtime};

use crate::{
    ActionResponse, LoadAndPlayRequest, MediaPlayerExt, Result, SeekRequest, SetSpeedRequest,
    SyncStateRequest, UpdateMetadataRequest,
};

#[command]
pub(crate) async fn load_and_play<R: Runtime>(
    app: AppHandle<R>,
    payload: LoadAndPlayRequest,
) -> Result<ActionResponse> {
    app.media_player().load_and_play(payload)
}

#[command]
pub(crate) async fn pause<R: Runtime>(app: AppHandle<R>) -> Result<ActionResponse> {
    app.media_player().pause()
}

#[command]
pub(crate) async fn resume<R: Runtime>(app: AppHandle<R>) -> Result<ActionResponse> {
    app.media_player().resume()
}

#[command]
pub(crate) async fn stop<R: Runtime>(app: AppHandle<R>) -> Result<ActionResponse> {
    app.media_player().stop()
}

#[command]
pub(crate) async fn seek<R: Runtime>(
    app: AppHandle<R>,
    payload: SeekRequest,
) -> Result<ActionResponse> {
    app.media_player().seek(payload)
}

#[command]
pub(crate) async fn set_speed<R: Runtime>(
    app: AppHandle<R>,
    payload: SetSpeedRequest,
) -> Result<ActionResponse> {
    app.media_player().set_speed(payload)
}

#[command]
pub(crate) async fn update_metadata<R: Runtime>(
    app: AppHandle<R>,
    payload: UpdateMetadataRequest,
) -> Result<ActionResponse> {
    app.media_player().update_metadata(payload)
}

#[command]
pub(crate) async fn sync_state<R: Runtime>(
    app: AppHandle<R>,
    payload: SyncStateRequest,
) -> Result<ActionResponse> {
    app.media_player().sync_state(payload)
}

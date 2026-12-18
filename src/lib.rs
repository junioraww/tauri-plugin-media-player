use tauri::{
    plugin::{Builder, TauriPlugin},
    Manager, Runtime,
};

pub use models::*;

#[cfg(desktop)]
mod desktop;
#[cfg(mobile)]
mod mobile;

mod commands;
mod error;
mod models;

pub use error::{Error, Result};

#[cfg(desktop)]
use desktop::MediaPlayer;
#[cfg(mobile)]
use mobile::MediaPlayer;

pub trait MediaPlayerExt<R: Runtime> {
    fn media_player(&self) -> &MediaPlayer<R>;
}

impl<R: Runtime, T: Manager<R>> MediaPlayerExt<R> for T {
    fn media_player(&self) -> &MediaPlayer<R> {
        self.state::<MediaPlayer<R>>().inner()
    }
}

#[must_use]
pub fn init<R: Runtime>() -> TauriPlugin<R> {
    Builder::new("media-player")
        .invoke_handler(tauri::generate_handler![
            commands::load_and_play,
            commands::pause,
            commands::resume,
            commands::stop,
            commands::seek,
            commands::set_speed,
            commands::update_metadata,
            commands::sync_state,
        ])
        .setup(|app, api| {
            #[cfg(mobile)]
            let media_player = mobile::init(app, api)?;
            #[cfg(desktop)]
            let media_player = desktop::init(app, api)?;
            app.manage(media_player);
            Ok(())
        })
        .build()
}

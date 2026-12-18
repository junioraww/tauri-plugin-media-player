const COMMANDS: &[&str] = &[
    "load_and_play",
    "pause",
    "resume",
    "stop",
    "seek",
    "set_speed",
    "update_metadata",
    "sync_state",
];

fn main() {
    let result = tauri_plugin::Builder::new(COMMANDS)
        .android_path("android")
        .ios_path("ios")
        .try_build();

    let target = std::env::var("TARGET").expect("TARGET env var must be set by Cargo");
    if !(cfg!(docsrs) && target.contains("android")) {
        result.expect("tauri_plugin build failed");
    }
}

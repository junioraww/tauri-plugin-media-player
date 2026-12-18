// swift-tools-version:5.3

import PackageDescription

let package = Package(
  name: "tauri-plugin-media-player",
  platforms: [
    .iOS(.v14),
  ],
  products: [
    .library(
      name: "tauri-plugin-media-player",
      type: .static,
      targets: ["tauri-plugin-media-player"])
  ],
  dependencies: [
    .package(name: "Tauri", path: "../.tauri/tauri-api")
  ],
  targets: [
    .target(
      name: "tauri-plugin-media-player",
      dependencies: [
        .byName(name: "Tauri")
      ],
      path: "Sources")
  ]
)

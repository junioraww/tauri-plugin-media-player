import AVFoundation
import Foundation
import MediaPlayer
import Tauri
import UIKit
import WebKit

private struct LoadAndPlayArgs: Decodable {
  let id: String
  let url: String?
  let title: String
  let subtitle: String?
  let artworkUrl: String?
  let durationSec: Double?
  let speed: Double?
  let hasPrev: Bool?
  let hasNext: Bool?
  let mode: String?
}

private struct SeekArgs: Decodable {
  let positionSec: Double
}

private struct SetSpeedArgs: Decodable {
  let speed: Double
}

private struct UpdateMetadataArgs: Decodable {
  let id: String?
  let title: String?
  let subtitle: String?
  let artworkUrl: String?
  let durationSec: Double?
  let hasPrev: Bool?
  let hasNext: Bool?
}

private struct SyncStateArgs: Decodable {
  let id: String?
  let isPlaying: Bool
  let positionSec: Double
  let durationSec: Double?
  let speed: Double?
}

class MediaPlayerPlugin: Plugin {
  private var player: AVPlayer?
  private var timeObserver: Any?
  private var endObserver: NSObjectProtocol?
  private var currentId: String = ""
  private var currentSpeed: Float = 1.0
  private var metadataOnly: Bool = false
  private var nowPlayingInfo: [String: Any] = [:]
  private var commandsRegistered = false

  override func load(webview: WKWebView) {
    super.load(webview: webview)
    registerRemoteCommands()
  }

  private func activateAudioSession() {
    let session = AVAudioSession.sharedInstance()
    try? session.setCategory(.playback, mode: .default)
    try? session.setActive(true)
  }

  private func registerRemoteCommands() {
    guard !commandsRegistered else { return }
    commandsRegistered = true
    let center = MPRemoteCommandCenter.shared()

    center.playCommand.addTarget { [weak self] _ in
      guard let self = self else { return .commandFailed }
      if self.metadataOnly {
        self.trigger("action", data: ["action": "play"])
      } else {
        self.player?.play()
        self.player?.rate = self.currentSpeed
        self.updateNowPlayingPlayback(isPlaying: true)
      }
      return .success
    }

    center.pauseCommand.addTarget { [weak self] _ in
      guard let self = self else { return .commandFailed }
      if self.metadataOnly {
        self.trigger("action", data: ["action": "pause"])
      } else {
        self.player?.pause()
        self.updateNowPlayingPlayback(isPlaying: false)
      }
      return .success
    }

    center.nextTrackCommand.addTarget { [weak self] _ in
      self?.trigger("action", data: ["action": "next"])
      return .success
    }

    center.previousTrackCommand.addTarget { [weak self] _ in
      self?.trigger("action", data: ["action": "prev"])
      return .success
    }

    center.changePlaybackPositionCommand.addTarget { [weak self] event in
      guard let self = self, let posEvent = event as? MPChangePlaybackPositionCommandEvent else {
        return .commandFailed
      }
      if self.metadataOnly {
        self.trigger("action", data: ["action": "seek", "positionSec": posEvent.positionTime])
      } else {
        let cm = CMTime(seconds: posEvent.positionTime, preferredTimescale: 600)
        self.player?.seek(to: cm)
      }
      return .success
    }
  }

  private func updatePrevNextAvailability(hasPrev: Bool, hasNext: Bool) {
    let center = MPRemoteCommandCenter.shared()
    center.previousTrackCommand.isEnabled = hasPrev
    center.nextTrackCommand.isEnabled = hasNext
  }

  private func updateNowPlayingPlayback(isPlaying: Bool, positionSec: Double? = nil) {
    if let pos = positionSec {
      nowPlayingInfo[MPNowPlayingInfoPropertyElapsedPlaybackTime] = pos
    } else if !metadataOnly, let p = player {
      nowPlayingInfo[MPNowPlayingInfoPropertyElapsedPlaybackTime] = CMTimeGetSeconds(p.currentTime())
    }
    nowPlayingInfo[MPNowPlayingInfoPropertyPlaybackRate] = isPlaying ? Double(currentSpeed) : 0.0
    MPNowPlayingInfoCenter.default().nowPlayingInfo = nowPlayingInfo
  }

  private func cleanupPlayer() {
    if let obs = timeObserver, let p = player {
      p.removeTimeObserver(obs)
      timeObserver = nil
    }
    if let endObs = endObserver {
      NotificationCenter.default.removeObserver(endObs)
      endObserver = nil
    }
    player?.pause()
    player = nil
  }

  @objc func loadAndPlay(_ invoke: Invoke) throws {
    let args = try invoke.parseArgs(LoadAndPlayArgs.self)
    cleanupPlayer()

    currentId = args.id
    currentSpeed = Float(args.speed ?? 1.0)
    metadataOnly = (args.mode == "metadataOnly")
    updatePrevNextAvailability(hasPrev: args.hasPrev ?? false, hasNext: args.hasNext ?? false)
    activateAudioSession()

    nowPlayingInfo = [
      MPMediaItemPropertyTitle: args.title,
      MPMediaItemPropertyArtist: args.subtitle ?? "",
      MPMediaItemPropertyPlaybackDuration: args.durationSec ?? 0.0,
      MPNowPlayingInfoPropertyElapsedPlaybackTime: 0.0,
      MPNowPlayingInfoPropertyPlaybackRate: Double(currentSpeed),
    ]
    MPNowPlayingInfoCenter.default().nowPlayingInfo = nowPlayingInfo

    if !metadataOnly, let urlStr = args.url, let url = URL(string: urlStr) {
      let item = AVPlayerItem(url: url)
      let avPlayer = AVPlayer(playerItem: item)
      self.player = avPlayer

      let interval = CMTime(seconds: 0.3, preferredTimescale: 600)
      timeObserver = avPlayer.addPeriodicTimeObserver(forInterval: interval, queue: .main) { [weak self] time in
        guard let self = self, !self.currentId.isEmpty else { return }
        let pos = CMTimeGetSeconds(time)
        let dur = CMTimeGetSeconds(avPlayer.currentItem?.duration ?? .zero)
        let validDur = dur.isFinite && dur > 0 ? dur : (args.durationSec ?? 0.0)
        let playing = avPlayer.rate > 0
        self.trigger("progress", data: [
          "id": self.currentId,
          "positionSec": pos.isFinite ? pos : 0.0,
          "durationSec": validDur,
          "isPlaying": playing,
        ])
      }

      endObserver = NotificationCenter.default.addObserver(
        forName: .AVPlayerItemDidPlayToEndTime,
        object: item,
        queue: .main
      ) { [weak self] _ in
        guard let self = self, !self.currentId.isEmpty else { return }
        self.trigger("ended", data: ["id": self.currentId])
      }

      avPlayer.play()
      avPlayer.rate = currentSpeed
    }

    if let artStr = args.artworkUrl, !artStr.isEmpty {
      loadArtwork(from: artStr, trackId: args.id)
    }

    invoke.resolve(["ok": true])
  }

  private func loadArtwork(from urlStr: String, trackId: String) {
    DispatchQueue.global(qos: .userInitiated).async { [weak self] in
      var image: UIImage?
      if urlStr.hasPrefix("file://"), let u = URL(string: urlStr) {
        image = UIImage(contentsOfFile: u.path)
      } else if urlStr.hasPrefix("/") {
        image = UIImage(contentsOfFile: urlStr)
      } else if let u = URL(string: urlStr), let data = try? Data(contentsOf: u) {
        image = UIImage(data: data)
      }
      guard let img = image else { return }
      let artwork = MPMediaItemArtwork(boundsSize: img.size) { _ in img }
      DispatchQueue.main.async {
        guard let self = self, self.currentId == trackId else { return }
        self.nowPlayingInfo[MPMediaItemPropertyArtwork] = artwork
        MPNowPlayingInfoCenter.default().nowPlayingInfo = self.nowPlayingInfo
      }
    }
  }

  @objc func pause(_ invoke: Invoke) throws {
    if !metadataOnly { player?.pause() }
    updateNowPlayingPlayback(isPlaying: false)
    invoke.resolve(["ok": true])
  }

  @objc func resume(_ invoke: Invoke) throws {
    if !metadataOnly {
      player?.play()
      player?.rate = currentSpeed
    }
    updateNowPlayingPlayback(isPlaying: true)
    invoke.resolve(["ok": true])
  }

  @objc func stop(_ invoke: Invoke) throws {
    cleanupPlayer()
    currentId = ""
    nowPlayingInfo = [:]
    MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
    invoke.resolve(["ok": true])
  }

  @objc func seek(_ invoke: Invoke) throws {
    let args = try invoke.parseArgs(SeekArgs.self)
    if !metadataOnly {
      let cm = CMTime(seconds: args.positionSec, preferredTimescale: 600)
      player?.seek(to: cm)
    }
    updateNowPlayingPlayback(isPlaying: (player?.rate ?? 0) > 0, positionSec: args.positionSec)
    invoke.resolve(["ok": true])
  }

  @objc func setSpeed(_ invoke: Invoke) throws {
    let args = try invoke.parseArgs(SetSpeedArgs.self)
    currentSpeed = Float(args.speed)
    if !metadataOnly, let p = player, p.rate > 0 {
      p.rate = currentSpeed
    }
    updateNowPlayingPlayback(isPlaying: (player?.rate ?? 0) > 0)
    invoke.resolve(["ok": true])
  }

  @objc func updateMetadata(_ invoke: Invoke) throws {
    let args = try invoke.parseArgs(UpdateMetadataArgs.self)
    if let reqId = args.id, !currentId.isEmpty, reqId != currentId {
      invoke.resolve(["ok": false])
      return
    }
    if let t = args.title { nowPlayingInfo[MPMediaItemPropertyTitle] = t }
    if let s = args.subtitle { nowPlayingInfo[MPMediaItemPropertyArtist] = s }
    if let d = args.durationSec { nowPlayingInfo[MPMediaItemPropertyPlaybackDuration] = d }
    if args.hasPrev != nil || args.hasNext != nil {
      let center = MPRemoteCommandCenter.shared()
      if let p = args.hasPrev { center.previousTrackCommand.isEnabled = p }
      if let n = args.hasNext { center.nextTrackCommand.isEnabled = n }
    }
    MPNowPlayingInfoCenter.default().nowPlayingInfo = nowPlayingInfo
    if let artStr = args.artworkUrl, !artStr.isEmpty {
      loadArtwork(from: artStr, trackId: currentId)
    }
    invoke.resolve(["ok": true])
  }

  @objc func syncState(_ invoke: Invoke) throws {
    let args = try invoke.parseArgs(SyncStateArgs.self)
    if let d = args.durationSec, d > 0 {
      nowPlayingInfo[MPMediaItemPropertyPlaybackDuration] = d
    }
    if let s = args.speed {
      currentSpeed = Float(s)
    }
    updateNowPlayingPlayback(isPlaying: args.isPlaying, positionSec: args.positionSec)
    invoke.resolve(["ok": true])
  }
}

@_cdecl("init_plugin_media_player")
func initPlugin() -> Plugin {
  return MediaPlayerPlugin()
}

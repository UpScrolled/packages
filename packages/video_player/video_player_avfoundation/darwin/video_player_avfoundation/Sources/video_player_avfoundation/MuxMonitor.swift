// Mux Data integration for the AVFoundation video_player plugin (vendored fork).
//
// Attaches Mux's AVPlayer Data SDK (MUXSDKStats, from mux-stats-sdk-avplayer /
// the Mux-Stats-AVPlayer pod) to the AVPlayer that the plugin creates so that
// QoE metrics are reported to Mux. This file is the only place Mux is
// referenced; all Mux calls are guarded for iOS, so macOS (where the Mux SDK is
// not linked) builds them as no-ops.

import AVFoundation

#if os(iOS)
  import Flutter
  import MUXSDKStats
  import UIKit
#elseif os(macOS)
  import FlutterMacOS
#else
  #error("Unsupported platform.")
#endif

/// Bridges the `upscrolled/mux_data` method channel and the Mux Data SDK.
enum MuxMonitor {
  private static let channelName = "upscrolled/mux_data"
  private static let muxPlayerName = "upscrolled_flutter"
  private static let maxMetadataEntries = 512

  private static var channel: FlutterMethodChannel?
  private static var envKey = ""
  private static var viewerId = ""
  private static var metadataByUri: [String: [String: Any]] = [:]

  /// Registers the `upscrolled/mux_data` method channel used by the Dart side to
  /// push the environment key, the viewer id and per-video metadata. Call once
  /// during plugin registration.
  static func register(with messenger: FlutterBinaryMessenger) {
    metadataByUri = [:]
    let channel = FlutterMethodChannel(name: channelName, binaryMessenger: messenger)
    channel.setMethodCallHandler { call, result in
      switch call.method {
      case "configure":
        let args = call.arguments as? [String: Any] ?? [:]
        envKey = args["envKey"] as? String ?? ""
        viewerId = args["viewerId"] as? String ?? ""
        result(nil)
      case "registerVideoMetadata":
        let args = call.arguments as? [String: Any] ?? [:]
        if let uri = args["uri"] as? String, !uri.isEmpty {
          storeMetadata(args, forUri: uri)
        }
        result(nil)
      default:
        result(FlutterMethodNotImplemented)
      }
    }
    self.channel = channel
  }

  /// Attaches a Mux monitor to the given AVPlayer, deriving the Mux `video_id`
  /// from the playback URI when it is a Mux HLS URL. Returns a unique player name
  /// (to be passed back to `detach(playerName:)` on dispose), or nil when
  /// monitoring is not active (e.g. empty environment key, or non-iOS).
  @MainActor
  static func attach(to player: AVPlayer, uri: String?) -> String? {
    #if os(iOS)
      if envKey.isEmpty {
        return nil
      }

      let playerName = UUID().uuidString

      guard let playerData = MUXSDKCustomerPlayerData(environmentKey: envKey) else {
        return nil
      }
      playerData.playerName = muxPlayerName
      if !viewerId.isEmpty {
        playerData.viewerUserId = viewerId
      }

      let videoData = MUXSDKCustomerVideoData()
      if let playbackId = playbackId(fromUri: uri), !playbackId.isEmpty {
        videoData.videoId = playbackId
      }

      let metadata = consumeMetadata(forUri: uri)
      if let metadata, let videoTitle = string(forKey: "videoTitle", in: metadata),
        !videoTitle.isEmpty
      {
        videoData.videoTitle = videoTitle
      }

      var customData: MUXSDKCustomData?
      if let metadata {
        let data = MUXSDKCustomData()
        if let postId = string(forKey: "postId", in: metadata), !postId.isEmpty {
          data.customData1 = postId
        }
        if let creatorId = string(forKey: "creatorId", in: metadata), !creatorId.isEmpty {
          data.customData2 = creatorId
        }
        if let contentId = string(forKey: "contentId", in: metadata), !contentId.isEmpty {
          data.customData3 = contentId
        }
        customData = data
      }

      guard
        let customerData = MUXSDKCustomerData(
          customerPlayerData: playerData,
          videoData: videoData,
          viewData: nil,
          customData: customData,
          viewerData: nil)
      else {
        return nil
      }

      // The plugin renders into a Flutter texture (no AVPlayerLayer), so report a
      // fixed size approximating the rendered area for view-size-dependent metrics.
      let fixedSize = UIScreen.main.bounds.size

      MUXSDKStats.monitorAVPlayer(
        player,
        withPlayerName: playerName,
        fixedPlayerSize: fixedSize,
        customerData: customerData)
      return playerName
    #else
      return nil
    #endif
  }

  /// Destroys the Mux monitor previously created via `attach(to:uri:)`.
  @MainActor
  static func detach(playerName: String?) {
    #if os(iOS)
      guard let playerName, !playerName.isEmpty else {
        return
      }
      MUXSDKStats.destroyPlayer(playerName)
    #endif
  }

  // MARK: - Private

  private static func storeMetadata(_ metadata: [String: Any], forUri uri: String) {
    if uri.isEmpty {
      return
    }
    // Keep only a bounded number of pending entries to avoid unbounded growth if
    // many preloads occur before playback.
    if metadataByUri.count >= maxMetadataEntries, let oldestKey = metadataByUri.keys.first {
      metadataByUri.removeValue(forKey: oldestKey)
    }
    metadataByUri[uri] = metadata
  }

  private static func consumeMetadata(forUri uri: String?) -> [String: Any]? {
    guard let uri, !uri.isEmpty else {
      return nil
    }
    return metadataByUri.removeValue(forKey: uri)
  }

  private static func string(forKey key: String, in dict: [String: Any]) -> String? {
    return dict[key] as? String
  }

  /// Extracts the Mux playback id from a `https://stream.mux.com/<id>.m3u8` URL.
  static func playbackId(fromUri uri: String?) -> String? {
    guard let uri, !uri.isEmpty else {
      return nil
    }
    let path = URLComponents(string: uri)?.path ?? ""
    if uri.contains("stream.mux.com") && path.hasSuffix(".m3u8") {
      let last = (path as NSString).lastPathComponent
      if let range = last.range(of: ".m3u8") {
        return String(last[..<range.lowerBound])
      }
    }
    return nil
  }
}

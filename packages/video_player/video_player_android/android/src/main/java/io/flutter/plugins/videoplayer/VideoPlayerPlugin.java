// Copyright 2013 The Flutter Authors
// Use of this source code is governed by a BSD-style license that can be
// found in the LICENSE file.

package io.flutter.plugins.videoplayer;

import android.content.Context;
import android.util.LongSparseArray;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import io.flutter.FlutterInjector;
import io.flutter.Log;
import io.flutter.embedding.engine.plugins.FlutterPlugin;
import io.flutter.plugin.common.BinaryMessenger;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;
import io.flutter.plugins.videoplayer.platformview.PlatformVideoViewFactory;
import io.flutter.plugins.videoplayer.platformview.PlatformViewVideoPlayer;
import io.flutter.plugins.videoplayer.texture.TextureVideoPlayer;
import io.flutter.view.TextureRegistry;

/** Android platform implementation of the VideoPlayerPlugin. */
@OptIn(markerClass = UnstableApi.class)
public class VideoPlayerPlugin implements FlutterPlugin, AndroidVideoPlayerApi {
  private static final String TAG = "VideoPlayerPlugin";
  private final LongSparseArray<VideoPlayer> videoPlayers = new LongSparseArray<>();
  private FlutterState flutterState;
  private final VideoPlayerOptions sharedOptions = new VideoPlayerOptions();
  private long nextPlayerIdentifier = 1;
  private final MuxMonitor muxMonitor = new MuxMonitor();
  private MethodChannel muxChannel;
  private MethodChannel firstFrameChannel;
  private MethodChannel preloadChannel;
  private FeedPreloadCoordinator feedPreloader;
  private boolean playerApiInitialized;

  /** Register this with the v2 embedding for the plugin to respond to lifecycle callbacks. */
  public VideoPlayerPlugin() {}

  @OptIn(markerClass = UnstableApi.class)
  @Override
  public void onAttachedToEngine(@NonNull FlutterPluginBinding binding) {
    playerApiInitialized = false;
    final FlutterInjector injector = FlutterInjector.instance();
    this.flutterState =
        new FlutterState(
            binding.getApplicationContext(),
            binding.getBinaryMessenger(),
            injector.flutterLoader()::getLookupKeyForAsset,
            injector.flutterLoader()::getLookupKeyForAsset,
            binding.getTextureRegistry());
    flutterState.startListening(this, binding.getBinaryMessenger());

    binding
        .getPlatformViewRegistry()
        .registerViewFactory(
            "plugins.flutter.dev/video_player_android",
            new PlatformVideoViewFactory(videoPlayers::get));
    firstFrameChannel =
        new MethodChannel(binding.getBinaryMessenger(), "upscrolled/video_first_frame");
    firstFrameChannel.setMethodCallHandler(
        (call, result) -> {
          if (!"waitForFirstFrame".equals(call.method)) {
            result.notImplemented();
            return;
          }
          Number id = call.argument("playerId");
          VideoPlayer player = id == null ? null : videoPlayers.get(id.longValue());
          if (player == null) result.error("disposed", "Player is unavailable", null);
          else player.waitForFirstFrame(result);
        });
    preloadChannel = new MethodChannel(binding.getBinaryMessenger(), "upscrolled/video_preload");
    preloadChannel.setMethodCallHandler(
        (call, result) -> {
          if (feedPreloader == null)
            feedPreloader = new FeedPreloadCoordinator(binding.getApplicationContext());
          switch (call.method) {
            case "update":
              java.util.List<String> urls = call.argument("urls");
              feedPreloader.update(
                  urls == null ? java.util.Collections.emptyList() : urls,
                  Boolean.TRUE.equals(call.argument("paused")));
              result.success(feedPreloader.stats());
              break;
            case "claim":
              String url = call.argument("url");
              if (url != null)
                feedPreloader.claim(url, Boolean.TRUE.equals(call.argument("acquire")));
              result.success(null);
              break;
            case "stats":
              result.success(feedPreloader.stats());
              break;
            default:
              result.notImplemented();
          }
        });
    // Channel used by Dart to push the Mux Data env key and viewer id.
    muxChannel = new MethodChannel(binding.getBinaryMessenger(), "upscrolled/mux_data");
    muxChannel.setMethodCallHandler(
        (MethodCall call, MethodChannel.Result result) -> {
          if ("configure".equals(call.method)) {
            muxMonitor.configure(call.argument("envKey"), call.argument("viewerId"));
            result.success(null);
          } else if ("registerVideoMetadata".equals(call.method)) {
            muxMonitor.registerVideoMetadata(
                call.argument("uri"),
                call.argument("postId"),
                call.argument("creatorId"),
                call.argument("contentId"),
                call.argument("videoTitle"),
                call.argument("sourceUri"));
            result.success(null);
          } else {
            result.notImplemented();
          }
        });
  }

  @OptIn(markerClass = UnstableApi.class)
  @Override
  public void onDetachedFromEngine(@NonNull FlutterPluginBinding binding) {
    if (flutterState == null) {
      Log.wtf(TAG, "Detached from the engine before registering to it.");
    }
    flutterState.stopListening(binding.getBinaryMessenger());
    flutterState = null;
    if (muxChannel != null) {
      muxChannel.setMethodCallHandler(null);
      muxChannel = null;
    }
    if (firstFrameChannel != null) {
      firstFrameChannel.setMethodCallHandler(null);
      firstFrameChannel = null;
    }
    onDestroy();
    if (preloadChannel != null) preloadChannel.setMethodCallHandler(null);
    preloadChannel = null;
    if (feedPreloader != null) feedPreloader.release();
    feedPreloader = null;
    muxMonitor.configure(null, null);
  }

  private void disposeAllPlayers() {
    for (int i = 0; i < videoPlayers.size(); i++) {
      videoPlayers.valueAt(i).dispose();
    }
    videoPlayers.clear();
  }

  public void onDestroy() {
    // The whole FlutterView is being destroyed. Here we release resources acquired for all
    // instances
    // of VideoPlayer. Once https://github.com/flutter/flutter/issues/19358 is resolved this may
    // be replaced with just asserting that videoPlayers.isEmpty().
    // https://github.com/flutter/flutter/issues/20989 tracks this.
    disposeAllPlayers();
  }

  @OptIn(markerClass = UnstableApi.class)
  @Override
  public void initialize() {
    disposeAllPlayers();
    // Feed preparation can precede the first video_player initialization.
    // Only a subsequent initialization (hot restart) discards the old window.
    if (playerApiInitialized && feedPreloader != null) feedPreloader.reset();
    playerApiInitialized = true;
  }

  @OptIn(markerClass = UnstableApi.class)
  @Override
  public long createForPlatformView(@NonNull CreationOptions options) {
    final VideoAsset videoAsset = videoAssetWithOptions(options);

    long id = nextPlayerIdentifier++;
    final String streamInstance = Long.toString(id);
    VideoPlayerOptions playerOptions = new VideoPlayerOptions(sharedOptions);
    playerOptions.backBufferDurationMs = options.getBackBufferDurationMs();
    if (feedPreloader != null
        && feedPreloader.manages(options.getUri())
        && FeedPreloadCoordinator.compatible(options)) {
      playerOptions.feedPreloader = feedPreloader;
    }

    VideoPlayer videoPlayer =
        PlatformViewVideoPlayer.create(
            flutterState.applicationContext,
            VideoPlayerEventCallbacks.bindTo(flutterState.binaryMessenger, streamInstance),
            videoAsset,
            playerOptions);

    if (muxMonitor.isEnabled()) {
      Object monitor =
          muxMonitor.monitor(
              flutterState.applicationContext, videoPlayer.getExoPlayer(), options.getUri());
      videoPlayer.setMuxDisposeHandler(() -> muxMonitor.release(monitor));
    }
    registerPlayerInstance(videoPlayer, id);
    return id;
  }

  @OptIn(markerClass = UnstableApi.class)
  @Override
  public @NonNull TexturePlayerIds createForTextureView(@NonNull CreationOptions options) {
    final VideoAsset videoAsset = videoAssetWithOptions(options);

    long id = nextPlayerIdentifier++;
    final String streamInstance = Long.toString(id);
    TextureRegistry.SurfaceProducer handle = flutterState.textureRegistry.createSurfaceProducer();
    VideoPlayerOptions playerOptions = new VideoPlayerOptions(sharedOptions);
    playerOptions.backBufferDurationMs = options.getBackBufferDurationMs();
    if (feedPreloader != null
        && feedPreloader.manages(options.getUri())
        && FeedPreloadCoordinator.compatible(options)) {
      playerOptions.feedPreloader = feedPreloader;
    }

    VideoPlayer videoPlayer;
    try {
      videoPlayer =
          TextureVideoPlayer.create(
              flutterState.applicationContext,
              VideoPlayerEventCallbacks.bindTo(flutterState.binaryMessenger, streamInstance),
              handle,
              videoAsset,
              playerOptions);
    } catch (RuntimeException exception) {
      // Creation can fail before the player is registered for normal disposal.
      handle.release();
      throw exception;
    }

    if (muxMonitor.isEnabled()) {
      Object monitor =
          muxMonitor.monitor(
              flutterState.applicationContext, videoPlayer.getExoPlayer(), options.getUri());
      videoPlayer.setMuxDisposeHandler(() -> muxMonitor.release(monitor));
    }
    registerPlayerInstance(videoPlayer, id);
    return new TexturePlayerIds(id, handle.id());
  }

  private @NonNull VideoAsset videoAssetWithOptions(@NonNull CreationOptions options) {
    final @NonNull String uri = options.getUri();
    if (uri.startsWith("asset:")) {
      return VideoAsset.fromAssetUrl(uri);
    } else if (uri.startsWith("rtsp:")) {
      return VideoAsset.fromRtspUrl(uri);
    } else {
      VideoAsset.StreamingFormat streamingFormat = VideoAsset.StreamingFormat.UNKNOWN;
      PlatformVideoFormat formatHint = options.getFormatHint();
      if (formatHint != null) {
        switch (formatHint) {
          case SS:
            streamingFormat = VideoAsset.StreamingFormat.SMOOTH;
            break;
          case DASH:
            streamingFormat = VideoAsset.StreamingFormat.DYNAMIC_ADAPTIVE;
            break;
          case HLS:
            streamingFormat = VideoAsset.StreamingFormat.HTTP_LIVE;
            break;
        }
      }
      return VideoAsset.fromRemoteUrl(
          uri, streamingFormat, options.getHttpHeaders(), options.getUserAgent());
    }
  }

  private void registerPlayerInstance(VideoPlayer player, long id) {
    // Set up the instance-specific API handler, and make sure it is removed when the player is
    // disposed.
    BinaryMessenger messenger = flutterState.binaryMessenger;
    final String channelSuffix = Long.toString(id);
    VideoPlayerInstanceApi.Companion.setUp(messenger, player, channelSuffix);
    player.setDisposeHandler(
        () -> VideoPlayerInstanceApi.Companion.setUp(messenger, null, channelSuffix));

    videoPlayers.put(id, player);
  }

  @NonNull
  private VideoPlayer getPlayer(long playerId) {
    VideoPlayer player = videoPlayers.get(playerId);

    // Avoid a very ugly un-debuggable NPE that results in returning a null player.
    if (player == null) {
      String message = "No player found with playerId <" + playerId + ">";
      if (videoPlayers.size() == 0) {
        message += " and no active players created by the plugin.";
      }
      throw new IllegalStateException(message);
    }

    return player;
  }

  @Override
  public void dispose(long playerId) {
    VideoPlayer player = getPlayer(playerId);
    player.dispose();
    videoPlayers.remove(playerId);
  }

  @Override
  public void setMixWithOthers(boolean mixWithOthers) {
    sharedOptions.mixWithOthers = mixWithOthers;
  }

  @Override
  public @NonNull String getLookupKeyForAsset(@NonNull String asset, @Nullable String packageName) {
    return packageName == null
        ? flutterState.keyForAsset.get(asset)
        : flutterState.keyForAssetAndPackageName.get(asset, packageName);
  }

  private interface KeyForAssetFn {
    String get(String asset);
  }

  private interface KeyForAssetAndPackageName {
    String get(String asset, String packageName);
  }

  private static final class FlutterState {
    final Context applicationContext;
    final BinaryMessenger binaryMessenger;
    final KeyForAssetFn keyForAsset;
    final KeyForAssetAndPackageName keyForAssetAndPackageName;
    final TextureRegistry textureRegistry;

    FlutterState(
        Context applicationContext,
        BinaryMessenger messenger,
        KeyForAssetFn keyForAsset,
        KeyForAssetAndPackageName keyForAssetAndPackageName,
        TextureRegistry textureRegistry) {
      this.applicationContext = applicationContext;
      this.binaryMessenger = messenger;
      this.keyForAsset = keyForAsset;
      this.keyForAssetAndPackageName = keyForAssetAndPackageName;
      this.textureRegistry = textureRegistry;
    }

    void startListening(VideoPlayerPlugin methodCallHandler, BinaryMessenger messenger) {
      AndroidVideoPlayerApi.Companion.setUp(messenger, methodCallHandler);
    }

    void stopListening(BinaryMessenger messenger) {
      AndroidVideoPlayerApi.Companion.setUp(messenger, null);
    }
  }
}

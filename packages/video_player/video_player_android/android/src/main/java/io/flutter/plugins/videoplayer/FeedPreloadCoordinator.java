// Copyright 2013 The Flutter Authors
// Use of this source code is governed by a BSD-style license that can be
// found in the LICENSE file.

package io.flutter.plugins.videoplayer;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager;
import androidx.media3.exoplayer.source.preload.PreloadManagerListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shares source preparation and buffering with the players that consume it. */
@UnstableApi
public final class FeedPreloadCoordinator implements PreloadManagerListener {
  private final DefaultPreloadManager.Builder builder;
  private final DefaultPreloadManager manager;
  private final Map<String, MediaItem> items = new LinkedHashMap<>();
  private final Map<String, Integer> sourceIndices = new HashMap<>();
  private final Map<Integer, Long> targetDurations = new java.util.concurrent.ConcurrentHashMap<>();
  private int nextSourceIndex;
  private final Set<String> inUse = new HashSet<>();
  private final Set<String> ready = new HashSet<>();
  private final Map<String, Integer> claims = new HashMap<>();
  private List<String> window = Collections.emptyList();
  private final FeedPreloadLoadControl loadControl = new FeedPreloadLoadControl();
  private boolean paused;
  private int handoffs;
  private int readyHandoffs;

  public FeedPreloadCoordinator(@NonNull Context context) {
    builder =
        new DefaultPreloadManager.Builder(
            context,
            rank ->
                DefaultPreloadManager.PreloadStatus.specifiedRangeLoaded(
                    targetDurations.getOrDefault(rank, 750L)));
    // Use the same network configuration as ordinary header-free feed playback.
    builder.setMediaSourceFactory(
        VideoAsset.fromRemoteUrl(
                "https://localhost/",
                VideoAsset.StreamingFormat.UNKNOWN,
                Collections.emptyMap(),
                "ExoPlayer")
            .getMediaSourceFactory(context));
    builder.setLoadControl(loadControl);
    manager = builder.build();
    manager.addListener(this);
  }

  @Override
  public void onCompleted(@NonNull MediaItem item) {
    if (item.localConfiguration != null
        && items.containsValue(item)
        && !inUse.contains(item.localConfiguration.uri.toString())) {
      ready.add(item.localConfiguration.uri.toString());
    }
  }

  static boolean compatible(@NonNull CreationOptions options) {
    return options.getUri().startsWith("https://")
        && options.getHttpHeaders().isEmpty()
        && (options.getUserAgent() == null || "ExoPlayer".equals(options.getUserAgent()))
        && options.getFormatHint() == null
        && (options.getBackBufferDurationMs() == null || options.getBackBufferDurationMs() == 0);
  }

  public boolean manages(@NonNull String url) {
    return items.containsKey(url) || claims.containsKey(url);
  }

  @NonNull
  public ExoPlayer buildPlayer(@NonNull ExoPlayer.Builder playerBuilder) {
    return builder.buildExoPlayer(playerBuilder);
  }

  public void update(@NonNull List<String> urls, boolean pause) {
    paused = pause;
    loadControl.paused = pause;
    loadControl.preloadBytes = Math.min(16, Math.max(1, urls.size()) * 2) * 1024 * 1024;
    window = new ArrayList<>(urls.subList(0, Math.min(urls.size(), 6)));
    prune();
    for (int i = 0; i < window.size(); i++) {
      String url = window.get(i);
      if (inUse.contains(url)) continue;
      MediaItem item = items.get(url);
      if (item == null) {
        item = MediaItem.fromUri(url);
        items.put(url, item);
        int index = nextSourceIndex++;
        sourceIndices.put(url, index);
        targetDurations.put(index, i < 2 ? 2000L : 750L);
        manager.add(item, index);
      } else {
        targetDurations.put(sourceIndices.get(url), i < 2 ? 2000L : 750L);
      }
    }
    if (!paused) {
      if (!window.isEmpty() && sourceIndices.containsKey(window.get(0))) {
        manager.setCurrentPlayingIndex(sourceIndices.get(window.get(0)));
      }
      manager.invalidate();
    }
  }

  public void claim(@NonNull String url, boolean acquire) {
    int count = claims.getOrDefault(url, 0) + (acquire ? 1 : -1);
    if (count <= 0) claims.remove(url);
    else claims.put(url, count);
    if (!acquire) prune();
  }

  @Nullable
  public MediaSource acquire(@NonNull MediaItem requested) {
    if (requested.localConfiguration == null) return null;
    String url = requested.localConfiguration.uri.toString();
    MediaItem item = items.get(url);
    if (item == null || inUse.contains(url)) return null;
    MediaSource source = manager.getMediaSource(item);
    if (source == null) return null;
    inUse.add(url);
    handoffs++;
    if (ready.remove(url)) readyHandoffs++;
    return source;
  }

  public void playerReleased(@NonNull MediaItem item) {
    if (item.localConfiguration == null) return;
    String url = item.localConfiguration.uri.toString();
    if (!inUse.remove(url)) return;
    remove(url);
  }

  private void prune() {
    for (String url : new ArrayList<>(items.keySet())) {
      if (!window.contains(url) && !inUse.contains(url) && !claims.containsKey(url)) remove(url);
    }
  }

  private void remove(String url) {
    MediaItem item = items.remove(url);
    Integer index = sourceIndices.remove(url);
    if (index != null) targetDurations.remove(index);
    ready.remove(url);
    if (item != null) manager.remove(item);
  }

  @NonNull
  public Map<String, Object> stats() {
    Map<String, Object> result = new HashMap<>();
    result.put("sources", items.size());
    result.put("ready", ready.size());
    result.put("inUse", inUse.size());
    result.put("handoffs", handoffs);
    result.put("readyHandoffs", readyHandoffs);
    result.put("paused", paused);
    result.put("bufferTargetBytes", loadControl.preloadBytes);
    return result;
  }

  public void reset() {
    manager.reset();
    items.clear();
    sourceIndices.clear();
    targetDurations.clear();
    nextSourceIndex = 0;
    ready.clear();
    claims.clear();
    inUse.clear();
    window = Collections.emptyList();
  }

  public void release() {
    manager.release();
    items.clear();
    sourceIndices.clear();
    targetDurations.clear();
    nextSourceIndex = 0;
    ready.clear();
    claims.clear();
    inUse.clear();
  }
}

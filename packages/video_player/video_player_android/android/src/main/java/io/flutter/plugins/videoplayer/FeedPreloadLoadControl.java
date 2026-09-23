// Copyright 2013 The Flutter Authors
// Use of this source code is governed by a BSD-style license that can be
// found in the LICENSE file.

package io.flutter.plugins.videoplayer;

import androidx.annotation.NonNull;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.LoadControl;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId;
import androidx.media3.exoplayer.source.TrackGroupArray;
import androidx.media3.exoplayer.trackselection.ExoTrackSelection;
import androidx.media3.exoplayer.upstream.Allocator;

/** Pauses speculative I/O without dropping prepared samples or starving playback. */
@UnstableApi
final class FeedPreloadLoadControl implements LoadControl {
  private final DefaultLoadControl delegate =
      new DefaultLoadControl.Builder()
          .setBufferDurationsMsForStreaming(5000, 10000, 500, 1500)
          .setTargetBufferBytes(24 * 1024 * 1024)
          .setPlayerTargetBufferBytes("preload", 16 * 1024 * 1024)
          .build();
  volatile boolean paused;
  volatile int preloadBytes = 2 * 1024 * 1024;

  @Override
  public void onPrepared(@NonNull PlayerId id) {
    delegate.onPrepared(id);
  }

  @Override
  public void onTracksSelected(
      @NonNull Parameters p,
      @NonNull TrackGroupArray groups,
      @NonNull ExoTrackSelection[] selections) {
    delegate.onTracksSelected(p, groups, selections);
  }

  @Override
  public void onStopped(@NonNull PlayerId id) {
    delegate.onStopped(id);
  }

  @Override
  public void onReleased(@NonNull PlayerId id) {
    delegate.onReleased(id);
  }

  @Override
  @NonNull
  public Allocator getAllocator(@NonNull PlayerId id) {
    return delegate.getAllocator(id);
  }

  @Override
  public long getBackBufferDurationUs(@NonNull PlayerId id) {
    return delegate.getBackBufferDurationUs(id);
  }

  @Override
  public boolean retainBackBufferFromKeyframe(@NonNull PlayerId id) {
    return delegate.retainBackBufferFromKeyframe(id);
  }

  @Override
  public boolean shouldStartPlayback(@NonNull Parameters p) {
    return delegate.shouldStartPlayback(p);
  }

  @Override
  public boolean shouldContinueLoading(@NonNull Parameters p) {
    if (p.playerId.equals(PlayerId.PRELOAD)
        && (paused || getAllocator(PlayerId.PRELOAD).getTotalBytesAllocated() >= preloadBytes))
      return false;
    return delegate.shouldContinueLoading(p);
  }

  @Override
  public boolean shouldContinuePreloading(
      @NonNull PlayerId id,
      @NonNull Timeline timeline,
      @NonNull MediaPeriodId period,
      long bufferedUs) {
    return !paused && delegate.shouldContinuePreloading(id, timeline, period, bufferedUs);
  }
}

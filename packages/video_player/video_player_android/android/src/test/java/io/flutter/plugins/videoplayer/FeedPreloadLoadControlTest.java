// Copyright 2013 The Flutter Authors
// Use of this source code is governed by a BSD-style license that can be
// found in the LICENSE file.
package io.flutter.plugins.videoplayer;

import static org.junit.Assert.*;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Timeline;
import androidx.media3.exoplayer.LoadControl;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId;
import androidx.media3.exoplayer.source.SinglePeriodTimeline;
import androidx.media3.exoplayer.upstream.Allocation;
import androidx.media3.exoplayer.upstream.Allocator;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class FeedPreloadLoadControlTest {
  private LoadControl.Parameters parameters(PlayerId id) {
    Timeline timeline =
        new SinglePeriodTimeline(
            10000000L, true, false, false, null, MediaItem.fromUri("https://example.test/a.mp4"));
    return new LoadControl.Parameters(
        id,
        timeline,
        new MediaPeriodId(timeline.getUidOfPeriod(0)),
        0,
        0,
        1f,
        false,
        false,
        C.TIME_UNSET,
        C.TIME_UNSET);
  }

  @Test
  public void pressurePausesSpeculationButPlaybackCanStillLoad() {
    FeedPreloadLoadControl control = new FeedPreloadLoadControl();
    control.onPrepared(PlayerId.PRELOAD);
    control.onPrepared(PlayerId.UNSET);
    control.paused = true;
    assertFalse(control.shouldContinueLoading(parameters(PlayerId.PRELOAD)));
    assertTrue(control.shouldContinueLoading(parameters(PlayerId.UNSET)));
    control.paused = false;
    assertTrue(control.shouldContinueLoading(parameters(PlayerId.PRELOAD)));
    control.onReleased(PlayerId.PRELOAD);
    control.onReleased(PlayerId.UNSET);
  }

  @Test
  public void availableMemoryByteBudgetStopsFurtherSampleAllocation() {
    FeedPreloadLoadControl control = new FeedPreloadLoadControl();
    control.onPrepared(PlayerId.PRELOAD);
    Allocator allocator = control.getAllocator(PlayerId.PRELOAD);
    List<Allocation> allocations = new ArrayList<>();
    while (allocator.getTotalBytesAllocated() < control.preloadBytes)
      allocations.add(allocator.allocate());
    assertFalse(control.shouldContinueLoading(parameters(PlayerId.PRELOAD)));
    for (Allocation allocation : allocations) allocator.release(allocation);
    assertTrue(control.shouldContinueLoading(parameters(PlayerId.PRELOAD)));
    control.onReleased(PlayerId.PRELOAD);
  }
}

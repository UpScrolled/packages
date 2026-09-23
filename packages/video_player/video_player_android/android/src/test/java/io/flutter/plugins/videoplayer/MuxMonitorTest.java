// Copyright 2026 The Flutter Authors
// Use of this source code is governed by a BSD-style license that can be
// found in the LICENSE file.
package io.flutter.plugins.videoplayer;

import static org.junit.Assert.*;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class MuxMonitorTest {
  @Test
  public void signedPlaybackUrlRetainsIdentity() {
    assertEquals(
        "playback",
        new MuxMonitor().playbackIdFromUri("https://stream.mux.com/playback.m3u8?token=secret"));
  }

  @Test
  public void unrelatedHostsAndProxyUrlsAreNotPlaybackIds() {
    MuxMonitor monitor = new MuxMonitor();
    assertNull(monitor.playbackIdFromUri("https://stream.mux.com.example.com/fake.m3u8"));
    assertNull(monitor.playbackIdFromUri("http://127.0.0.1/stream.mux.com/fake.m3u8"));
    assertNull(monitor.playbackIdFromUri(null));
  }
}

// Copyright 2013 The Flutter Authors
// Use of this source code is governed by a BSD-style license that can be
// found in the LICENSE file.
package io.flutter.plugins.videoplayer;

import static org.junit.Assert.*;

import androidx.media3.common.MediaItem;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.test.core.app.ApplicationProvider;
import java.util.Arrays;
import java.util.Collections;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class FeedPreloadCoordinatorTest {
  private FeedPreloadCoordinator coordinator;
  private static final String A = "https://example.test/a.m3u8?token=A%2FB";
  private static final String B = "https://example.test/b.m3u8";

  @Before
  public void setUp() {
    coordinator = new FeedPreloadCoordinator(ApplicationProvider.getApplicationContext());
  }

  @After
  public void tearDown() {
    coordinator.release();
  }

  @Test
  public void repeatedWindowReversalNeverWrapsAnAlreadyManagedSource() throws Exception {
    coordinator.update(Arrays.asList(A, B), true);
    java.lang.reflect.Field field = FeedPreloadCoordinator.class.getDeclaredField("manager");
    field.setAccessible(true);
    androidx.media3.exoplayer.source.preload.DefaultPreloadManager manager =
        (androidx.media3.exoplayer.source.preload.DefaultPreloadManager) field.get(coordinator);
    MediaSource original = manager.getMediaSource(MediaItem.fromUri(A));
    for (int i = 0; i < 1000; i++) {
      coordinator.update(i % 2 == 0 ? Arrays.asList(B, A) : Arrays.asList(A, B), true);
    }
    assertSame(original, coordinator.acquire(MediaItem.fromUri(A)));
    assertEquals(2, coordinator.stats().get("sources"));
  }

  @Test
  public void defaultFlutterUserAgentCanConsumeSharedSources() {
    assertTrue(
        FeedPreloadCoordinator.compatible(
            new CreationOptions(A, null, Collections.emptyMap(), "ExoPlayer", null)));
    assertFalse(
        FeedPreloadCoordinator.compatible(
            new CreationOptions(A, null, Collections.emptyMap(), "custom-agent", null)));
    assertFalse(
        FeedPreloadCoordinator.compatible(
            new CreationOptions(
                A, null, Collections.singletonMap("Authorization", "test"), "ExoPlayer", null)));
    assertFalse(
        FeedPreloadCoordinator.compatible(
            new CreationOptions(A, null, Collections.emptyMap(), "ExoPlayer", 3000L)));
  }

  @Test
  public void reversalKeepsExistingSourceAndHandoffIsExclusive() {
    coordinator.update(Arrays.asList(A, B), true);
    coordinator.claim(A, true);
    coordinator.update(Arrays.asList(B, A), true);
    MediaSource source = coordinator.acquire(MediaItem.fromUri(A));
    assertNotNull(source);
    assertEquals(A, source.getMediaItem().localConfiguration.uri.toString());
    assertNull(coordinator.acquire(MediaItem.fromUri(A)));
    coordinator.update(Collections.emptyList(), true);
    assertEquals(1, coordinator.stats().get("sources"));
    coordinator.claim(A, false);
    assertEquals(1, coordinator.stats().get("sources"));
    coordinator.playerReleased(MediaItem.fromUri(A));
    assertEquals(0, coordinator.stats().get("sources"));
  }

  @Test
  public void claimedSourceSurvivesWindowUntilPlayerAcquiresIt() {
    coordinator.update(Arrays.asList(A, B), true);
    coordinator.claim(A, true);
    coordinator.update(Collections.singletonList(B), true);
    assertNotNull(coordinator.acquire(MediaItem.fromUri(A)));
    assertEquals(1, coordinator.stats().get("handoffs"));
    assertEquals(0, coordinator.stats().get("readyHandoffs"));
  }

  @Test
  public void abandonedClaimAndResetReleaseSources() {
    coordinator.update(Collections.singletonList(A), true);
    coordinator.claim(A, true);
    coordinator.update(Collections.emptyList(), true);
    coordinator.claim(A, false);
    assertEquals(0, coordinator.stats().get("sources"));
    coordinator.update(Arrays.asList(A, B), true);
    coordinator.reset();
    assertNull(coordinator.acquire(MediaItem.fromUri(A)));
    assertEquals(0, coordinator.stats().get("sources"));
  }

  @Test
  public void refreshedSignedUrlCannotConsumePreviousAuthorizationSource() {
    String refreshed = A.replace("A%2FB", "C%2FD");
    coordinator.update(Collections.singletonList(A), true);
    assertNull(coordinator.acquire(MediaItem.fromUri(refreshed)));
    coordinator.update(Collections.singletonList(refreshed), true);
    assertNull(coordinator.acquire(MediaItem.fromUri(A)));
    assertEquals(
        refreshed,
        coordinator
            .acquire(MediaItem.fromUri(refreshed))
            .getMediaItem()
            .localConfiguration
            .uri
            .toString());
  }

  @Test
  public void longTraversalBoundsSourcesAndEmptyWindowRestoresOrdinaryPath() {
    for (int i = 0; i < 300; i++) {
      java.util.List<String> urls = new java.util.ArrayList<>();
      for (int j = 0; j < 12; j++) urls.add("https://example.test/" + (i + j) + ".mp4");
      coordinator.update(urls, true);
      assertEquals(6, coordinator.stats().get("sources"));
    }
    coordinator.update(Collections.emptyList(), true);
    assertEquals(0, coordinator.stats().get("sources"));
    assertFalse(coordinator.manages("https://example.test/299.mp4"));
  }
}

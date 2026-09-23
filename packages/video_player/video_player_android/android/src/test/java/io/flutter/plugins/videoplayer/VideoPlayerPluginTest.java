// Copyright 2013 The Flutter Authors
// Use of this source code is governed by a BSD-style license that can be
// found in the LICENSE file.

package io.flutter.plugins.videoplayer;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import android.content.Context;
import android.util.LongSparseArray;
import io.flutter.embedding.engine.plugins.FlutterPlugin;
import io.flutter.plugin.platform.PlatformViewRegistry;
import io.flutter.plugins.videoplayer.platformview.PlatformVideoViewFactory;
import io.flutter.plugins.videoplayer.platformview.PlatformViewVideoPlayer;
import io.flutter.plugins.videoplayer.texture.TextureVideoPlayer;
import io.flutter.view.TextureRegistry;
import java.lang.reflect.Field;
import java.util.HashMap;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class VideoPlayerPluginTest {
  @Mock private TextureRegistry mockTextureRegistry;
  @Mock private TextureRegistry.SurfaceProducer mockSurfaceProducer;
  @Mock private PlatformViewRegistry mockPlatformViewRegistry;
  private VideoPlayerPlugin plugin;
  private FlutterPlugin.FlutterPluginBinding binding;

  @Before
  public void setUp() {
    MockitoAnnotations.openMocks(this);
    when(mockTextureRegistry.createSurfaceProducer()).thenReturn(mockSurfaceProducer);

    binding = mock(FlutterPlugin.FlutterPluginBinding.class);
    when(binding.getApplicationContext()).thenReturn(mock(Context.class));
    when(binding.getTextureRegistry()).thenReturn(mockTextureRegistry);
    when(binding.getBinaryMessenger())
        .thenReturn(mock(io.flutter.plugin.common.BinaryMessenger.class));
    when(binding.getPlatformViewRegistry()).thenReturn(mockPlatformViewRegistry);

    plugin = new VideoPlayerPlugin();
    plugin.onAttachedToEngine(binding);
  }

  @SuppressWarnings("unchecked")
  private LongSparseArray<VideoPlayer> getVideoPlayers() throws Exception {
    final Field field = VideoPlayerPlugin.class.getDeclaredField("videoPlayers");
    field.setAccessible(true);
    return (LongSparseArray<VideoPlayer>) field.get(plugin);
  }

  // This is only a placeholder test and doesn't actually initialize the plugin.
  @Test
  public void initPluginDoesNotThrow() {
    final VideoPlayerPlugin plugin = new VideoPlayerPlugin();
  }

  @Test
  public void firstPlayerInitializationPreservesEarlyPreparationButRestartResetsIt()
      throws Exception {
    FeedPreloadCoordinator coordinator = mock(FeedPreloadCoordinator.class);
    Field field = VideoPlayerPlugin.class.getDeclaredField("feedPreloader");
    field.setAccessible(true);
    field.set(plugin, coordinator);
    plugin.initialize();
    verify(coordinator, never()).reset();
    plugin.initialize();
    verify(coordinator).reset();
  }

  private void setCoordinator(FeedPreloadCoordinator coordinator) throws Exception {
    Field field = VideoPlayerPlugin.class.getDeclaredField("feedPreloader");
    field.setAccessible(true);
    field.set(plugin, coordinator);
  }

  @Test
  public void engineDetachDisposesPlayersBeforeSharedManager() throws Exception {
    FeedPreloadCoordinator coordinator = mock(FeedPreloadCoordinator.class);
    setCoordinator(coordinator);
    VideoPlayer player = mock(VideoPlayer.class);
    getVideoPlayers().put(1, player);
    plugin.onDetachedFromEngine(binding);
    org.mockito.InOrder order = inOrder(player, coordinator);
    order.verify(player).dispose();
    order.verify(coordinator).release();
    assertEquals(0, getVideoPlayers().size());
  }

  @Test
  public void reattachedEnginePreservesItsFirstPreloadWindow() throws Exception {
    plugin.initialize();
    plugin.onDetachedFromEngine(binding);
    plugin.onAttachedToEngine(binding);
    FeedPreloadCoordinator coordinator = mock(FeedPreloadCoordinator.class);
    setCoordinator(coordinator);
    plugin.initialize();
    verify(coordinator, never()).reset();
  }

  @Test
  public void textureCreationFailureReleasesUnregisteredSurface() throws Exception {
    try (MockedStatic<TextureVideoPlayer> factory = mockStatic(TextureVideoPlayer.class)) {
      factory
          .when(() -> TextureVideoPlayer.create(any(), any(), any(), any(), any()))
          .thenThrow(new IllegalStateException("creation failed"));
      assertThrows(
          IllegalStateException.class,
          () ->
              plugin.createForTextureView(
                  new CreationOptions(
                      "https://example.test/a.mp4", null, new HashMap<>(), null, null)));
      verify(mockSurfaceProducer).release();
      assertEquals(0, getVideoPlayers().size());
    }
  }

  @Test
  public void bothViewPathsPreserveIncompatibleOptionsAndUnmanagedPlayback() throws Exception {
    String url = "https://example.test/a.m3u8";
    FeedPreloadCoordinator coordinator = mock(FeedPreloadCoordinator.class);
    when(coordinator.manages(url)).thenReturn(true);
    setCoordinator(coordinator);
    java.util.List<VideoPlayerOptions> textureOptions = new java.util.ArrayList<>();
    java.util.List<VideoPlayerOptions> platformOptions = new java.util.ArrayList<>();
    try (MockedStatic<TextureVideoPlayer> texture = mockStatic(TextureVideoPlayer.class);
        MockedStatic<PlatformViewVideoPlayer> platform =
            mockStatic(PlatformViewVideoPlayer.class)) {
      texture
          .when(() -> TextureVideoPlayer.create(any(), any(), any(), any(), any()))
          .thenAnswer(
              call -> {
                textureOptions.add(call.getArgument(4));
                return mock(TextureVideoPlayer.class);
              });
      platform
          .when(() -> PlatformViewVideoPlayer.create(any(), any(), any(), any()))
          .thenAnswer(
              call -> {
                platformOptions.add(call.getArgument(3));
                return mock(PlatformViewVideoPlayer.class);
              });
      CreationOptions[] cases = {
        new CreationOptions(url, null, new HashMap<>(), "ExoPlayer", null),
        new CreationOptions(
            url,
            null,
            java.util.Collections.singletonMap("Authorization", "private"),
            "ExoPlayer",
            null),
        new CreationOptions(url, null, new HashMap<>(), "custom", null),
        new CreationOptions(url, PlatformVideoFormat.HLS, new HashMap<>(), "ExoPlayer", null),
        new CreationOptions(url, null, new HashMap<>(), "ExoPlayer", 3000L),
        new CreationOptions(
            "https://example.test/unmanaged.mp4", null, new HashMap<>(), "ExoPlayer", null)
      };
      for (CreationOptions options : cases) {
        plugin.createForTextureView(options);
        plugin.createForPlatformView(options);
      }
      assertSame(coordinator, textureOptions.get(0).feedPreloader);
      assertSame(coordinator, platformOptions.get(0).feedPreloader);
      for (int i = 1; i < cases.length; i++) {
        assertNull(textureOptions.get(i).feedPreloader);
        assertNull(platformOptions.get(i).feedPreloader);
        assertEquals(
            cases[i].getBackBufferDurationMs(), textureOptions.get(i).backBufferDurationMs);
        assertEquals(
            cases[i].getBackBufferDurationMs(), platformOptions.get(i).backBufferDurationMs);
      }
    }
  }

  @Test
  public void registersPlatformVideoViewFactory() {
    verify(mockPlatformViewRegistry)
        .registerViewFactory(
            eq("plugins.flutter.dev/video_player_android"), any(PlatformVideoViewFactory.class));
  }

  @Test
  public void createsPlatformViewVideoPlayer() throws Exception {
    try (MockedStatic<PlatformViewVideoPlayer> mockedPlatformViewVideoPlayerStatic =
        mockStatic(PlatformViewVideoPlayer.class)) {
      mockedPlatformViewVideoPlayerStatic
          .when(() -> PlatformViewVideoPlayer.create(any(), any(), any(), any()))
          .thenReturn(mock(PlatformViewVideoPlayer.class));

      final CreationOptions options =
          new CreationOptions(
              "https://flutter.github.io/assets-for-api-docs/assets/videos/bee.mp4",
              null,
              new HashMap<>(),
              null,
              null);

      final long playerId = plugin.createForPlatformView(options);

      final LongSparseArray<VideoPlayer> videoPlayers = getVideoPlayers();
      assertTrue(videoPlayers.get(playerId) instanceof PlatformViewVideoPlayer);
    }
  }

  @Test
  public void createsTextureVideoPlayer() throws Exception {
    try (MockedStatic<TextureVideoPlayer> mockedTextureVideoPlayerStatic =
        mockStatic(TextureVideoPlayer.class)) {
      mockedTextureVideoPlayerStatic
          .when(() -> TextureVideoPlayer.create(any(), any(), any(), any(), any()))
          .thenReturn(mock(TextureVideoPlayer.class));

      final CreationOptions options =
          new CreationOptions(
              "https://flutter.github.io/assets-for-api-docs/assets/videos/bee.mp4",
              null,
              new HashMap<>(),
              null,
              null);

      final TexturePlayerIds ids = plugin.createForTextureView(options);

      final LongSparseArray<VideoPlayer> videoPlayers = getVideoPlayers();
      assertTrue(videoPlayers.get(ids.getPlayerId()) instanceof TextureVideoPlayer);
    }
  }
}

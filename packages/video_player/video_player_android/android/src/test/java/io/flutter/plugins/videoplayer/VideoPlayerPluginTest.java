// Copyright 2013 The Flutter Authors
// Use of this source code is governed by a BSD-style license that can be
// found in the LICENSE file.

package io.flutter.plugins.videoplayer;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import android.content.Context;
import android.util.LongSparseArray;
import io.flutter.embedding.engine.plugins.FlutterPlugin;
import io.flutter.plugin.common.BinaryMessenger;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.StandardMethodCodec;
import io.flutter.plugin.platform.PlatformViewRegistry;
import io.flutter.plugins.videoplayer.platformview.PlatformVideoViewFactory;
import io.flutter.plugins.videoplayer.platformview.PlatformViewVideoPlayer;
import io.flutter.plugins.videoplayer.texture.TextureVideoPlayer;
import io.flutter.view.TextureRegistry;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class VideoPlayerPluginTest {
  @Mock private TextureRegistry mockTextureRegistry;
  @Mock private TextureRegistry.SurfaceProducer mockSurfaceProducer;
  @Mock private PlatformViewRegistry mockPlatformViewRegistry;
  private VideoPlayerPlugin plugin;

  @Before
  public void setUp() {
    MockitoAnnotations.openMocks(this);
    when(mockTextureRegistry.createSurfaceProducer()).thenReturn(mockSurfaceProducer);
  }

  private FlutterPlugin.FlutterPluginBinding createMockBinding() {
    FlutterPlugin.FlutterPluginBinding binding = mock(FlutterPlugin.FlutterPluginBinding.class);
    when(binding.getApplicationContext()).thenReturn(mock(Context.class));
    when(binding.getTextureRegistry()).thenReturn(mockTextureRegistry);
    when(binding.getBinaryMessenger())
        .thenReturn(mock(BinaryMessenger.class));
    when(binding.getPlatformViewRegistry()).thenReturn(mockPlatformViewRegistry);
    return binding;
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
  public void registersPlatformVideoViewFactory() {
    plugin = new VideoPlayerPlugin();
    plugin.onAttachedToEngine(createMockBinding());
    verify(mockPlatformViewRegistry)
        .registerViewFactory(
            eq("plugins.flutter.dev/video_player_android"), any(PlatformVideoViewFactory.class));
  }

  @Test
  public void registersAndClearsMuxDataChannel() {
    plugin = new VideoPlayerPlugin();
    final FlutterPlugin.FlutterPluginBinding binding = createMockBinding();
    final BinaryMessenger messenger = binding.getBinaryMessenger();

    plugin.onAttachedToEngine(binding);
    verify(messenger)
        .setMessageHandler(
            eq("upscrolled/mux_data"), any(BinaryMessenger.BinaryMessageHandler.class));

    plugin.onDetachedFromEngine(binding);
    verify(messenger).setMessageHandler(eq("upscrolled/mux_data"), isNull());
  }

  @Test
  public void muxDataChannelHandlesConfigureAndMetadataOnly() {
    plugin = new VideoPlayerPlugin();
    final FlutterPlugin.FlutterPluginBinding binding = createMockBinding();
    final BinaryMessenger messenger = binding.getBinaryMessenger();
    plugin.onAttachedToEngine(binding);

    final ArgumentCaptor<BinaryMessenger.BinaryMessageHandler> handlerCaptor =
        ArgumentCaptor.forClass(BinaryMessenger.BinaryMessageHandler.class);
    verify(messenger).setMessageHandler(eq("upscrolled/mux_data"), handlerCaptor.capture());
    final BinaryMessenger.BinaryMessageHandler handler = handlerCaptor.getValue();

    final Map<String, Object> configureArgs = new HashMap<>();
    // An empty env key keeps monitoring disabled for the rest of the suite.
    configureArgs.put("envKey", "");
    configureArgs.put("viewerId", "");
    assertNull(invokeMuxMethod(handler, "configure", configureArgs));

    final Map<String, Object> metadataArgs = new HashMap<>();
    metadataArgs.put("uri", "https://stream.mux.com/abc.m3u8");
    metadataArgs.put("postId", "post");
    metadataArgs.put("creatorId", "creator");
    metadataArgs.put("contentId", "content");
    metadataArgs.put("videoTitle", "title");
    assertNull(invokeMuxMethod(handler, "registerVideoMetadata", metadataArgs));

    final ByteBuffer unknownReply = invokeMuxMethodRaw(handler, "somethingElse", null);
    assertNull(unknownReply);
  }

  private static Object invokeMuxMethod(
      BinaryMessenger.BinaryMessageHandler handler, String method, Object arguments) {
    final ByteBuffer reply = invokeMuxMethodRaw(handler, method, arguments);
    assertNotNull(reply);
    reply.rewind();
    return StandardMethodCodec.INSTANCE.decodeEnvelope(reply);
  }

  private static ByteBuffer invokeMuxMethodRaw(
      BinaryMessenger.BinaryMessageHandler handler, String method, Object arguments) {
    final ByteBuffer message =
        StandardMethodCodec.INSTANCE.encodeMethodCall(new MethodCall(method, arguments));
    message.rewind();
    final ByteBuffer[] reply = new ByteBuffer[1];
    handler.onMessage(message, r -> reply[0] = r);
    return reply[0];
  }

  @Test
  public void createsPlatformViewVideoPlayer() throws Exception {
    plugin =
        new VideoPlayerPlugin(
            (context, callbacks, asset, options) -> mock(PlatformViewVideoPlayer.class), null);
    plugin.onAttachedToEngine(createMockBinding());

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

  @Test
  public void createsTextureVideoPlayer() throws Exception {
    plugin =
        new VideoPlayerPlugin(
            null, (context, callbacks, producer, asset, options) -> mock(TextureVideoPlayer.class));
    plugin.onAttachedToEngine(createMockBinding());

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

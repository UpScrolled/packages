// Mux Data integration for the Android video_player plugin (vendored fork).
//
// Attaches Mux's Media3 Data SDK to the ExoPlayer that the plugin creates so
// that QoE metrics are reported to Mux. This is the only place Mux is
// referenced. Global configuration (env key + viewer id) is pushed from Dart
// via the `upscrolled/mux_data` method channel handled in VideoPlayerPlugin.

package io.flutter.plugins.videoplayer

import android.content.Context
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.exoplayer.ExoPlayer
import com.mux.stats.sdk.core.model.CustomData
import com.mux.stats.sdk.core.model.CustomerData
import com.mux.stats.sdk.core.model.CustomerPlayerData
import com.mux.stats.sdk.core.model.CustomerVideoData
import com.mux.stats.sdk.muxstats.MuxStatsSdkMedia3
import com.mux.stats.sdk.muxstats.monitorWithMuxData
import java.util.concurrent.ConcurrentHashMap

class MuxMonitor {
  private val PLAYER_NAME = "upscrolled_flutter"
  private val MAX_METADATA_ENTRIES = 512

  @Volatile private var envKey: String = ""
  @Volatile private var viewerId: String = ""
  private val metadataByUri = ConcurrentHashMap<String, VideoMetadata>()

  data class VideoMetadata(
    val postId: String? = null,
    val creatorId: String? = null,
    val contentId: String? = null,
    val videoTitle: String? = null,
    val sourceUri: String? = null,
  )

  fun isEnabled(): Boolean = envKey.isNotEmpty()

  /** Stores the configuration pushed from Dart for this engine. */
  fun configure(envKey: String?, viewerId: String?) {
    if (this.envKey != (envKey ?: "") || this.viewerId != (viewerId ?: "")) {
      metadataByUri.clear()
    }
    this.envKey = envKey ?: ""
    this.viewerId = viewerId ?: ""
  }

  /** Stores per-video metadata keyed by playback URI. */
  fun registerVideoMetadata(
    uri: String?,
    postId: String?,
    creatorId: String?,
    contentId: String?,
    videoTitle: String?,
    sourceUri: String?,
  ) {
    if (uri.isNullOrEmpty()) return
    trimMetadataIfNeeded()
    metadataByUri[uri] =
      VideoMetadata(
        postId = postId,
        creatorId = creatorId,
        contentId = contentId,
        videoTitle = videoTitle,
        sourceUri = sourceUri,
      )
  }

  private fun trimMetadataIfNeeded() {
    if (metadataByUri.size < MAX_METADATA_ENTRIES) return
    val oldestKey = metadataByUri.keys.firstOrNull() ?: return
    metadataByUri.remove(oldestKey)
  }

  /**
   * Attaches a Mux monitor to [player], deriving the Mux `video_id` from a Mux HLS URL when
   * possible. Returns the monitor (to be released on dispose) or null when monitoring is not active
   * (e.g. empty env key).
   */
  fun monitor(context: Context, player: ExoPlayer, uri: String?): MuxStatsSdkMedia3<ExoPlayer>? {
    val key = envKey
    if (key.isEmpty()) {
      return null
    }
    return try {
      val metadata = uri?.let { metadataByUri.remove(it) }
      val customerData =
        CustomerData().apply {
          customerPlayerData =
            CustomerPlayerData().apply {
              playerName = PLAYER_NAME
              if (viewerId.isNotEmpty()) {
                viewerUserId = viewerId
              }
            }
          customerVideoData =
            CustomerVideoData().apply {
              playbackIdFromUri(metadata?.sourceUri ?: uri)?.let { videoId = it }
              metadata?.videoTitle?.takeIf { title -> title.isNotEmpty() }?.let { videoTitle = it }
            }
          metadata?.let { meta ->
            val hasCustomFields =
              !meta.postId.isNullOrEmpty() ||
                !meta.creatorId.isNullOrEmpty() ||
                !meta.contentId.isNullOrEmpty()
            if (hasCustomFields) {
              customData =
                CustomData().apply {
                  meta.postId?.takeIf { id -> id.isNotEmpty() }?.let { id -> customData1 = id }
                  meta.creatorId?.takeIf { id -> id.isNotEmpty() }?.let { id -> customData2 = id }
                  meta.contentId?.takeIf { id -> id.isNotEmpty() }?.let { id -> customData3 = id }
                }
            }
          }
        }
      // No player View is available (rendering is via a Flutter texture/surface),
      // so the SDK derives screen size from the Context; view-size dependent
      // metrics are approximate, core metrics are accurate.
      player.monitorWithMuxData(context = context, envKey = key, customerData = customerData)
    } catch (t: Exception) {
      Log.w("VideoPlayerMux", "Unable to attach monitoring")
      null
    }
  }

  /** Releases a monitor previously returned by [monitor]. */
  fun release(handle: Any?) {
    (handle as? MuxStatsSdkMedia3<*>)?.let {
      try {
        it.release()
      } catch (_: Throwable) {
        // ignore
      }
    }
  }

  /** Mirrors the Dart-side logic: extract the Mux playback id from a Mux HLS URL. */
  fun playbackIdFromUri(uri: String?): String? {
    if (uri.isNullOrEmpty()) {
      return null
    }
    val parsed = uri.toUri()
    val path = parsed.lastPathSegment ?: return null
    if (parsed.host.equals("stream.mux.com", ignoreCase = true) && path.endsWith(".m3u8")) {
      return path.removeSuffix(".m3u8").takeIf { it.isNotEmpty() }
    }
    return null
  }
}

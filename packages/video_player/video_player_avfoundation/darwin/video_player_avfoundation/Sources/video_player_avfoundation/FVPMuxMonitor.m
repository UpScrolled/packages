// Mux Data integration for the AVFoundation video_player plugin (vendored fork).
// See FVPMuxMonitor.h for the overview.

#import "./include/video_player_avfoundation/FVPMuxMonitor.h"

#if TARGET_OS_IOS
@import UIKit;
@import MUXSDKStats;
#endif

static NSString *const kFVPMuxChannelName = @"upscrolled/mux_data";
static NSString *const kFVPMuxPlayerName = @"upscrolled_flutter";
static NSUInteger const kFVPMuxMaxMetadataEntries = 512;

@implementation FVPMuxMonitor

static FlutterMethodChannel *_channel = nil;
static NSString *_envKey = @"";
static NSString *_viewerId = @"";
static NSMutableDictionary<NSString *, NSDictionary *> *_metadataByUri = nil;

+ (void)storeMetadata:(NSDictionary *)metadata forURI:(NSString *)uri {
  if (uri.length == 0 || metadata == nil) {
    return;
  }
  // Keep only a bounded number of pending entries to avoid unbounded growth if
  // many preloads occur before playback.
  if (_metadataByUri.count >= kFVPMuxMaxMetadataEntries) {
    NSString *oldestKey = _metadataByUri.allKeys.firstObject;
    if (oldestKey != nil) {
      [_metadataByUri removeObjectForKey:oldestKey];
    }
  }
  _metadataByUri[uri] = metadata;
}

+ (nullable NSDictionary *)consumeMetadataForURI:(nullable NSString *)uri {
  if (uri.length == 0) {
    return nil;
  }
  NSDictionary *metadata = _metadataByUri[uri];
  if (metadata != nil) {
    [_metadataByUri removeObjectForKey:uri];
  }
  return metadata;
}

+ (void)registerWithMessenger:(NSObject<FlutterBinaryMessenger> *)messenger {
  _metadataByUri = [NSMutableDictionary dictionary];
  _channel = [FlutterMethodChannel methodChannelWithName:kFVPMuxChannelName
                                         binaryMessenger:messenger];
  [_channel setMethodCallHandler:^(FlutterMethodCall *call, FlutterResult result) {
    if ([call.method isEqualToString:@"configure"]) {
      NSDictionary *args = [call.arguments isKindOfClass:[NSDictionary class]] ? call.arguments : @{};
      id env = args[@"envKey"];
      id viewer = args[@"viewerId"];
      _envKey = [env isKindOfClass:[NSString class]] ? env : @"";
      _viewerId = [viewer isKindOfClass:[NSString class]] ? viewer : @"";
      result(nil);
    } else if ([call.method isEqualToString:@"registerVideoMetadata"]) {
      NSDictionary *args = [call.arguments isKindOfClass:[NSDictionary class]] ? call.arguments : @{};
      id uri = args[@"uri"];
      if ([uri isKindOfClass:[NSString class]] && [(NSString *)uri length] > 0) {
        [self storeMetadata:args forURI:(NSString *)uri];
      }
      result(nil);
    } else {
      result(FlutterMethodNotImplemented);
    }
  }];
}

+ (nullable NSString *)stringForKey:(NSString *)key inDictionary:(NSDictionary *)dict {
  id value = dict[key];
  return [value isKindOfClass:[NSString class]] ? value : nil;
}

/// Mirrors the Dart-side logic in video_display.dart: extract the Mux playback
/// id from a `https://stream.mux.com/<id>.m3u8` URL.
+ (nullable NSString *)playbackIdFromURI:(nullable NSString *)uri {
  if (uri.length == 0) {
    return nil;
  }
  NSURLComponents *components = [NSURLComponents componentsWithString:uri];
  NSString *path = components.path ?: @"";
  if ([uri containsString:@"stream.mux.com"] && [path hasSuffix:@".m3u8"]) {
    NSString *last = [path lastPathComponent];
    NSRange range = [last rangeOfString:@".m3u8"];
    if (range.location != NSNotFound) {
      return [last substringToIndex:range.location];
    }
  }
  return nil;
}

+ (nullable NSString *)attachToPlayer:(AVPlayer *)player uri:(nullable NSString *)uri {
#if TARGET_OS_IOS
  if (_envKey.length == 0 || player == nil) {
    return nil;
  }

  NSString *playerName = [[NSUUID UUID] UUIDString];

  MUXSDKCustomerPlayerData *playerData =
      [[MUXSDKCustomerPlayerData alloc] initWithEnvironmentKey:_envKey];
  playerData.playerName = kFVPMuxPlayerName;
  if (_viewerId.length > 0) {
    playerData.viewerUserId = _viewerId;
  }

  MUXSDKCustomerVideoData *videoData = [[MUXSDKCustomerVideoData alloc] init];
  NSString *playbackId = [self playbackIdFromURI:uri];
  if (playbackId.length > 0) {
    videoData.videoId = playbackId;
  }

  NSDictionary *metadata = [self consumeMetadataForURI:uri];
  if (metadata != nil) {
    NSString *videoTitle = [self stringForKey:@"videoTitle" inDictionary:metadata];
    if (videoTitle.length > 0) {
      videoData.videoTitle = videoTitle;
    }
  }

  MUXSDKCustomData *customData = nil;
  if (metadata != nil) {
    customData = [[MUXSDKCustomData alloc] init];
    NSString *postId = [self stringForKey:@"postId" inDictionary:metadata];
    NSString *creatorId = [self stringForKey:@"creatorId" inDictionary:metadata];
    NSString *contentId = [self stringForKey:@"contentId" inDictionary:metadata];
    if (postId.length > 0) {
      customData.customData1 = postId;
    }
    if (creatorId.length > 0) {
      customData.customData2 = creatorId;
    }
    if (contentId.length > 0) {
      customData.customData3 = contentId;
    }
  }

  MUXSDKCustomerData *customerData =
      [[MUXSDKCustomerData alloc] initWithCustomerPlayerData:playerData
                                                   videoData:videoData
                                                    viewData:nil
                                                  customData:customData
                                                  viewerData:nil];

  // The plugin renders into a Flutter texture (no AVPlayerLayer), so report a
  // fixed size approximating the rendered area for view-size-dependent metrics.
  CGSize fixedSize = [UIScreen mainScreen].bounds.size;

  [MUXSDKStats monitorAVPlayer:player
                withPlayerName:playerName
               fixedPlayerSize:fixedSize
                  customerData:customerData];
  return playerName;
#else
  return nil;
#endif
}

+ (void)detachPlayerName:(nullable NSString *)name {
#if TARGET_OS_IOS
  if (name.length == 0) {
    return;
  }
  [MUXSDKStats destroyPlayer:name];
#endif
}

@end

# video\_player\_android

The Android implementation of [`video_player`][1].

## Usage

This package is [endorsed][2], which means you can simply use `video_player`
normally. This package will be automatically included in your app when you do,
so you do not need to add it to your `pubspec.yaml`.

However, if you `import` this package to use any of its APIs directly, you
should add it to your `pubspec.yaml` as usual.

## Fork maintenance

See [FORK_NOTES.md](FORK_NOTES.md) for the customization map and regression
contracts, and the [repository upgrade guide](../../../FORK_MAINTENANCE.md)
before synchronizing upstream changes.

## UpScrolled Mux monitoring

This fork adds Mux Data to the native player for both rendering modes. Configure
`upscrolled/mux_data` with `configure` (`envKey`, `viewerId`) before creating
players. An empty environment key disables attachment for new players.
`registerVideoMetadata` accepts `uri`, `postId`, `creatorId`, `contentId`,
`videoTitle`, and optional `sourceUri` for playback through a local cache proxy.

The application must include Mux's Maven repository in its dependency repositories:

```kotlin
maven {
    url = uri("https://muxinc.jfrog.io/artifactory/default-maven-release-local")
    content { includeGroupByRegex("com\\.mux(\\..*)?") }
}
```

The adapter targets Media3 1.9. Version 1.13.0 supports compile SDK 36;
Mux 1.13.1 and 1.13.2 require compile SDK 37. Revalidate the application's
resolved native dependencies when upgrading either library.

## Known issues

Using `VideoViewType.platformView` is not currently recommended on Android due to a known [issue][3] affecting platform views on Android.

[1]: https://pub.dev/packages/video_player
[2]: https://flutter.dev/to/endorsed-federated-plugin
[3]: https://github.com/flutter/flutter/issues/164899

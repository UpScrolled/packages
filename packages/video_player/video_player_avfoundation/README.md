# video\_player\_avfoundation

The iOS and macOS implementation of [`video_player`][1].

## Usage

This package is [endorsed][2], which means you can simply use `video_player`
normally. This package will be automatically included in your app when you do,
so you do not need to add it to your `pubspec.yaml`.

However, if you `import` this package to use any of its APIs directly, you
should add it to your `pubspec.yaml` as usual.

## UpScrolled Mux monitoring

This fork adds Mux Data monitoring to iOS AVPlayer instances in both rendering
modes. CocoaPods and Swift Package Manager link Mux AVPlayer 4.17; macOS does
not attach Mux monitoring.

Configure the `upscrolled/mux_data` channel using `configure` (`envKey`,
`viewerId`) before creating players. Register metadata using
`registerVideoMetadata` with `uri`, `postId`, `creatorId`, `contentId`,
`videoTitle`, and optional `sourceUri` when playback uses a local cache proxy.
An empty environment key disables attachment for new players. Existing SDK
views retain their original metadata until disposed.

[1]: https://pub.dev/packages/video_player
[2]: https://flutter.dev/to/endorsed-federated-plugin

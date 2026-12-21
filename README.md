# Nuvio Compare

An unofficial iPad build of [Nuvio Enhanced](https://github.com/luqmanfadlli/NuvioMobile-Enhanced/tree/c3774c21185e222c2eec52aa79dd06f89f7d44f4), based on Nuvio Mobile. Local profiles only.

## SideStore updates

Add this URL in SideStore → Sources.

https://raw.githubusercontent.com/ImNickA/Nuvio-Compare/main/store.json

## Playback

From build 174, tap AirPlay in the viewer toolbar for direct HTTPS streams that work in Apple’s player. Tap the device picker, then select your TV. Done returns to Nuvio paused and requests a seek to the last reported position for on-demand video. For incompatible formats or sources requiring special headers, try Screen Mirroring in Control Centre.

If playback fails to start in Nuvio, up to three eligible backups are sampled concurrently. The first with confirmed English audio goes to the player. A sample cannot guarantee sustained playback. Sample checks contact each host and can use additional data.

Choose **Test streams · AirPlay** to compare a sample of direct HTTPS links. The iPad checks for English audio tracks and measures short transfers. Select **Play in Nuvio** for playback with tested alternatives, or **AirPlay** for Apple-compatible media. From build 171, manual picks and Play Best can also try other direct HTTPS links on startup failure. The app checks English audio before switching. The queue is limited to 12 links and checks new candidates for about 25 seconds per failure. Audio checks can miss files with missing language tags. The app contacts the selected providers and their video hosts to test links.

## Source

The December 2026 modifications include stream comparison, audio selection, AirPlay, provider selection, error recovery and custom packaging. The corresponding code is included under GPLv3. See [LICENSE](LICENSE) and [upstream documentation](UPSTREAM.md) for credits and dependencies.

Build on macOS with Xcode 27, Java 17 and the pinned MPVKit submodule. Run `bash scripts/prepare-ios-dependencies.sh`, then `bash scripts/build-ios-ipa.sh` with NUVIO_IOS_DISTRIBUTION=full. Run `python3 scripts/package-ipad.py` with the resulting unsigned IPA path. Account sign-in requires separate server configuration.

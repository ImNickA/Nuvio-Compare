# Nuvio Compare

An unofficial iPad build of [Nuvio Enhanced](https://github.com/luqmanfadlli/NuvioMobile-Enhanced/tree/c3774c21185e222c2eec52aa79dd06f89f7d44f4), based on Nuvio Mobile. Use a local profile or sign in to a Nuvio account. Starting with build 179, Compare uses the [public Nuvio API](https://nuvio.tv/docs/server-api) by default. Enter your credentials only in the app.

## SideStore updates

Add this URL in SideStore → Sources.

https://raw.githubusercontent.com/ImNickA/Nuvio-Compare/main/store.json

## Sports

On iPad, Sports opens on Formula 1. The 2026 and 2027 schedules use local time and estimated session durations. Circuit outlines and calendar credits are in iosApp/iosApp/CircuitCredits.txt. External pages may reveal results. Live channels require your own playlist or a configured F1 Live add-on. The optional IPTV-org directory contains public channel listings. Availability and rights vary by location. Use streams you have permission to view.

Startup tests check up to nine eligible direct HTTPS feeds, three at once. They contact those hosts and use data. The first to display a frame wins. Apple playback compatibility and reliable sustained speed are separate considerations.

Driver luck is hidden until you choose a cutoff and reveal it. It covers selected incidents in 2026. A zero can mean no recorded event. Scores reflect estimated impact, with no debit for your own driving errors. See LuckData.kt for the event ledger and evidence links. Calendar and incident changes require a new build.

## Playback

From build 174, tap AirPlay in the viewer toolbar for direct HTTPS streams that work in Apple’s player. Tap the device picker, then select your TV. Done returns to Nuvio paused and requests a seek to the last reported position for on-demand video. For incompatible formats or sources requiring special headers, try Screen Mirroring in Control Centre.

If playback fails to start in Nuvio, up to three eligible backups are sampled concurrently. Build 176 requires English audio and a decoded frame before handing the first successful backup to the player. It samples up to 2 MiB per candidate and may use additional data for native media checks. A local score derived from startup results helps order future backup attempts. A sample cannot guarantee sustained playback. Sample checks contact each host and can use additional data.

Choose **Test streams · AirPlay** to compare a sample of direct HTTPS links. The iPad checks for English audio tracks and measures short transfers. Select **Play in Nuvio** for playback with tested alternatives, or **AirPlay** for Apple-compatible media. From build 171, manual picks and Play Best can also try other direct HTTPS links on startup failure. The app checks English audio before switching. The queue is limited to 12 links and checks new candidates for about 25 seconds per failure. Audio checks can miss files with missing language tags. The app contacts the selected providers and their video hosts to test links.

## AirPlay conversion

A verified Apple frame is a local compatibility check. Your receiver must also support the video. If native playback fails, tap **Convert for AirPlay**. The iPad downloads the complete file before repackaging H.264 or HEVC video and a tagged English audio track into MP4. Non-AAC audio is converted to stereo AAC. This requires a direct file with a known size up to 3 GB and enough space for both copies. The temporary files are removed on normal exit. External subtitles and extra audio tracks are omitted.

## Trakt

Open **Settings → Services → Tracking → Trakt** and use the link to [register a personal Trakt app](https://trakt.tv/oauth/applications/new). Enter `nuvio://auth/trakt` as the redirect URI. For PKCE, enter the client ID, leave the legacy secret blank, save to Keychain and choose **Connect Trakt**. Build 179 opens an iPad sign-in session to keep the callback in Compare even when the original Nuvio app is installed. Keys apply to this installation. Disconnect your profiles before replacing the keys. Never post keys or activation codes in issues.

## Source

The December 2026 modifications include stream comparison, audio selection, AirPlay, provider selection, error recovery and custom packaging. The corresponding code is included under GPLv3. See [LICENSE](LICENSE) and [upstream documentation](UPSTREAM.md) for credits and dependencies.

Build on macOS with Xcode 27, Java 17 and the pinned MPVKit submodule. Run `bash scripts/prepare-ios-dependencies.sh`, then `bash scripts/build-ios-ipa.sh` with NUVIO_IOS_DISTRIBUTION=full. Run `python3 scripts/package-ipad.py` with the resulting unsigned IPA path. Account sign-in requires separate server configuration.

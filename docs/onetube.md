# OneTube on Android

OneTube is available on Android phones and tablets. Change its tab visibility under Settings → Layout. Settings → OneTube contains sign-in, feed, playback, caption and SponsorBlock preferences. The full distribution also offers a separate Continue Watching row on Home. The row defaults to off.

## Integration

- The feed and Android playback code live under `composeApp/src/androidMain/kotlin/com/nuvio/app/youtube`. The application installs the callbacks in `OneTube.kt`. Platforms without those callbacks hide the feature.
- `YouTubePlayRequest.playerLaunch` carries the resolved URL, request headers and resume position into the existing player. OneTube uses ExoPlayer. Its DASH server listens on loopback. During Cast playback, the Cast bridge can use a combined stream or a temporary LAN relay for the manifest.
- OneTube progress stays separate from movie and series history. Local resume data is scoped to the Zuvio profile. When signed into YouTube, playback can update the signed-in YouTube history. The linked account record in profile settings contains the account identifier, name, email and avatar. YouTube sign-in credentials stay on the device.
- Keep translations in the dedicated `strings_onetube.xml` files. Keep upstream engine changes in `mediaservicecore`. When updating, retain the explicit NanoJSON and annotation dependencies. The optional Cronet interceptor was disabled in the source and its dependencies are omitted here.

## Device checks

1. Check the tab on a phone and a tablet, hide it in Layout, then enable it again. Open another tab after a search and verify that Back goes to the expected screen.
2. Start an unsigned feed video, change quality and audio, check caption positioning and scrub to a storyboard frame. Test a live video with chat and a video with SponsorBlock segments.
3. In the full build, enable the Home row, exit a video partway through, then resume from Home. Check that a finished video leaves the row and that neither video appears in the movie library. Switch profiles and check that local progress stays separate.
4. Test sign-in, returning from the browser, account switching and sign-out. Check autoplay and use Back to return to the original tab.
5. Cast to a receiver on the same network, disconnect and confirm local playback resumes. Verify ordinary movie, Live TV and offline playback separately.

## Source and licences

Adapted from [Nuvio-One-M at 4039fe2](https://github.com/zoga2o3-ops/Nuvio-One-M/tree/4039fe24c906c83bc09fa373faa83ec85e3092c9) by zoga2o3-ops under GPLv3. The Android engine includes SmartTube's MediaServiceCore and SharedModules by Yurii Liskov. Their notices are in `mediaservicecore/LICENSE-MediaServiceCore` and `mediaservicecore/LICENSE-SharedModules`. Apache Commons IO and J2V8 retain their own licence files. SponsorBlock supplies community segment data when enabled.

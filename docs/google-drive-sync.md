# Google Drive profile sync

Open **Settings → Advanced → Backup → Google Drive sync** on each device. Sign into the same Google account and open the corresponding Zuvio profile. A guest profile uses its profile number. Signed-in profiles use their Zuvio account and profile identity. On first connection, an existing backup with different settings prompts for a choice.

Sync runs when the profile opens and checks every minute while the app is active. Tap Google Drive sync to check immediately. Independent section edits merge. When two devices change the same section, the app asks which copy to use. Turning sync off leaves the Drive backup available for reconnection.

The snapshot includes native library membership and display settings, watched history, resume positions, add-on order and enabled flags, home rows and pin placement, Live TV sources and favorites, and the ordinary settings export. Live TV credentials and configured URLs can be present. Tracker accounts, offline video files and Google tokens are outside the snapshot. Both mobile apps read the same versioned JSON in Drive’s private application data folder.

## Build configuration

1. Enable the Google Drive API in one Google Cloud project. Configure the OAuth consent screen with the `https://www.googleapis.com/auth/drive.appdata` scope. If the project is in testing, add the Google accounts used for device tests.
2. Register an Android OAuth client for each application ID and SHA-1 signing certificate pair used to distribute the app. This repo uses `com.zuvio.app` and `com.zuvio.app.debug`. Google Play services resolves the client from the installed package and signature.
3. In the same project, register an iOS OAuth client for the signed app’s bundle identifier. For client ID `123-example.apps.googleusercontent.com`, set `GOOGLE_DRIVE_IOS_CLIENT_PREFIX = 123-example` in `iosApp/Configuration/GoogleDrive.xcconfig`. The IPA script also accepts this value from the environment or `local.properties`, including the existing release-properties CI secret. Xcode expands the client ID and reverse URL scheme from this value.

## Device verification

Connect a populated profile, then connect the corresponding profile on a clean installation and choose the Drive copy. Check one disabled add-on, one pinned home row, a Live TV favorite, a library item and an episode resume position. Change the resume position, allow a sync, and check it on the first device. Switch profiles and verify that only the linked profile updates. Edit the same section offline on both devices and verify that a conflict requires a choice.

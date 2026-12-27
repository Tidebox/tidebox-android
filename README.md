# Tidebox for Android

The Android app of [Tidebox](https://github.com/tidebox/tidebox), the
self-hosted cloud for your files and photos. It talks only to your own
server: no account elsewhere, no Google Play Services, no trackers, no ads.

Kotlin and Jetpack Compose, Android 10 or later, in English and Italian.

<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.jpg" width="24%" alt="Photos in a timeline, by month and day">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="24%" alt="Folders and files in a list">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.jpg" width="24%" alt="Photos on a map">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="24%" alt="Camera backup with the result of the last run">
</p>

## What it does

- **Files**: list and grid, search with filters, recent, starred, trash,
  multiple selection, move and copy, versions, public links.
- **Photos**: a timeline by day and month, map, places, albums, people.
  Each part appears when the server offers it.
- **Shared with me**: folders and files that other people on the same server
  share with you.
- **Uploads** that survive a lost connection, a closed app and a restart of
  the phone. Files, whole folders, or "Share" from any app.
- **Camera backup** (off until you turn it on): choose albums, folder, Wi-Fi
  or charging only. Photos already on the server are not sent twice.
- **Photos keep their location**: the original file is uploaded byte by byte
  ([how](docs/photo-location.md)).
- **Offline files**, kept up to date in the background.
- **Viewers** for images, video, audio and PDF; other files open in the app
  of your choice.
- **Tidebox in the system's Files app**, so every app can open and save there.
- **Quick sign-in**: approve a browser from the phone, without typing a
  password.
- **App lock** with fingerprint, face or the phone's PIN.

## Install

1. Download an APK from the
   [releases](https://github.com/tidebox/tidebox-android/releases) (the first
   one here is 1.7.0) and open it on the phone. Android asks once to allow the app you opened it from.
2. In Tidebox on the web go to Settings > Connections > Devices and choose
   **Pair a phone**.
3. In the app scan the QR code, or type the address and the code.

The phone must reach the server: on the same network, through a VPN, or at a
public address. HTTPS with a certificate of your own CA works if the CA is
installed on the phone. Plain HTTP works too, and the app says so while
pairing.

### Coming from version 1.6 or earlier

The app then had another id (`app.cloudspace`), so for Android this is a
different app and both can be installed. Let the old app finish its uploads,
install this one, pair it, then uninstall the old one. Nothing changes on
the server, and the camera backup recognises the photos it already has.

## Two builds

| APK | Updates |
| --- | --- |
| `tidebox-<version>.apk` (`direct`) | The app updates itself from the server it is paired with ([how](docs/updates.md)). |
| `tidebox-<version>-store.apk` (`store`) | There is no updater in it and it cannot install anything. Updates come from the app you installed Tidebox with. |

Everything else is the same. They have the same id, the same key and the
same version numbers, so one installs over the other and keeps your data.

## Permissions

| Permission | Why |
| --- | --- |
| Internet, network state | Talk to the server; wait for Wi-Fi when you ask for it |
| Nearby devices (Android 17 and later) | Reach a server on the same Wi-Fi as the phone; asked for only if yours is there |
| Notifications | Progress of uploads, sign-in requests |
| Photos and videos, media location | Camera backup, and the location inside the photos you upload |
| Camera | Scan QR codes (nothing is recorded) |
| Biometrics | App lock |
| Foreground service, start at boot, ignore battery optimisation | Uploads and backup go on with the screen off; the last one is asked for and optional |
| Install packages (`direct` only) | Install the updates of the app itself |

The map of the photos, and the small one in the details of a photo, download
map images from OpenStreetMap while you look at them. That is the only server
contacted besides yours.

## Build

You need a JDK 17 or later (tested with 21) and the Android SDK with
`platforms;android-37.2`.

```sh
export JAVA_HOME=/path/to/jdk
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleDebug     # both builds, installable beside the released app
./gradlew assembleRelease   # both builds, signed when a key is set
./gradlew lint
```

The APKs are in `app/build/outputs/apk/`. Add `Store` or `Direct` for one of
them, for example `assembleStoreDebug`. On Windows use `gradlew.bat`.

### Signing

The key is never in the repository. Write a properties file somewhere else:

```properties
storeFile=/path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

and name it with `-Ptidebox.signing=/path/to/keystore.properties` or the
`TIDEBOX_SIGNING` environment variable. Without it the release APKs are
unsigned.

### Making a release

Write the notes in `CHANGELOG.md` (section `## <version>`, with `### it` and
`### en`) and, for the stores, in
`fastlane/metadata/android/<language>/changelogs/<versionCode>.txt` (at most 500
characters). Commit them, then, on Linux:

```sh
scripts/release.sh 1.7.0
```

It raises `versionCode` by one, builds both APKs from scratch, checks them
(id, version, certificate, nothing that F-Droid refuses, no updater in the
`store` one), puts them in `dist/` with their `SHA256SUMS` and commits the
version. If something goes wrong before the commit, the version and `dist/`
stay as they were. With a server set in `scripts/release.env` it also publishes
the `direct` APK there. The top of the script lists the settings.

### Checking a release

Anyone can build a release again and see that the published APKs come from this
source. Put both APKs of the release in `dist/`, then, on Linux with Python 3:

```sh
git checkout v1.7.0
scripts/release.sh 1.7.0 --verify
```

It needs no key. Everything but the signature must be the same; otherwise it
lists what differs. Releases are made with JDK 21 and an Android SDK without an
NDK, and the script asks for the same: with others the APKs come out different.

## Structure

```
app/src/main/java/dev/tidebox/app/
  core/       encrypted session, network, errors, settings, what the server can do
  data/       API models (docs/mobile-api.md of the server), Room database, downloads
  upload/     resumable uploads: protocol, queue, worker
  offline/    offline files and their sync with the server's changes
  backup/     camera backup
  provider/   Tidebox in the system's Files app
  update/     what the app needs from its updater, whichever build it is
  ui/         Compose screens; ui/design has the shared components
app/src/direct/   the updater
app/src/store/    its replacement, which does nothing
fastlane/         texts and images of the pages in the app stores (docs/store-images.md)
docs/fdroid/      how F-Droid builds the app
```

The app reads `GET /api/v1/capabilities` when it starts and shows each
feature only if the server has it. The API is described in
[docs/mobile-api.md](https://github.com/tidebox/tidebox/blob/main/docs/mobile-api.md)
of the server.

A few things still have the project's first name, CloudSpace: the app opens
`cloudspace://pair` links, because old servers show them.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md).

## License

Tidebox for Android is free software under the
[GNU Affero General Public License](LICENSE), version 3 or, at your option,
any later version (`AGPL-3.0-or-later`), like the server. The licenses of the
libraries, the font and the map data are in the app, in Settings > About >
Open-source licenses, and in `app/src/main/assets/licenses/`.

# Twinbox

**English** · [Русский](README.ru.md) · [简体中文](README.zh.md)

[Website](https://twinbox.yukh.net/) · [Documentation](https://twinbox.yukh.net/docs/) · [Changelog](CHANGELOG.md)

A lightweight IPTV, SMB and DLNA media player for Android TV and Android phones.

The Android app and cloud backup server are open source under [Apache 2.0](LICENSE).
This public source includes Twinbox 26.12.11.116. Signed releases
for the built-in updater are distributed through GitHub Releases.

- IPTV: add a playlist URL (M3U / Xtream / provider `get.php` links), groups,
  channel numbers, logos, XMLTV EPG.
- SMB: add a server (address + login/password) → browse its shares → play video,
  seek via HTTP Range, resume where you left off, star favourite shares.
- Discover DLNA / UPnP media servers on your network and browse their folders.
- Use **Open link** to play HTTP and HTTPS media links, HLS, or RTSP over TCP. [See network playback instructions.](https://twinbox.yukh.net/docs/#network-media)
- Remote-first UI: OK / arrows / CH± / BACK.

## Development scope

To keep Twinbox lightweight, the feature set is fixed. Development is
limited to fixing bugs in existing features.

[Report a bug on GitHub](https://github.com/yukh975/twinbox/issues/new?template=bug_report.yml).

## Install

New builds use the Android package ID `net.yukh.twinbox`. Android installs
them separately from older Twinbox versions. You can transfer settings with
an encrypted backup.

Download the latest APK from
[Releases](https://github.com/yukh975/twinbox/releases) and install it on your
Android TV (`adb install -r` or a file manager from USB).

To check for updates, open **About → Updates → Check for updates** in Twinbox.

## Build from source

Use OpenJDK 17 and Android SDK 35. Run `./gradlew :app:assembleDebug` to
build an APK for local testing. See [F-Droid build instructions](docs/fdroid/build.md)
for the build without the built-in updater.

## Verification

APKs are signed with the Twinbox production key (certificate SHA-256
`d3bfa6959ca492634df54bdaa37d4b3a13127703c57d14d2cfe87b316ee44bfe`). The app
verifies the package and signature before installing an update.

## Our projects

- [TermiPort](https://termiport.com/?lang=en)
- [3X-UI Manager](https://yukh.net/3x-ui-manager/)
- [Currency Converter](https://f-droid.org/packages/net.yukh.currency/)
- [3X-UI manual](https://github.com/yukh975/3X-UI-Manual)
- [netadm.pro](https://netadm.pro)

# Twinbox

**English** · [Русский](README.ru.md) · [简体中文](README.zh.md)

[Website](https://twinbox.yukh.net/) · [Documentation](https://twinbox.yukh.net/docs/) · [Changelog](CHANGELOG.md)

A lightweight IPTV, SMB and DLNA media player for Android TV and Android phones.

The Android app and cloud backup server are open source under [Apache 2.0](LICENSE).
Source version **26.12.20.123**.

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

Twinbox is in [closed testing on Google Play](https://twinbox.yukh.net/#alpha).
Join the test and use the same Google account on your Android phone or Android TV
to install and update the app (`net.yukh.twinbox`).

## Build from source

Use OpenJDK 17, Android SDK Platform 36 and Build Tools 35.0.0.
To build a local debug APK with the Google Play configuration, run

```sh
./gradlew :app:assembleDebug -PplayBuild=true -PappBuildDate=26.12.20 -PappBuildNumber=123
```

For a separate F-Droid build, see the [build instructions](docs/fdroid/build.md).

## Verify the signing certificate

The Google Play app signing certificate for version 123 on Android 11 has this SHA-256 fingerprint

`aa2198c99f684577363c2c3698e954e7e098e22ff26fed19089c3ef56c1540bf`

Local debug builds use a different key and cannot update an installation from Google Play.

## Our projects

- [TermiPort](https://termiport.com/?lang=en)
- [3X-UI Manager](https://yukh.net/3x-ui-manager/)
- [Currency Converter](https://f-droid.org/packages/net.yukh.currency/)
- [3X-UI manual](https://github.com/yukh975/3X-UI-Manual)
- [netadm.pro](https://netadm.pro)

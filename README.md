# Twinbox

[Website](https://twinbox.yukh.net/) · [Documentation](https://twinbox.yukh.net/docs/)

A lightweight IPTV, SMB and DLNA media player for Android TV and Android phones.

**This repository holds only releases.** The source code lives in a private
GitLab repository. Releases are published here for in-app updates on the TV.

- IPTV: add a playlist URL (M3U / Xtream / provider `get.php` links), groups,
  channel numbers, logos, XMLTV EPG.
- SMB: add a server (address + login/password) → browse its shares → play video,
  seek via HTTP Range, resume where you left off, star favourite shares.
- Discover DLNA / UPnP media servers on your network and browse their folders.
- Use **Open link** to play HTTP and HTTPS media links, HLS, or RTSP over TCP. [See network playback instructions.](https://twinbox.yukh.net/docs/#network-media)
- Remote-first UI: OK / arrows / CH± / BACK.

## Install

Download the latest APK from
[Releases](https://github.com/yukh975/twinbox/releases) and install it on your
Android TV (`adb install -r` or a file manager from USB).

To check for updates, open **About → Updates → Check for updates** in Twinbox.

## Verification

APKs are signed with the Twinbox production key (certificate SHA-256
`d3bfa6959ca492634df54bdaa37d4b3a13127703c57d14d2cfe87b316ee44bfe`). The app
verifies the package and signature before installing an update.

## Other projects

- [Currency Converter](https://f-droid.org/packages/net.yukh.currency/)
- [TermiPort](https://termiport.com/)

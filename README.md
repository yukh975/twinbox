# Twinbox

**English** · [Русский](README.ru.md) · [简体中文](README.zh.md)

[Website](https://twinbox.yukh.net/) · [Documentation](https://twinbox.yukh.net/docs/) · [Changelog](CHANGELOG.md)

A lightweight IPTV, SMB and DLNA media player for Android TV and Android phones.

The Android app, photo pairing service and cloud backup server are open source under [Apache 2.0](LICENSE).
Source version **26.12.28.153**.

- IPTV: add a playlist URL (M3U / Xtream / provider `get.php` links), groups,
  channel numbers, logos, XMLTV EPG.
- SMB: add a server (address + login/password) → browse its shares → play video,
  seek via HTTP Range, resume where you left off, star favourite shares.
- Discover DLNA / UPnP media servers on your network and browse their folders.
- Use **Open link** to play HTTP and HTTPS media links, HLS, or RTSP over TCP. [See network playback instructions.](https://twinbox.yukh.net/docs/#network-media)
- Remote-first UI: OK / arrows / CH± / BACK.

## Photos and videos

Open **On this device** to select photos and videos from the gallery or grant access to a folder. Removing a selection from Twinbox leaves the originals intact.

On your device or an SMB share, switch between a grid and a list, zoom or rotate photos and create albums. Long-press a folder and choose **Slideshow** to include subfolders. Choose sequential or random order before starting or during playback. Set music, transitions, the timer and photo frame mode under **Photos and slideshow**.

Long-press a folder and choose **Play all** to watch its videos. You can include subfolders and change the order and repeat mode for this session. Switch order without replaying items already shown in this cycle.

In SMB video, press OK twice to pause, OK again to resume and Back to hide the controls. When playing files, repeated Up or Down presses seek by 5, 10, 15, 20 minutes and so on from the starting point. Left and Right start at 10 seconds.

Open **Settings → Video player → Mark as watched before the end**. By default, skipping forward or opening the next file in the final minute marks the current video as watched. Playback support for AVI, RM, RAM, WMV and MPG/MPEG is built in.

On Android TV, go to **On this device → Google Photos**. Scan the QR code with your phone, compare the codes and choose photos or videos. Only accounts on the Google OAuth test list can sign in during testing. Joining the Play test does not grant this access. The selection is temporary. Choose **Disconnect** or leave the selection to end access. On supported phones you can choose a cloud provider in the Android photo picker.

On a phone, double-tap to close a photo, slideshow, IPTV stream or SMB video. Pinch to zoom a photo. On TV, pausing a slideshow lets the system screensaver start. Resume to keep the screen on.

On TV, press ↓ from the bottom menu row to reach the first available section. On **Continue watching**, press → to select × and OK to hide the card without losing your place. Press ← to return to the card. From either control, ↑ returns to the menu item you came from and ↓ selects the first card on the left in the next row.

Settings has six sections. You can reset individual groups. Home and Settings restore the selected card and scroll position when you go back.

On Android TV, open your Google Photos selection to switch to a grid, sort items, start a slideshow or play videos in order. After the TV wakes, Twinbox checks whether your selection is still available. On phones, sorting uses the capture date when available.

## Update alerts

When a new version is available, the About icon pulses green. Open About → Check for updates to check now. You can also set the interval, see when the last check succeeded and open Google Play. Twinbox never installs updates itself.

Release notes, version history and the privacy policy are available in About without a browser. You can copy version and device details or scan the website QR code on TV.

If you have an invitation to internal testing, press and hold Check for updates to choose the notification channel on this device. INTERNAL next to the version number identifies internal alerts. Changing the channel does not grant Google Play access.

## Folders, playback and Home

Search the TV guide by programme name. For channels that support catch-up, select a past programme and open the archive. Set a reminder from the TV guide. Look for the bell and highlight, then open the channel from the reminder. Protect adult categories with a PIN.

To add a network folder, enter the server and path. For WebDAV use an https:// address. For SFTP use sftp://, test the connection and check the server fingerprint with its administrator. Plain FTP and HTTP do not encrypt your data. For a USB drive, open On device and choose a folder on the drive. Search inside subfolders or measure SMB read speed.

Use View to switch between a list and a grid, filter files or sort them. On TV, press Right from the list or the last tile in a row to reach the controls. From a folder, Right first reaches the favourite star. Press Down to return. Use Photos to start or resume a slideshow. In Google Photos on TV, follow the QR link and find your album in the picker to select pictures. Choose a photo frame folder and start it from Home. It shuffles by default. Set its order independently of regular slideshows. Each mode remembers its own position. For videos in a slideshow, choose whether to play their sound. Background music pauses during clips.

In Photos and slideshow, choose whether folders open at the top or at the last photo. Override this for one folder under View. Slideshow progress is saved separately. Sorting by date taken reads the picture metadata first and uses the file modification time if no date is available. Turn on the date and location captions to show the time and the place name or GPS coordinates stored in the image.

Adjust playback speed, audio and subtitle timing and seek steps. You can cancel the next episode countdown. In a series folder, use the View menu to mark all episodes as watched. On Home, rearrange sections and adjust card size, labels and text. On TV you can also hide the clock. To jump to a time in a video, enter the time and press Down on TV to focus Go. To mute menu and file navigation, turn off Navigation sounds under Settings → General. Full-screen viewing stays silent during navigation.

If you restored the wrong settings, use the undo option after restoring. When reporting a problem, you can export diagnostic information. Cloud backups use twinbox.yukh.net. Existing codes work until they expire.

## Development scope

To keep Twinbox lightweight, the feature set is fixed. Development is
limited to fixing bugs in existing features.

[Report a bug on GitHub](https://github.com/yukh975/twinbox/issues/new?template=bug_report.yml).

## Install

[**Download APK · 26.12.28.153**](https://github.com/yukh975/twinbox/releases/download/v26.12.28.153/Twinbox-26.12.28.153.apk)

Install without joining the test. Google Play signed this universal APK. For manual updates, download a newer APK from GitHub. Installing an APK alone does not enroll you in the Google Play test. To help test on Google Play, follow the steps below.

Twinbox is in [closed testing on Google Play](https://twinbox.yukh.net/#alpha).
Join the test and use the same Google account on your Android phone or Android TV
to install and update the app (`net.yukh.twinbox`).

## Build from source

Use OpenJDK 17, Android SDK Platform 36 and Build Tools 35.0.0.
To build a local debug APK with the Google Play configuration, run

```sh
./gradlew :app:assembleDebug -PplayBuild=true -PappBuildDate=26.12.28 -PappBuildNumber=153
```

For a separate F-Droid build, see the [build instructions](docs/fdroid/build.md).

## Verify the signing certificate

To check the APK signature, run this command with Android SDK Build Tools. Compare the signer certificate SHA-256 digest with the value below. The separate .sha256 file on GitHub checks the file itself.

`apksigner verify --print-certs Twinbox-26.12.28.153.apk`

`aa2198c99f684577363c2c3698e954e7e098e22ff26fed19089c3ef56c1540bf`

Local debug builds use a different key and cannot update an installation from Google Play.

## Our projects

- [TermiPort](https://termiport.com/?lang=en)
- [3X-UI Manager](https://yukh.net/3x-ui-manager/)
- [Currency Converter](https://f-droid.org/packages/net.yukh.currency/)
- [3X-UI manual](https://github.com/yukh975/3X-UI-Manual)
- [netadm.pro](https://netadm.pro)

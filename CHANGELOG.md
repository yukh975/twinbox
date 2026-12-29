# Twinbox release notes

**English** · [Русский](CHANGELOG.ru.md) · [简体中文](CHANGELOG.zh.md)

[README](README.md)

## 26.12.28.153 — Photo frame on Home, TV guide reminders and navigation sounds

- Choose a photo frame folder to show the Photo frame tile on Home. Start its slideshow with one tap or a press of OK, even with automatic playback off. Move or hide the tile in Home settings.
- The photo frame and regular slideshows now remember their order and position separately, even in the same folder. The frame shuffles photos by default. Regular slideshows start in sequence unless you chose a different order. Cloud backups now use twinbox.yukh.net. Existing codes remain valid until they expire.
- Jump to a time in a video, search inside subfolders and measure SMB read speed. Include clips in slideshows with optional sound. Background music pauses during clips. Set reminders in the TV guide and protect adult IPTV categories with a PIN.
- The TV guide highlights programmes with reminders and a bell icon. Open the channel from the reminder, which stays available until you dismiss it or the programme ends. On TV, press Down after entering a time to hide the keyboard and focus Go. Navigation sounds play in menus and file lists only, never during playback or slideshows. PIN setup and unlocking adult categories are faster.
- In General settings, you can turn off TV navigation sounds. The volume is lower than in the first test, and clicks play at their original rate. Fast scrolling skips late clicks without slowing down focus movement.

## 26.12.28.146 — Photo folders, new media sources and a customizable home screen

- Customize home cards and text size. Adjust playback speed, audio and subtitle timing and seek steps. Cancel autoplay during the next episode countdown. Browse folders with previews and filters, including USB and WebDAV, FTP and SFTP sources. Finished series folders are marked as watched. Resume slideshows, search the TV guide and watch catch-up TV where supported. Choose how many videos to resume, export diagnostics and roll back settings after a restore.
- Home card size and descriptions now also apply to favorite folders, favorite channels and recently watched channels. Reorder these rows and Continue watching independently of the main menu. On TV, vertical navigation follows your order and skips hidden or empty rows. You can now hide the clock in Home screen sections. In SMB, View and Photos are spaced apart. Folders default to list view and remember your selection.
- What’s new and Version history now include builds 142–144 offline. In SMB, View controls the grid, filters and sorting. Photos opens photo actions and slideshows. Folders with photos inherit the global grid and sorting settings separately. Sort by date taken using EXIF, with file modification time as a fallback. On TV, press Right from a list item or the last tile in a row to reach View, then Down to return. Google Photos now explains how to search by album name and select multiple items.
- Choose whether photo folders reopen at the last photo or always start at the top. Set the default in Photos and slideshow and override it for individual folders in View. Slideshow progress is saved separately. On TV, press Right from a folder to reach the favorite star, then View and Photos. Press Down to return to that folder. Improved video previews in the SMB grid, including for dark opening scenes.
- Photo folders now respect Always start at the top when opened from Home or Favorites and when returning from a photo. When sorting by date taken, the list and grid show progress while reading dates, then open in capture order. Smaller captions near the bottom show the date and time without a background. If location is enabled, captions show the place name or GPS coordinates stored in the photo.

## 26.12.27.141 — Google Photos, update alerts and version history

- On TV, browse your Google Photos selection in a grid, sort photos, start a slideshow or play videos in sequence. Twinbox checks access after wake-up and avoids reopening the keyboard. On phones, sorting uses capture dates when available. Older videos start without loading subtitle fonts.
- Read what’s new, version history and the privacy policy in Twinbox. Check for updates manually, see the last successful check and choose how often to check. Twinbox retries when the connection returns. A pulsing green About icon marks a new version. Open Google Play or use the fallback link or TV QR code. See the installed version on Home, copy device and version details or scan the website QR code.
- In About, long-press Check for updates to choose which releases this device checks for. A short press checks for updates as usual. The INTERNAL label appears when internal notifications are enabled. We removed the build type and signing key from About and made the Close button under QR codes smaller and centered.
- In About, the installed version and the INTERNAL label now stay together above the scrolling list, even when an update is available and the Google Play button takes focus.

## 26.12.26.137 — Photos, folder playback and TV navigation

- Browse SMB photos in a grid or list, zoom, rotate and create albums. Slideshows support music, transitions, a timer and photo frame mode. Reset individual settings sections. In SMB video, press OK twice to pause. Added built-in playback for AVI, RM, RAM, WMV and MPG/MPEG.
- Open photos and videos from your gallery or choose a folder on your device, even if its files are missing from the gallery. Use the same photo viewer, slideshows and video controls as for SMB. Removing a selection from Twinbox keeps the original files.
- Long-press a folder to start a slideshow with subfolders. Choose sequential or random order at startup or during playback without losing the current photo. Fixed stale thumbnails and navigation after deleting a folder. SMB, favorites and device folders now remember where you navigated back to, including the root.
- Long-press a folder and choose Play all to watch its videos, optionally including subfolders. Switch order or repeat during playback. These video options apply only to the current session. Slideshows also support changing repeat while paused. Switching order keeps track of videos and photos already shown. Favorites and direct access now remember their folders independently.
- Home and Settings now use matching cards with clearer labels and better remote navigation. Going back restores the selected card and scroll position. Settings are grouped into six sections. In Video player, choose when skipping ahead or opening the next file marks a video as watched. The default is one minute before the end. WMV and ASF playback starts faster.
- On TV, pressing Down from channel search now takes you to All channels, even after scrolling to the last category. Pressing Up from Refresh returns to the last category. When playing files, each press of Up or Down in a sequence adds five minutes to the seek in that direction. Left and Right are unchanged.
- On phones, double-tap the video to exit SMB or IPTV playback even when the controls are visible. Double-tap to close a photo or slideshow, including a zoomed photo or a paused slideshow. Pinch with two fingers to zoom.
- On Android TV, pausing a slideshow now allows the system screensaver to start. Resuming the show keeps the screen awake. Twinbox restores focus and the text cursor after the screensaver. On supported phones, open On this device to select a cloud source such as Google Photos in Android settings. Improved playback of selected files with missing names or sizes.
- On Android TV, open On this device → Google Photos. Scan the QR code with your phone, check that the codes match and choose photos and videos from your account. You can view them individually or start a slideshow. Access ends when you disconnect or the session expires. During testing, only accounts on the Google OAuth test list can sign in. On the bottom row of the home menu, press ↓ once to reach the first available row of shortcuts.
- You can hide the current video with × without losing your playback position. The next unfinished video can still appear here. Press → to select × and ← to return to the card. From either control, ↓ selects the first card on the left in the next available row, even if you scrolled it earlier.
- On Android TV, press ↑ from the Continue watching card or its × button to return to the main menu item you came from. This also works after visiting Favorites and returning to the card.

## 26.12.21.125 — Playback controls, seeking and skipping credits

- Playback controls now use the timeout from Settings when you start playback, switch channels or open the controls manually. On TV, move focus to the bottom buttons to keep them visible. When playing files, Up and Down now seek by 5, 10, 15, 30 or 60 minutes with repeated presses. Left and Right still start at 10 seconds.
- When you fast-forward or skip to the next episode with 10 seconds or less left in an SMB video, Twinbox marks the current video as watched and removes it from Continue watching.

## 26.12.20.123 — IPTV category settings and SMB controls

- You can hide or show adult categories from your playlist again in Settings → IPTV. The channel list updates without downloading the playlist again.
- When you open an SMB file, the controls hide after the timeout set in Settings, even if stream information was already enabled.

## 26.12.18.122 — Settings navigation and playback information

- Use the new Back button to return from a settings section.
- Stream information stays on screen until you turn it off. The information button is highlighted when diagnostics are on. The sleep timer has a distinct icon.
- On phones, the buffering indicator now appears in the centre of the video.

## 26.12.16.121 — Google Play testing for phones and Android TV

- Twinbox now receives updates through Google Play in the closed test. We also updated the app icon and splash screen.
- On Android TV, open About and scan the QR code to read the privacy policy on your phone.

## 26.12.15.119 — IPTV startup and SMB previews

- Full HD and 4K IPTV channels normally start when half the selected buffer is ready. SD and HD keep their quick start. A single compact indicator shows startup progress and warns below 10% during playback without pausing the channel.
- Pause live TV to build up the buffer. Playback keeps downloading new segments. During long pauses Twinbox can move the pause point forward if older segments expire.
- Continue watching keeps the SMB preview when the player saves the position again on exit.
- On phones, all video sources open in landscape with system bars hidden. Swipe from the edge to reveal them. Tap the video for controls, including live pause and the ⓘ stream info button. Resolution, codec and buffered time appear below the title when available. The channel logo, title, description and stream details share one dark panel. The top buttons are farther apart, and Back closes the video view mode or sleep timer menu without changing settings.

## 26.12.15.118 — IPTV buffering, focus and Continue watching

- Twinbox can use the full available HLS window for 45- and 60-second buffers without waiting for it to fill before playback. Stream details show the actual buffered time.
- Returning from a screen or the player restores focus to the item you opened.
- Continue watching shows one unfinished SMB video with its folder, position and a cached frame when available. Starting a file clears the card and preview. Other saved positions remain available in SMB.

## 26.12.14.117 — Playback, home screen and storage controls

- Start on a chosen screen or play the last eligible IPTV channel. Hide unused sections, return to the previous channel and set a sleep timer.
- Set reconnection attempts, separate playlist and guide refresh intervals, and a guide time offset. Show stream details and buffered seconds during playback.
- Resume up to ten unfinished SMB videos from Home. Sort folders and files by name, modification date or size and choose how to reopen files.
- Choose a preferred audio language, subtitle size and color, controls timeout and exit confirmation.
- Check free space and clear TV guide data, channel logos, SMB metadata or viewing history separately.

## 26.12.11.116 — Stable audio-track button position

- File-player controls have fixed widths and reserved caption space. Switching audio languages no longer moves the audio button sideways.
- The Russian video scaling label is shortened to a single word meaning Scale.

## 26.12.11.115 — Consistent SMB player controls and manual subtitles

- File playback controls use matching icon buttons in a single row. On narrow screens, the row scrolls horizontally instead of wrapping.
- When a file contains multiple audio tracks, use the audio button next to subtitles to cycle through them. The caption shows the selected track.
- Subtitles are off whenever a video is opened. Use the subtitle button to cycle through available tracks and turn them off again.

## 26.12.11.114 — More reliable buffering for HD and 4K IPTV

- The IPTV buffer now adapts to available application memory instead of stopping at a fixed 16–32 MiB limit. High-bitrate channels can accumulate a larger reserve while playback still starts with a small initial buffer.
- For live HLS streams, the reserve takes the available playlist window into account and leaves a safety margin before expiring segments. The selected duration remains a target limited by stream availability and device memory.

## 26.12.11.113 — Live IPTV startup and player favorites

- HLS channels start at the live position recommended by the stream. Selecting a large buffer no longer forces playback into older segments.
- Add or remove the current IPTV channel from favorites directly in the player: use the button on TV or the star on a phone.

## 26.12.11.112 — Faster IPTV startup

- IPTV starts with a small initial buffer instead of waiting for the entire selected reserve. After an interruption, playback resumes after buffering up to five seconds.
- The forward buffer respects memory targets of 16 MiB on low-memory devices and 32 MiB on other devices. Adaptive IPTV streams use measured bandwidth across channel switches instead of assuming a 100 Mbit/s connection.

## 26.12.11.111 — Focus and SMB folder restoration

- The update screen focuses Download and update when opened and when returning to it.
- Moving down from About on the home screen selects the leftmost card in the first available favorites or recent channels row.
- SMB remembers the last folder separately for each share. Returning through parent folders no longer overwrites the saved location.

## 26.12.9.110 — Hide adult IPTV categories

- Enable Hide adult categories in Settings → IPTV to hide adult groups from the channel list and player. The option is off by default and can be changed without reloading playlists.

## 26.12.9.109 — New Android package ID

- Android installs Twinbox as a separate app under `net.yukh.twinbox`. To keep your settings, create an encrypted backup in the old app, install the new APK manually, then restore the backup in the new app.

## 26.12.9.108 — DLNA, direct links and RTSP

- The DLNA / UPnP screen discovers media servers on the local network. Browse folders and play audio or video, or enter a server's description URL manually.
- Open link plays direct HTTP and HTTPS media links, including HLS, and RTSP streams over TCP. RTSP disconnects on pause and reconnects to the live stream when you resume.
- Network playback uses memory buffers. DLNA listings are loaded one page at a time, and media is streamed without a temporary copy on disk.

## 26.12.9.106 — Backup codes on phones and IPTV standby

- After creating a cloud backup on an Android phone, tap Copy code to put all 16 digits on the clipboard without spaces. During entry, the field displays four groups of four digits.
- On Android TV, live IPTV stops when Android turns off the screen or Twinbox goes into the background. Open the channel again to resume watching.
- Cloud backups expire 14 days after creation. Restoring a backup does not extend its lifetime.

## 26.12.9.105 — Shared video scaling and backup restore fixes

- Choose Fit, Stretch or Original size during playback or in Settings. The mode is saved and applies to both IPTV and SMB. Fit keeps the whole frame visible and leaves a safe margin on TVs that crop the edges.
- Recovery codes are visible as you enter them. After a backup is checked, the remote focuses Replace settings. Directional navigation in playlist, guide URL and SMB server forms leads to the main action.

## 26.12.9.104 — Menus for smaller TVs and recently watched channels

- Twinbox menus adapt to the available TV screen width. Percentage-based margins keep controls away from the edges, and buttons and remote hints wrap when space is tight.
- The home screen shows up to ten recently watched IPTV channels below favorites, newest first. Adult channels are excluded.

## 26.12.8.103 — Cleaner home screen

- Removed the Last watched line from the home screen. Recently watched channels are still available in IPTV → Recent.

## 26.12.8.102 — SMB buffer selection and text wrapping on phones

- Choose the SMB file buffer from a list, just as for IPTV. The two buffer settings are saved separately.
- Long settings headings, labels and titles wrap on narrow phones. The TV guide shows the full title of the selected programme below the grid.

## 26.12.8.101 — Interface languages, About and project links

- Twinbox is available in English, Russian and Simplified Chinese. Choose a language in Settings or follow the device language, with English for other locales.
- Open About from the home screen to see the installed version, check for updates, and manage automatic update checks.
- Our projects links to TermiPort, Currency Converter, 3X-UI Manager, the 3X-UI manual and netadm.pro. On devices without a browser, scan the QR code with a phone.

## 26.12.7.100 — Links to our projects

- Settings now links to TermiPort and Currency Converter below About. If the device has no browser, scan the QR code with a phone.

## 26.12.7.99 — Fixed SMB form on phones

- Domain and username now have separate, full-width fields. The username label stays on one line, and buttons wrap when space is limited.

## 26.12.7.98 — Encrypted settings backup and restore

- Save an encrypted backup to the cloud or a local file from Settings.
- Enter the 16-digit code on another device and review the backup before replacing IPTV, SMB credentials, favorites, preferences and playback history.
- Cloud backups expire after 90 days and can be deleted by code. Each IP can attempt up to five uploads per rolling hour.

## 26.12.6.95 — Faster TV guide, SMB playback and remote controls

- Open the cached guide at startup and refresh it in the background without storing the full XMLTV feed.
- Wait for Wi-Fi, adjust IPTV buffering, import a playlist URL from a file and see favorite channels first in the guide.
- Browse cached SMB video details, mark files and folders as watched, resume playback or start over, and switch episodes from the player.
- Press the arrows repeatedly for larger skips and preview the destination on the timeline.
- Use smaller buttons and jump to the primary action from the last field in a form.

## 26.11.6.80 — saved guide stays on screen while a new one downloads

- The guide already stored on the TV is shown at once. A fresh provider file still downloads at launch and replaces it when ready. That file is large, so the download takes minutes.

## 26.11.6.79 — refresh status stays in its section

- “Updating playlists” at launch is shown on IPTV. The TV guide only shows the programme status: updating the guide, or that it is not loaded yet.
- IPTV has no button to add a playlist. Playlists are added in Settings. Refresh downloads playlists and the guide again.
- SMB/CIFS has no button to add a server. Servers are added in Settings.

## 26.11.6.78 — IPTV opens on favorites

- Opening IPTV from the main menu shows Favorites, not the group that was open last time.

## 26.11.5.77 — TV guide grid

- The TV guide is a grid: channels on the left, time across the top, each programme sized by its slot. A channel row stays one line tall. The selected programme is a single line at the bottom. OK plays the channel.
- The app opens on the main menu.
- The television section is named IPTV.

## 26.11.5.76 — update goes through the system installer

- An update is installed by the system installer again. The Downloads screen on this TV is a stub and reported that no app supports the action.
- A newer build is checked whenever the app comes back on screen, not only after a full quit.

## 26.11.5.75 — guide link comes from the playlist

- The guide URL is read from a playlist that is already added and stored in the guide setting. The playlist does not need to be added again.
- Several comma-separated addresses in the playlist header are no longer cut at the first comma.
- While the playlist is refreshing, the screen says the update is in progress instead of saying there are no channels. Channels already saved stay on screen.

## 26.11.5.74 — playlists and the guide refresh; APK install without the harmful-app warning

- Launch downloads playlists and the TV guide again.
- Settings → Refresh playlists and guide shows progress, then the time or the error.
- TV guide columns are labeled by time: “now”, then the start time of the next programme. Left and right move along that channel’s evening.
- The APK no longer requests permission to install other apps. Play Protect used that permission to call the file harmful when it was installed from disk.
- The in-app updater saves the file to Downloads. Installation then goes through the normal file install.

## 26.11.5.72 — TV guide, launch into favorites

- Launch opens favorite channels, not the last section.
- New “TV guide” tile: per channel, what’s on now and what’s next, with start and end times. OK plays the selected channel. The channel list in Television stays as it was.
- The playlist URL field stays on screen while the keyboard is open.
- The home tile “Шара” is now “SMB/CIFS”. The caption separates servers from favorite folders: “1 server · 3 favorite folders”.
- A long OK press is shown as OK plus a small hold mark, not the word “long”.

## 26.10.30.71 — phone player, Kodi-style

- OSD: title/EPG and back on top; only the controls you need at the bottom.
- Live TV: CH±, channel list, swipe left/right, long-press for the list.
- Files: scrubber, play/pause, ±10/30 s, stop.
- Tap toggles OSD, double-tap exits. TV remote UI unchanged.

## 26.10.30.70 — phone clipboard paste, quieter Play Protect

- “Paste from clipboard” uses the system clipboard (Compose often returned empty on phones) and fills the URL field.
- Dropped silent-update and “draw over other apps” permissions so sideload installs are less likely to be flagged as malware.

## 26.10.29.69 — player touch gestures on phone

- Single tap shows OSD/menu (same as OK on the remote).
- Double tap exits playback.

## 26.10.29.68 — phone: readable TV categories

- On phone, channel groups are full-width chips above the list.
- Compact headers and rows; long-press favorites a channel.
- SMB/network screens use safe insets so controls stay on-screen.

## 26.10.29.67 — phone and tablet, update prompt on launch

- The home screen fits a phone and a foldable: tiles share the width and wrap, so Settings stays visible.
- On a phone the orientation is free, padding is tighter, and remote hints are hidden. TV stays landscape.
- When GitHub has a newer build, launch opens the update screen.


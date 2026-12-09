# Build Twinbox for F-Droid

Use OpenJDK 17, Android SDK 35 and Android Build Tools 35.0.0.
The build recipe is in [net.yukh.twinbox.yml](net.yukh.twinbox.yml).

```sh
git checkout v26.12.9.109-fdroid
./gradlew :app:assembleRelease -PfdroidBuild=true \
  -PappBuildDate=26.12.9 -PappBuildNumber=109
```

The unsigned APK is `app/build/outputs/apk/release/twinbox-26.12.9.109.apk`.
Its package is `net.yukh.twinbox` and its version code is `351096333`.
The F-Droid variant receives updates from the catalogue and can be installed
on Android TV and Android phones.

The new package is installed separately from older Twinbox releases.
Android updates require a matching signing certificate. An APK signed with
the F-Droid key requires a fresh installation on a device that currently
uses the Twinbox distribution key. Export an encrypted settings backup in
Twinbox before switching installation sources, then restore it in the new
installation.

The optional cloud backup is implemented by the free Go service in
[`server/backup`](../../server/backup/). The Android app encrypts backups
before uploading them. Encrypted local backups work without that service.

# Build Twinbox for F-Droid

Use OpenJDK 17, Android SDK 35 and Android Build Tools 35.0.0.
The build recipe is in [net.yukh.shara.yml](net.yukh.shara.yml).

```sh
git checkout v26.12.9.108-fdroid
./gradlew :app:assembleRelease -PfdroidBuild=true \
  -PappBuildDate=26.12.9 -PappBuildNumber=108
```

The unsigned APK is `app/build/outputs/apk/release/twinbox-26.12.9.108.apk`.
Its package is `net.yukh.shara` and its version code is `351096332`.
The F-Droid variant receives updates from the catalogue and can be installed
on Android TV and Android phones.

Android updates require a matching signing certificate. An APK signed with
the F-Droid key requires a fresh installation on a device that currently
uses the Twinbox distribution key. Export an encrypted settings backup in
Twinbox before switching installation sources, then restore it in the new
installation.

The optional cloud backup is implemented by the free Go service in
[`server/backup`](../../server/backup/). The Android app encrypts backups
before uploading them. Encrypted local backups work without that service.

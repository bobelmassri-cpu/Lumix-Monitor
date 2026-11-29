# Lumix Monitor — Panasonic DC-S5 firmware 2.7 integration status

## Implemented in this source package

- Adds a GENA callback HTTP listener on TCP port 49153 for camera `NOTIFY` events.
- Adds the camera UPnP device-description probe and an S5 access-control request loop that polls `ok_under_research` responses.
- Adds `SUBSCRIBE` and `UNSUBSCRIBE` for `/Server0/CMS_event`.
- Serializes the app's `cam.cgi` operations through one request lock.
- Uses a guarded connection order: request control, confirm playback state, subscribe to events, query camera information, stop any stale stream, issue at most one `recmode` command when required, verify `rec`, then start the UDP stream.
- Removes automatic repeated mode switching and automatic `startstream` retries after a UDP timeout.
- Adds a Disconnect action and closes the event callback / subscription during cleanup.

## What has not been verified

This package has **not** been built successfully in this environment: Gradle 9.3.1 is not cached and the environment cannot resolve `services.gradle.org`. It has also not been run against the project's protocol emulator or a physical S5. Therefore this is an implementation candidate, not a verified working APK.

The independent protocol reference describes a real-camera-tested DC-S5 profile on firmware 2.03 and explicitly warns that its reverse-engineered protocol may change with firmware updates. It does not establish firmware 2.7 compatibility. Reference: https://github.com/sapoepsilon/lumix-remote.

## Critical safety gate

Do not install this package on the camera yet. First build it in GitHub Actions, review the build result, and test against a protocol emulator. Only then should a controlled test on the S5 firmware 2.7 be considered. If the camera refuses access, the app now stops instead of repeatedly toggling modes or restarting the stream.

## Manual connection expectation

1. Close LUMIX Sync on the phone so it is not holding the camera session.
2. Put the camera in its Wi-Fi Remote Shooting & View mode and leave it in playback/standby.
3. Connect the phone to the camera Wi-Fi, return to the app, and tap Connect.
4. If connection setup fails, disconnect and return to LUMIX Sync; do not repeatedly retry.

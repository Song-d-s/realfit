# REALFIT status

**0.1.0-dev · release pending physical validation**

- Implemented Kotlin/Compose dashboard, Room journal, daily Health Connect aggregates, BLE heart rate and RR processing, experimental S200 client, foreground workouts, GPS and local history with levels and traces.
- Local verification passed with JDK 17 and Android SDK 36. Debug APK assembled and signature verified. Ten JVM tests passed. Android Lint reported zero errors and ten dependency version notices.
- Android 16 AOSP x86_64 emulator passed installation, cold launch, step permission request, empty aggregate display, timed Cardio save and history persistence across APK update. The devices screen opened. No live measurements were injected.
- Pending Pixel 9a real steps, GPS accuracy, locked-screen endurance, H6M notifications/reconnect, S200 authentication and final records, traces from actual sensors, battery review and production signing.
- See [hardware plan](docs/HARDWARE.md), [roadmap](ROADMAP.md) and [CI](https://github.com/saftman/realfit/actions). Do not tag v0.1.0 until the acceptance gates pass.

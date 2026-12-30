# NetPulse - Android Network Scanner & Diagnostics App

**NetPulse v5.5.0** is an all-in-one **Android network scanner and diagnostics app** built with **Kotlin, Jetpack Compose and Material 3**. Discover devices on your Wi-Fi/LAN, audit your router and network security, view IP cameras, and inspect TR-069/CWMP services — all from your Android phone.

> Keywords: Android network scanner, Wi-Fi analyzer, network diagnostics, device discovery, IP camera viewer, router audit, network tools, Kotlin, Jetpack Compose, Material 3.

## Features

- **Network monitoring & diagnostics** — inspect your local network and connection health
- **Device discovery** — find devices connected to your Wi-Fi/LAN
- **Wi-Fi & router audit** — review router/network configuration and security posture
- **IP camera viewer** — view IP cameras on your network
- **TR-069 inspector** — inspect TR-069/CWMP (router management) services
- **Security auditing** — identify potential network security issues on networks you own or manage
- Modern **Material 3** UI built with **Jetpack Compose**

## Tech Stack

| Item | Details |
|---|---|
| Platform | Android |
| Language | Kotlin |
| UI | Jetpack Compose, Material 3 |
| Package | `com.netpulse.scanner` |
| Version | 5.5.0 |
| Min SDK | 26 (Android 8.0) |
| Target SDK | 35 |

## Project Structure

The complete Android source code is in this repository. Clone the repository and open it in Android Studio. Main source lives under `app/src/main/java/com/netpulse/scanner`:

```text
app/src/main/java/com/netpulse/scanner/   # Kotlin source (package com.netpulse.scanner)
app/src/test/java/com/netpulse/scanner/   # Unit tests
README.md                                # Project readme
```

## Build Requirements

- Android Studio (latest stable recommended)
- JDK 17 or 21
- Android SDK 35
- Gradle 8.8

## How to Build & Run

1. Clone this repository: `git clone https://github.com/Indiafollow/netpulse.git`
2. Open the cloned `netpulse/` folder in Android Studio and let Gradle sync.
3. Connect an Android device (API 26+) or start an emulator.
4. Run the app from Android Studio, or build from the terminal:

```bash
gradle wrapper
./gradlew assembleDebug
./gradlew installDebug
```

## Safety Notice

NetPulse is a network diagnostics and security-auditing tool. **Only scan, audit, or inspect networks and devices that you own or have explicit permission to test.** Unauthorized scanning or access may violate local laws and network policies. This project is provided for educational and legitimate network-administration purposes.

<div align="center">

# 📡 NetPulse

### All-in-one Android Network Scanner & Diagnostics

**Discover devices, audit your Wi-Fi and router, view IP cameras, and diagnose your network — from your Android phone.**

[![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Android](https://img.shields.io/badge/Android-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com/)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Material 3](https://img.shields.io/badge/Material%203-757575?style=for-the-badge&logo=materialdesign&logoColor=white)](https://m3.material.io/)

![Version](https://img.shields.io/badge/version-v5.5.0-blue?style=flat-square)
![Min SDK](https://img.shields.io/badge/min%20SDK-26%20(Android%208.0)-brightgreen?style=flat-square)
![Target SDK](https://img.shields.io/badge/target%20SDK-35-brightgreen?style=flat-square)
![License](https://img.shields.io/badge/license-MIT-green?style=flat-square)
[![GitHub stars](https://img.shields.io/github/stars/Indiafollow/netpulse?style=flat-square)](https://github.com/Indiafollow/netpulse/stargazers)

[Features](#-features) • [Screenshots](#-screenshots) • [How to Use](#-how-to-use) • [Build](#-build-from-source) • [Roadmap](#-roadmap) • [Contributing](#-contributing)

</div>

---

**NetPulse v5.5.0** is a modern, open-source **Android network scanner and diagnostics app** built with **Kotlin, Jetpack Compose, and Material 3**. Scan your Wi-Fi/LAN, see every connected device, audit your router and network security, view IP cameras, inspect TR-069/CWMP services, and run everyday network tools — all in one clean app.

> **Keywords:** Android network scanner, Wi-Fi analyzer, network diagnostics, device discovery, IP camera viewer, router audit, network tools, Kotlin, Jetpack Compose, Material 3.

## ✨ Features

| | Feature | What it does |
|---|---|---|
| 📊 | **Dashboard & network scan** | At-a-glance view of your current network and connection health |
| 🔍 | **Device discovery** | Find phones, laptops, TVs, cameras, and other devices on your Wi-Fi/LAN |
| 📷 | **IP camera viewer** | View IP cameras connected to your network |
| 📶 | **Wi-Fi & router audit** | Review router/network configuration and security posture |
| 🛠️ | **Network tools** | Handy diagnostics tools for everyday troubleshooting |
| 🔧 | **TR-069 inspector** | Inspect TR-069/CWMP (router management) services |
| 🛡️ | **Security auditing** | Spot potential network security issues on networks you own or manage |
| 🎨 | **Modern Material 3 UI** | Clean, fast interface built entirely with Jetpack Compose |

## 📸 Screenshots

> Rendered directly from the compiled **NetPulse v5.5.0** Jetpack Compose UI (`1081×2401`) using anonymized demo data (`192.0.2.x`, `DemoFiber-5G`) — no design mockups and no personal network data.

| Overview / Dashboard | Devices | Device Detail |
| :---: | :---: | :---: |
| <img src="docs/screenshots/01-overview.png" width="240" alt="Overview Dashboard" /> | <img src="docs/screenshots/02-devices.png" width="240" alt="Devices Discovery" /> | <img src="docs/screenshots/03-device-detail.png" width="240" alt="Device Detail" /> |

| Cameras / IP Camera Viewer | Wi-Fi Security Audit | Router Audit |
| :---: | :---: | :---: |
| <img src="docs/screenshots/04-cameras.png" width="240" alt="IP Camera Viewer" /> | <img src="docs/screenshots/05-wifi-audit.png" width="240" alt="Wi-Fi Security Audit" /> | <img src="docs/screenshots/06-router-audit.png" width="240" alt="Router Audit" /> |

| Tools (Pro Mode) | Traffic Monitor | Networks Hub |
| :---: | :---: | :---: |
| <img src="docs/screenshots/07-tools.png" width="240" alt="Network Tools" /> | <img src="docs/screenshots/08-traffic-monitor.png" width="240" alt="Traffic Monitor" /> | <img src="docs/screenshots/09-networks.png" width="240" alt="Networks Hub" /> |

## 🚀 How to Use

### 1. Install / build the app

NetPulse is currently distributed as source. Clone this repository and build it with Android Studio (see [Build from Source](#-build-from-source)), then install it on an Android device running **Android 8.0 (API 26) or newer**.

### 2. Connect to your network

- Join the Wi-Fi network you want to inspect.
- Open NetPulse and grant any permissions the app requests (needed to read Wi-Fi/network information).
- Use NetPulse only on networks you own or have explicit permission to test.

### 3. Run your first scan (Dashboard)

1. Open the **Dashboard**.
2. Start a network scan and wait for it to finish.
3. Review the summary of your network and connection health.

### 4. Discover devices

1. Open **Device Discovery / Devices**.
2. Run a scan to list devices connected to your Wi-Fi/LAN.
3. Tap a device to see its details and check whether you recognize it. Unknown devices are a good reason to review your router settings and Wi-Fi password.

### 5. View an IP camera

1. Open the **IP Camera Viewer**.
2. Select a camera discovered on your network (or add your camera as prompted in the app).
3. View the camera feed. Only view cameras you own or are authorized to access.

### 6. Audit your Wi-Fi and router

1. Open **Wi-Fi Audit**.
2. Review the reported router/network configuration and security findings.
3. Fix weak settings in your router admin panel (for example, outdated security modes or default credentials), then re-run the audit to confirm.

### 7. Use the tools

Open **Tools** for everyday network diagnostics and troubleshooting, and use the **TR-069 inspector** if you need to check TR-069/CWMP router-management services on your own equipment.

### 8. Stay safe and legal

> ⚠️ **Safety notice:** NetPulse is a network diagnostics and security-auditing tool. **Only scan, audit, or inspect networks and devices that you own or have explicit permission to test.** Unauthorized scanning or access may violate local laws and network policies. This project is provided for legitimate diagnostics and education.

## 🧰 Tech Stack

| Item | Details |
|---|---|
| Platform | Android |
| Language | Kotlin |
| UI | Jetpack Compose, Material 3 |
| Package | `com.netpulse.scanner` |
| Version | 5.5.0 |
| Min SDK | 26 (Android 8.0) |
| Target SDK | 35 |
| Build | Gradle 8.8, JDK 17 or 21 |

## 🔨 Build from Source

### Requirements

- Android Studio (latest stable recommended)
- JDK 17 or 21
- Android SDK 35
- Gradle 8.8 (wrapper included — no global Gradle install required)

### Steps

1. Clone this repository:

   ```bash
   git clone https://github.com/Indiafollow/netpulse.git
   cd netpulse
   ```

2. Open the `netpulse/` folder in Android Studio and let Gradle sync.
3. Connect an Android device (API 26+) or start an emulator.
4. Run the app from Android Studio, or build directly from the terminal using the included Gradle wrapper:

   ```bash
   # Linux / macOS
   ./gradlew assembleDebug
   ./gradlew installDebug

   # Windows
   gradlew.bat assembleDebug
   gradlew.bat installDebug
   ```

   To run unit tests:

   ```bash
   ./gradlew testReleaseUnitTest
   ```

## 📁 Project Structure

```text
netpulse/
├── .github/workflows/android-ci.yml          # GitHub Actions Android CI workflow
├── app/
│   └── src/
│       ├── main/java/com/netpulse/scanner/   # Kotlin source (package com.netpulse.scanner)
│       └── test/java/com/netpulse/scanner/   # Unit tests
├── docs/screenshots/                         # App UI screenshots
├── gradle/wrapper/                           # Gradle 8.8 wrapper JAR & config
├── gradlew / gradlew.bat                     # Gradle wrapper scripts
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── LICENSE
└── README.md
```

## 🗺️ Roadmap

- [ ] Real device screenshots and demo video
- [ ] Play Store / release APK distribution
- [ ] More network tools and exportable scan reports
- [ ] Improved device identification
- [ ] Localization

Suggestions are welcome — open an [issue](https://github.com/Indiafollow/netpulse/issues).

## 🤝 Contributing

Contributions, bug reports, and feature requests are welcome!

1. Fork this repository.
2. Create a feature branch: `git checkout -b feature/my-feature`
3. Commit your changes: `git commit -m "Add my feature"`
4. Push the branch: `git push origin feature/my-feature`
5. Open a Pull Request.

Please keep changes focused, test on a real device or emulator where possible, and describe what you changed and why.

If NetPulse helps you, consider giving the repo a ⭐ — it helps others discover the project.

## 👤 Author

**Manveer Baghel** ([@Indiafollow](https://github.com/Indiafollow)) — Founder of SMMView

- 🌐 Website: [https://smmview.in](https://smmview.in)
- 📷 Instagram: [@smmview.in_](https://www.instagram.com/smmview.in_)

## 📄 License

This project is licensed under the **MIT License** — see the [LICENSE](LICENSE) file for details.

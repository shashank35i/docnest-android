<div align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp" alt="DocNest" width="120" />

  <h1>DocNest</h1>

  <p>Secure, local-first document vault with scanning, OCR, reminders, and QR-based sharing with password and timer controls.</p>

  <p>
    <img src="https://img.shields.io/badge/Platform-Android-1f8f5f" alt="Platform" />
    <img src="https://img.shields.io/badge/Backend-None%20(Local--first)-4f5b93" alt="Backend" />
    <img src="https://img.shields.io/badge/Database-On--Device-0b74de" alt="Database" />
    <img src="https://img.shields.io/badge/Sharing-QR%20%2B%20Timer-2d2d2d" alt="Sharing" />
    <img src="https://img.shields.io/badge/Status-Active-0aa06e" alt="Status" />
    <img src="https://img.shields.io/badge/License-Not%20Specified-1F6FEB" alt="License" />
  </p>

  <p><strong>Built by DocNest</strong></p>
</div>

---

## Overview

DocNest is a production-ready document vault focused on privacy and offline-first workflows. It delivers camera scanning, OCR extraction, categorization, and reminders for expiring documents while supporting QR-based sharing with time limits, password protection, and permission controls. Security features include PIN/biometric, auto-lock, encryption options, and screenshot restriction on sensitive screens.

---

## Table of Contents

- [Why It Matters](#why-it-matters)
- [Key Features](#key-features)
- [Roles and Permissions](#roles-and-permissions)
- [Architecture](#architecture)
- [Tech Stack](#tech-stack)
- [Project Structure](#project-structure)
- [Backend API Structure](#backend-api-structure)
- [Getting Started](#getting-started)
- [Environment Variables](#environment-variables)
- [Run, Build, Test](#run-build-test)
- [Configuration](#configuration)
- [Deployment](#deployment)
- [Monitoring and Logging](#monitoring-and-logging)
- [Security Notes](#security-notes)
- [Troubleshooting](#troubleshooting)
- [License](#license)

---

## Why It Matters

- Sensitive documents should be stored locally with strong access controls.
- Expiry tracking and reminders prevent missed renewals and warranties.
- Sharing needs to be time-bound, permissioned, and auditable.

---

## Key Features

| Capability | Description |
| --- | --- |
| Secure vault | Local-first storage for documents and media. |
| Capture & import | Scan with camera, import PDFs and images. |
| OCR workflows | Scan, edit, and review extracted text. |
| Reminders | Expiry, warranty, and bill reminders with filters. |
| Sharing | QR-based sharing with timer, password, and permissions. |
| Protection | PIN/biometric, auto-lock, encryption options, screenshot restriction. |

---

## Roles and Permissions

- **Owner**: full access to vault, OCR, reminders, and sharing.
- **Recipient**: time-limited access via QR link, optionally password-protected and permission-scoped.

---

## Architecture

```mermaid
flowchart LR
  U[User] --> AND[Android App\nDocNest]
  AND --> FS[(Local File Storage)]
  AND --> META[(Local Metadata)]
  AND --> OCR[On-device OCR]
  AND --> SHARE[QR Share Flow]
  SHARE --> RCV[Recipient Device]
  AND --> SEC[Security Layer\nPIN/Biometric/FLAG_SECURE]
```

---

## Tech Stack

- Mobile: Android (Kotlin), Gradle
- UI: Material 3, XML layouts
- Storage: Local files + metadata
- QR: CameraX + QR scanner
- OCR: On-device text extraction

---

## Project Structure

```text
.
|-- app/                          # Android client (Gradle)
|   |-- src/main/
|   |   |-- AndroidManifest.xml
|   |   |-- java/com/docnest/app/
|   |   |-- res/
|-- gradle/
|-- build.gradle.kts
|-- settings.gradle.kts
|-- README.md
```

---

## Backend API Structure

```text
N/A (no server backend in this repository)
```

---

## Getting Started

### Prerequisites

- Android Studio (recent stable)
- JDK 17

---

### Android Setup

```bash
git clone <REPO_URL>
cd securevault
```

Open in Android Studio and let Gradle sync.

---

## Environment Variables

None required for local-first operation.

---

## Run, Build, Test

```bash
./gradlew :app:assembleDebug
./gradlew :app:installDebug
./gradlew test
```

---

## Configuration

- `app/src/main/res/values/`: theme, colors, strings
- `app/src/main/java/com/docnest/app/`: app logic and flows
- `app/src/main/res/navigation/`: navigation graphs

---

## Deployment

### Android

```bash
./gradlew :app:bundleRelease
```

---

## Monitoring and Logging

- Android: Logcat

---

## Security Notes

- Do not commit secrets (keystore, auth tokens).
- Use PIN/biometric and auto-lock for protection.
- Screenshot restriction is enforced for sensitive screens.
- Prefer encrypted storage when handling sensitive data.

---

## Troubleshooting

- Build issues: use JDK 17 and run `./gradlew clean`.
- Camera/QR issues: verify permissions and device camera availability.

---

## License

License not specified.

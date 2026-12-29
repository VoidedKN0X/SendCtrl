# SendCtrl

**Send files, folders, text and links to nearby devices, over your own Wi-Fi.**

[![Latest release](https://img.shields.io/github/v/release/VoidedKN0X/SendCtrl?label=download)](https://github.com/VoidedKN0X/SendCtrl/releases/latest) ![Android 15+](https://img.shields.io/badge/Android-15%2B-3DDC84?logo=android&logoColor=white) [![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue)](LICENSE) ![Telemetry-free](https://img.shields.io/badge/telemetry-none-brightgreen) ![LocalSend](https://img.shields.io/badge/LocalSend-v2.2-brightgreen) [![Sponsor](https://img.shields.io/badge/sponsor-GitHub-ea4aaa?logo=githubsponsors&logoColor=white)](https://github.com/sponsors/VoidedKN0X)

SendCtrl sends files, folders, text and links to nearby devices, and receives them. It speaks the **LocalSend protocol** (v2.2, and v1 for old apps), so it works with the official [LocalSend](https://localsend.org) apps on Android, iOS, Windows, macOS and Linux, and with SendCtrl on Linux phones. No account, no internet, no cloud: everything goes straight from one device to the other, encrypted.

Part of the [Ctrl series](#the-ctrl-series) by VKNXWorks. It's the Android version of [SendCtrl for Linux phones](https://github.com/VoidedKN0X/SendCtrl-Linux), with the same features where Android allows. SendCtrl is not made by or affiliated with the LocalSend project.

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/VoidedKN0X/SendCtrl"><img src=".github/assets/badge_obtainium.png" alt="Get it on Obtainium" height="80"></a> <a href="https://voidedkn0x.github.io/CtrlF-Droid/"><img src=".github/assets/badge_ctrlf-droid.png" alt="Get it from our F-Droid repo" height="80"></a>

## Screenshots

<p>
<img src=".github/assets/screenshots/1-send.png" width="200" alt="Send">
<img src=".github/assets/screenshots/2-receive.png" width="200" alt="Receive">
<img src=".github/assets/screenshots/3-share-via-link.png" width="200" alt="Share via link">
<img src=".github/assets/screenshots/4-receive-light.png" width="200" alt="Receive light">
</p>

## Features

**Receive**
- Your device name, addresses, port and short device ID, and whether SendCtrl is ready to receive
- **Incoming requests** show who sends what (device type, model, address, file list and total size): accept all, tick some files, choose another folder for this transfer, or decline. Back declines, as in the official apps
- **Quick save:** off (you accept every request), favourites (requests from your favourite devices are saved by themselves) or on (everything is saved without asking)
- **Text and links** arrive as a message: copy it, open the link, or reply
- **Folders** arrive with their folder structure; a name that's taken gets " (1)", " (2)", …
- **Progress** with percentage, speed, time left and every file's state; cancel at any time
- **Receive history:** open a file, show it in its folder, copy a message, delete the entry (and the file if you want), clear the history. Stored encrypted
- **PIN protection:** senders must enter a PIN you choose (3 wrong tries per device, then refused); offered when you first open SendCtrl
- **Visible only while Receive is open** (optional): other devices find and reach the phone only while the Receive tab is on screen or something is coming in
- **SHA-256 checksums** from the sender are checked (protocol 2.2)
- Files go to **Downloads/SendCtrl** (no storage permission needed), or any folder you pick
- **Run in the background** (optional): SendCtrl keeps receiving with its screen closed, also after a restart; requests show as notifications with **Accept** and **Decline**, received files and messages as notifications too

**Send**
- Pick **files**, a whole **folder**, a **text**, or what's on the **clipboard**; edit the selection before sending
- **"Send with SendCtrl"** in every app's share menu (files and text; you can hide it in Settings)
- **Nearby devices** with their type, model and address
- **Single** (tap a device to send), **Multiple** (tick several devices, send to all at once) or **Link**: share via link for devices without LocalSend, which open `http://<phone>:<port>` in a browser and download (each browser accepted by you, or automatically; plain HTTP while sharing, as in the official apps, because browsers refuse self-signed certificates)
- **Favourites:** tap the heart on a device; send to a favourite by its last address even when it doesn't show up nearby; rename or remove them
- **Refresh** announces this phone again; **Scan** asks every address of the network (the HTTP fallback, only when you tap it); **add a device by its address** and port
- Progress with speed and cancel; asks for the PIN when the receiver wants one
- Optional **SHA-256 checksums** for each file

**Protocol** (as specified at github.com/localsend/protocol, checked against SendCtrl for Linux)
- **Multicast discovery** on 224.0.0.167:53317: announce (a burst of three, as the official apps do), answer announcements with an HTTP register request, and fall back to a multicast answer when that fails
- **HTTPS with a self-generated certificate**; its SHA-256 is the device ID (fingerprint). SendCtrl shows its certificate as a client too, so receivers know who sends, and checks the receiver's certificate against the fingerprint it found
- `register`, `info`, `prepare-upload` (with `?pin=`), `upload`, `cancel`, one session at a time (409 for others), 204 for messages, 401/403/409/422/429 as specified; plain HTTP when you turn encryption off
- The **download API** (`prepare-download`, `download`, the web page) for Share via link
- **Protocol v1** for old apps: `/api/localsend/v1/info`, v1 send-request/send/cancel, and the v1 `announcement` flag

**And**
- **Settings:** device name, model and type, port, encryption, multicast address, discovery timeout, receive on/off, Quick save, PIN, destination folder, history, checksums, auto finish, background, share menu
- **Settings backup** in the format of SendCtrl for Linux's settings.json, both ways (never the PINs, keys or history; privacy settings only get stricter)
- **App lock** with its own PIN and optional fingerprint unlock (receiving in the background keeps working), **Hide in screenshots** / **Hide in recent apps**
- **English, Dutch, French and German**, following your phone's language
- **Ctrl look**, shared by every Ctrl app: dark and light, following your phone's dark theme setting, one accent colour per app (SendCtrl's is lime, or your wallpaper's), your phone's own fonts; landscape, tablet and foldable layouts
- **Short vibrations** when you switch tabs, flip a switch or type your PIN; a firmer one after a wrong PIN. They are Android's own touch feedback, which has its setting in Android

## Requirements

- Android 15 or newer, on a 64-bit ARM phone (nearly every phone from the last several years)
- The other device on the same network (Wi-Fi, or a hotspot one of them makes)
- **Google-free and de-Googled:** no Google Play services, Firebase or other Google libraries, and the app never contacts Google. It works the same on de-Googled phones (GrapheneOS, CalyxOS, /e/OS, LineageOS without Google apps).

## Install

1. Open the [latest release](https://github.com/VoidedKN0X/SendCtrl/releases/latest) on your phone, scroll down to **Assets** and tap the file that ends in `.apk` (for example `SendCtrl-v0.1.0.apk`). The "Source code" zip and tar.gz files are not the app; you don't need them.
2. Open it on your phone. Android may ask you to allow installing apps from your browser or file manager.
3. Updates install over the old version. Your history, device ID and settings are kept.

**Automatic updates:** on your phone, tap one of the buttons above.

- **Obtainium:** install [Obtainium](https://github.com/ImranR98/Obtainium) first. The button adds SendCtrl and installs every new release for you.
- **F-Droid:** adds the [CtrlF-Droid repo](https://voidedkn0x.github.io/CtrlF-Droid/) to F-Droid, Droid-ify or Neo Store, with every Ctrl app and automatic updates.

If the Obtainium button doesn't open the app, add `https://github.com/VoidedKN0X/SendCtrl` in Obtainium by hand.

## Is it safe to install?

- **Open source.** All of SendCtrl's code is in this repo, under the GPL-3.0 licence. Anyone can read it.
- **Built by GitHub, not on a personal computer.** Every release on the Releases page is built by [the build workflow](.github/workflows/build.yml) on GitHub Actions, straight from the code in this repo. Each build also runs the unit tests (including the LocalSend protocol tests) and checks that the app has only the permissions listed below and no Google libraries. The signing key is kept away from the build: one job builds the APK without any secrets, and a separate job that runs no code from this repo signs it and checks the signature against the fingerprint below.
- **Always signed with the same key.** Android refuses to install an update signed with a different key over SendCtrl, and the CtrlF-Droid repo only accepts APKs signed with this key. The SHA-256 fingerprint of SendCtrl's signing certificate is:

  ```
  3F:B1:0E:B0:8D:A0:89:D8:CA:10:59:5C:B6:F7:B2:48:A4:56:E3:07:D1:0B:B4:8F:C7:58:AD:A5:B4:AA:A7:23
  ```

  Advanced users can check it with [AppVerifier](https://github.com/soupslurpr/AppVerifier).

**Check a download.** Every release is built and published by GitHub Actions, never on a personal computer:

- The release notes end with the APK's **SHA-256** checksum. Compare it with `sha256sum SendCtrl-vX.Y.Z.apk` (or `Get-FileHash` on Windows).
- Each release APK has a signed **build provenance attestation**. With the [GitHub CLI](https://cli.github.com/), `gh attestation verify SendCtrl-vX.Y.Z.apk -R VoidedKN0X/SendCtrl` proves it was built by this repo's workflow from the tagged commit.
- The signing-certificate fingerprint above stays the same for every release.

**Permissions.** SendCtrl asks for only this:

| Permission | What SendCtrl uses it for |
| --- | --- |
| Full network access | Talking LocalSend with devices on your own network: the HTTPS server others send to, sending to them, and discovery. SendCtrl never contacts anything on the internet. |
| View network connections | Noticing when Wi-Fi or a hotspot comes and goes, to announce this phone again and show its address. |
| Allow Wi-Fi multicast reception | The multicast lock, held only while SendCtrl listens (open, with **Run in the background**, or during a transfer): many phones drop other devices' announcements otherwise. Released when SendCtrl stops. |
| Run foreground service (connected device) | Receiving with SendCtrl closed, only with **Run in the background** on, and finishing a transfer that still runs when you leave the app. A notification says so while it runs. |
| Show notifications | Requests with Accept and Decline, messages and received files while SendCtrl isn't on screen. Asked when you turn **Run in the background** on. |
| Run at startup | With **Run in the background** on, receiving starts again after the phone restarts. Does nothing otherwise. |
| Use biometric hardware | Optional fingerprint unlock for the app lock. |
| App-internal broadcasts (`com.vknxworks.sendctrl.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`) | Added by AndroidX so that only SendCtrl itself can send to its own internal receivers. It isn't something you grant and gives no access to anything. |
| Hide other apps' floating windows over the PIN screen | While the lock or PIN screen, or a confirmation, is showing, other apps' floating windows are hidden over it, so nothing can cover or imitate it. No prompt. |

No storage, camera, location or contacts permission. Received files go to Downloads/SendCtrl through Android's media store, or to a folder you pick; SendCtrl reads only the files you pick or share to it.

## Getting started

- **Receive:** open SendCtrl on this phone and LocalSend (or SendCtrl) on the other device, on the same network. This phone shows up there by its name; send from there and accept here. Quick save decides whether you're asked.
- **Send:** on the Send tab, pick files, a folder, a text or the clipboard (or share from any app with **SendCtrl**), then tap the other device. If it doesn't show up, tap **Scan**, or **+** and type the address it shows on its Receive screen.
- **Share via link:** choose **Link**, then **Share via link**, and open the address shown in a browser on the other device.
- **In the background:** turn on **Settings > Background > Run in the background** to keep receiving with SendCtrl closed. Without it, SendCtrl only receives while it's open (or while a transfer still runs).

Settings and About are behind your profile picture at the top right of every tab. History is at the top of the Receive tab, favourites at the top of the Send tab.

## App lock

Turn it on under **Settings > Privacy and security > App lock** (tap your profile picture at the top right, then **Settings**). It's off until you turn it on. Receiving in the background keeps working while SendCtrl is locked.

- **Its own app PIN** of at least 6 digits, separate from your phone's screen lock. Very obvious PINs such as 111111 or 123456 are refused.
- **Unlock with fingerprint** (optional) only accepts strong biometrics, checked by the phone's secure hardware. The PIN is still needed after the phone restarts and at least every 72 hours.
- **The PIN is never stored.** It's stretched with 600,000 rounds of PBKDF2 and mixed with a key held in the phone's secure hardware.
- **Wrong PINs:** after 5 tries you wait 30 seconds, doubling up to 15 minutes. Restarting the app or the phone, or changing the clock, doesn't skip the wait.
- **Lock again:** as soon as you leave the app (the default), after 1, 5 or 15 minutes or 1 hour away, or only when the app restarts.
- **Forgot your PIN?** It can't be recovered. The lock screen offers to clear the receive history (what the lock protects) and turn the lock off; the received files stay where they are. If your phone has a screen lock, it asks for that first.

**Hide in screenshots** and **Hide in recent apps** (both off by default): the first keeps SendCtrl out of screenshots and screen recordings, the second shows a blank card in the recent-apps view while screenshots still work. With the app lock on, the recent-apps view always shows a blank card.

## Privacy

**Telemetry-free.** SendCtrl has no analytics, crash reporting, usage stats or tracking of any kind. It only talks to devices on the networks your phone is on, and only LocalSend.

- **Encrypted transfers:** HTTPS with this phone's own certificate, as in every LocalSend app. Turning encryption off (for old devices) warns you that files then travel readable by anyone on the network. Share via link uses plain HTTP while it runs, as the official apps do, and every browser must be accepted unless you turn that off.
- **You decide what arrives:** with Quick save off (the default) nothing is saved before you accept. A PIN keeps strangers from even asking.
- **Stored encrypted:** this phone's certificate key (its device ID), the receive PIN and the receive history are encrypted at rest (AES-256-GCM, with a key protected by the phone's secure hardware). Settings are an ordinary file and hold no secrets.
- SendCtrl is left out of Android's cloud backup and its phone-to-phone transfer, so nothing leaves the phone that way.
- The Support, Report a bug, Source code and Licence links on the You page open in your browser, only when you tap them.

## Security

Found a security problem? Please don't open a public issue: [report it privately](https://github.com/VoidedKN0X/SendCtrl/security/advisories/new). [SECURITY.md](SECURITY.md) says what counts, which versions get fixes and how releases are built and protected.

## What SendCtrl can't do on Android

- **Keep file dates:** Android's media store and folder providers set the date a file arrived; the sender's modification date isn't kept (it is on Linux).
- **Receive while closed without the background switch:** Android stops apps you leave, so SendCtrl only listens while it's open, during a running transfer, or with **Run in the background** on. In deep sleep (Doze), Android may hold the network back, as with any app.
- **Your whole Downloads folder as destination:** Android doesn't let apps pick the root of Download as a folder; the default Downloads/SendCtrl works without picking.
- **Discovery on networks that block multicast** (some guest and company Wi-Fi): use **Scan** or add the device by its address, as with LocalSend.
- **Theme choice:** SendCtrl follows the phone's dark theme setting like every Ctrl Android app, instead of the Linux version's System/Light/Dark/Black choice.

## How SendCtrl is made

SendCtrl is a one-person project by VoidedKN0X (VKNXWorks). Much of the code is written with the help of AI (Claude, by Anthropic). I decide what the app does, review the changes and use the app myself. Every change is listed in the [changelog](CHANGELOG.md), and you can read every line of code here.

## Build from source

You need [Android Studio](https://developer.android.com/studio), or JDK 17 and the Android SDK.

1. Clone the repo:
   ```bash
   git clone https://github.com/VoidedKN0X/SendCtrl.git
   cd SendCtrl
   ```
2. Build the app and run the unit tests:
   ```bash
   ./gradlew assembleDebug testDebugUnitTest
   ```
   On Windows, use `gradlew.bat assembleDebug`.
3. The APK is in `app/build/outputs/apk/debug/`. Copy it to your phone and install it.

The protocol tests run two SendCtrl engines against each other on 127.0.0.1. With `SENDCTRL_LINUX_PEER=<sendctrl built with --features testhooks>` they also check against SendCtrl for Linux (a separate Rust implementation). `scripts/netns-discovery.sh` checks real multicast discovery against SendCtrl for Linux and the official LocalSend CLI (`LOCALSEND_CLI=…`) in two private network namespaces joined by a virtual cable (no root needed, nothing reaches a real network).

**Dependency verification.** Every library and build plugin download is checked against the sha256 checksums in `gradle/verification-metadata.xml`, and the build fails on any mismatch. When you change a dependency, a plugin or the Gradle version, run the **Dependency verification metadata** workflow (Actions tab, *Run workflow*), check the diff of the file it prints and commit it in the same push.

## Support the project

SendCtrl is free and open source. If it's useful to you, you can support development on [GitHub Sponsors](https://github.com/sponsors/VoidedKN0X). In the app, tap your profile picture: **About** at the bottom of the You page has **Support SendCtrl** and **Report a bug**, which opens the [issue tracker](https://github.com/VoidedKN0X/SendCtrl/issues). Please report bugs and ideas with the [bug report and feature request forms](https://github.com/VoidedKN0X/SendCtrl/issues/new/choose). Starring the repo helps too.

## The Ctrl series

Native apps for self-hosted services and everyday tools, all with the same design. Most of them exist for Android and for Linux phones (postmarketOS / Phosh). The Android apps install from their Releases page or the [CtrlF-Droid](https://github.com/VoidedKN0X/CtrlF-Droid) F-Droid repo, the Linux apps with apk from the [Ctrl apk repository](https://github.com/VoidedKN0X/ctrl-apk).

| App | What it's for | Android | Linux |
| --- | --- | --- | --- |
| AdCtrl | Control your AdGuard Home DNS server | [AdCtrl](https://github.com/VoidedKN0X/AdCtrl) | [AdCtrl-Linux](https://github.com/VoidedKN0X/AdCtrl-Linux) |
| ArrCtrl | Radarr, Sonarr, Prowlarr, Bazarr, qBittorrent, autobrr and Cleanuparr in one app | [ArrCtrl](https://github.com/VoidedKN0X/ArrCtrl) | [ArrCtrl-Linux](https://github.com/VoidedKN0X/ArrCtrl-Linux) |
| AskCtrl | Chat with Claude, OpenAI and your own AI servers, with your own keys | [AskCtrl](https://github.com/VoidedKN0X/AskCtrl) | [AskCtrl-Linux](https://github.com/VoidedKN0X/AskCtrl-Linux) |
| AuthCtrl | Offline two-factor authenticator with an encrypted vault | [AuthCtrl](https://github.com/VoidedKN0X/AuthCtrl) | [AuthCtrl-Linux](https://github.com/VoidedKN0X/AuthCtrl-Linux) |
| BeamCtrl | TV remote for phones with an IR blaster | [BeamCtrl](https://github.com/VoidedKN0X/BeamCtrl) | – |
| BinCtrl | Waste collection calendar for Belgium, with reminders | [BinCtrl](https://github.com/VoidedKN0X/BinCtrl) | [BinCtrl-Linux](https://github.com/VoidedKN0X/BinCtrl-Linux) |
| CallCtrl | Phone app: dialer, call history and in-call screen | [CallCtrl](https://github.com/VoidedKN0X/CallCtrl) | – |
| CameraCtrl | Private camera with RAW (DNG) on every lens | [CameraCtrl](https://github.com/VoidedKN0X/CameraCtrl) | [CameraCtrl-Linux](https://github.com/VoidedKN0X/CameraCtrl-Linux) |
| ChatCtrl | Matrix chat client for matrix.org and self-hosted Synapse | [ChatCtrl](https://github.com/VoidedKN0X/ChatCtrl) | [ChatCtrl-Linux](https://github.com/VoidedKN0X/ChatCtrl-Linux) |
| ClockCtrl | Alarms, timers, stopwatch and world clock | [ClockCtrl](https://github.com/VoidedKN0X/ClockCtrl) | [ClockCtrl-Linux](https://github.com/VoidedKN0X/ClockCtrl-Linux) |
| ContactCtrl | Contacts: browse, edit, import and export | [ContactCtrl](https://github.com/VoidedKN0X/ContactCtrl) | – |
| CordCtrl | Unofficial, native Discord client | [CordCtrl](https://github.com/VoidedKN0X/CordCtrl) | [CordCtrl-Linux](https://github.com/VoidedKN0X/CordCtrl-Linux) |
| CraftyCtrl | Manage Minecraft servers on Crafty Controller | [CraftyCtrl](https://github.com/VoidedKN0X/CraftyCtrl) | [CraftyCtrl-Linux](https://github.com/VoidedKN0X/CraftyCtrl-Linux) |
| DateCtrl | Calendar for the calendars on your phone and your accounts | [DateCtrl](https://github.com/VoidedKN0X/DateCtrl) | [DateCtrl-Linux](https://github.com/VoidedKN0X/DateCtrl-Linux) |
| DiagCtrl | Offline phone tests and reports | [DiagCtrl](https://github.com/VoidedKN0X/DiagCtrl) | – |
| DocCtrl | Private, offline viewer for PDFs, e-books and comics | [DocCtrl](https://github.com/VoidedKN0X/DocCtrl) | [DocCtrl-Linux](https://github.com/VoidedKN0X/DocCtrl-Linux) |
| FilesCtrl | File manager with NFS, SMB, SFTP, FTP and WebDAV | [FilesCtrl](https://github.com/VoidedKN0X/FilesCtrl) | [FilesCtrl-Linux](https://github.com/VoidedKN0X/FilesCtrl-Linux) |
| FluxCtrl | Native Fluxer chat client with voice and video calls | [FluxCtrl](https://github.com/VoidedKN0X/FluxCtrl) | [FluxCtrl-Linux](https://github.com/VoidedKN0X/FluxCtrl-Linux) |
| FrigateCtrl | Watch and review your Frigate NVR cameras | [FrigateCtrl](https://github.com/VoidedKN0X/FrigateCtrl) | [FrigateCtrl-Linux](https://github.com/VoidedKN0X/FrigateCtrl-Linux) |
| GalleryCtrl | Private, offline gallery with an encrypted vault | [GalleryCtrl](https://github.com/VoidedKN0X/GalleryCtrl) | [GalleryCtrl-Linux](https://github.com/VoidedKN0X/GalleryCtrl-Linux) |
| HomeCtrl | Native app for your Home Assistant | [HomeCtrl](https://github.com/VoidedKN0X/HomeCtrl) | [HomeCtrl-Linux](https://github.com/VoidedKN0X/HomeCtrl-Linux) |
| ImmichCtrl | Photos and backup for your Immich server | [ImmichCtrl](https://github.com/VoidedKN0X/ImmichCtrl) | [ImmichCtrl-Linux](https://github.com/VoidedKN0X/ImmichCtrl-Linux) |
| JellyCtrl | Movies, shows, music and Live TV from Jellyfin | [JellyCtrl](https://github.com/VoidedKN0X/JellyCtrl) | [JellyCtrl-Linux](https://github.com/VoidedKN0X/JellyCtrl-Linux) |
| LijnCtrl | Live De Lijn bus and tram departures | [LijnCtrl](https://github.com/VoidedKN0X/LijnCtrl) | [LijnCtrl-Linux](https://github.com/VoidedKN0X/LijnCtrl-Linux) |
| LinkCtrl | Connect your phone and computer (KDE Connect) | [LinkCtrl](https://github.com/VoidedKN0X/LinkCtrl) | [LinkCtrl-Linux](https://github.com/VoidedKN0X/LinkCtrl-Linux) |
| LumenCtrl | Private, offline photo and video editor | [LumenCtrl](https://github.com/VoidedKN0X/LumenCtrl) | [LumenCtrl-Linux](https://github.com/VoidedKN0X/LumenCtrl-Linux) |
| MailCtrl | Email for Gmail and Proton Mail | [MailCtrl](https://github.com/VoidedKN0X/MailCtrl) | [MailCtrl-Linux](https://github.com/VoidedKN0X/MailCtrl-Linux) |
| MapsCtrl | Private, offline maps and navigation | [MapsCtrl](https://github.com/VoidedKN0X/MapsCtrl) | [MapsCtrl-Linux](https://github.com/VoidedKN0X/MapsCtrl-Linux) |
| MemoCtrl | Notes on your Memos server | [MemoCtrl](https://github.com/VoidedKN0X/MemoCtrl) | [MemoCtrl-Linux](https://github.com/VoidedKN0X/MemoCtrl-Linux) |
| NaviCtrl | Music player for Navidrome servers | [NaviCtrl](https://github.com/VoidedKN0X/NaviCtrl) | [NaviCtrl-Linux](https://github.com/VoidedKN0X/NaviCtrl-Linux) |
| NtfyCtrl | Shared ntfy push service for the Ctrl apps, with topics and history | – | [NtfyCtrl-Linux](https://github.com/VoidedKN0X/NtfyCtrl-Linux) |
| PaperCtrl | Scan and browse documents on Paperless-ngx | [PaperCtrl](https://github.com/VoidedKN0X/PaperCtrl) | [PaperCtrl-Linux](https://github.com/VoidedKN0X/PaperCtrl-Linux) |
| PrintCtrl | Bambu Lab printers through Bambuddy, and Spoolman spools | [PrintCtrl](https://github.com/VoidedKN0X/PrintCtrl) | [PrintCtrl-Linux](https://github.com/VoidedKN0X/PrintCtrl-Linux) |
| ProxCtrl | Manage your Proxmox VE server | [ProxCtrl](https://github.com/VoidedKN0X/ProxCtrl) | [ProxCtrl-Linux](https://github.com/VoidedKN0X/ProxCtrl-Linux) |
| RecorderCtrl | Private, offline voice recorder | [RecorderCtrl](https://github.com/VoidedKN0X/RecorderCtrl) | [RecorderCtrl-Linux](https://github.com/VoidedKN0X/RecorderCtrl-Linux) |
| ReelCtrl | Video and music player for the files on your phone and network streams | [ReelCtrl](https://github.com/VoidedKN0X/ReelCtrl) | [ReelCtrl-Linux](https://github.com/VoidedKN0X/ReelCtrl-Linux) |
| RideCtrl | Offline maintenance, fuel and mod log for your vehicles | [RideCtrl](https://github.com/VoidedKN0X/RideCtrl) | [RideCtrl-Linux](https://github.com/VoidedKN0X/RideCtrl-Linux) |
| SeerrCtrl | Request movies and shows on Seerr / Jellyseerr | [SeerrCtrl](https://github.com/VoidedKN0X/SeerrCtrl) | [SeerrCtrl-Linux](https://github.com/VoidedKN0X/SeerrCtrl-Linux) |
| **SendCtrl** (this app) | Send files and text to nearby devices with LocalSend | [SendCtrl](https://github.com/VoidedKN0X/SendCtrl) | [SendCtrl-Linux](https://github.com/VoidedKN0X/SendCtrl-Linux) |
| ShutterCtrl | Remote control and photo transfer for Canon cameras | [ShutterCtrl](https://github.com/VoidedKN0X/ShutterCtrl) | – |
| SkyCtrl | Weather, air quality, pollen and warnings for your places | [SkyCtrl](https://github.com/VoidedKN0X/SkyCtrl) | [SkyCtrl-Linux](https://github.com/VoidedKN0X/SkyCtrl-Linux) |
| SoundCtrl | JBL headphones and speakers, without the account | [SoundCtrl](https://github.com/VoidedKN0X/SoundCtrl) | – |
| SumCtrl | Offline calculator, unit converter and work tools | [SumCtrl](https://github.com/VoidedKN0X/SumCtrl) | [SumCtrl-Linux](https://github.com/VoidedKN0X/SumCtrl-Linux) |
| SynapseCtrl | Administer your Matrix Synapse server | [SynapseCtrl](https://github.com/VoidedKN0X/SynapseCtrl) | [SynapseCtrl-Linux](https://github.com/VoidedKN0X/SynapseCtrl-Linux) |
| TalkCtrl | Cardo intercom settings, radio and updates | [TalkCtrl](https://github.com/VoidedKN0X/TalkCtrl) | – |
| TapoCtrl | Tapo plugs, bulbs and cameras on your home network | [TapoCtrl](https://github.com/VoidedKN0X/TapoCtrl) | [TapoCtrl-Linux](https://github.com/VoidedKN0X/TapoCtrl-Linux) |
| TextCtrl | Private SMS and MMS messaging | [TextCtrl](https://github.com/VoidedKN0X/TextCtrl) | – |
| TrueCtrl | Monitor and manage your TrueNAS server | [TrueCtrl](https://github.com/VoidedKN0X/TrueCtrl) | [TrueCtrl-Linux](https://github.com/VoidedKN0X/TrueCtrl-Linux) |
| TubeCtrl | YouTube without ads, with SponsorBlock, Return YouTube Dislike and DeArrow | [TubeCtrl](https://github.com/VoidedKN0X/TubeCtrl) | [TubeCtrl-Linux](https://github.com/VoidedKN0X/TubeCtrl-Linux) |
| VaultCtrl | Bitwarden and Vaultwarden password manager | [VaultCtrl](https://github.com/VoidedKN0X/VaultCtrl) | [VaultCtrl-Linux](https://github.com/VoidedKN0X/VaultCtrl-Linux) |
| WakeCtrl | Keep the screen awake, per app or while charging | [WakeCtrl](https://github.com/VoidedKN0X/WakeCtrl) | – |
| WrtCtrl | Manage your OpenWrt router | [WrtCtrl](https://github.com/VoidedKN0X/WrtCtrl) | [WrtCtrl-Linux](https://github.com/VoidedKN0X/WrtCtrl-Linux) |

## License

SendCtrl is licensed under the [GNU General Public License v3.0](LICENSE). © VKNXWorks

SendCtrl uses your phone's own fonts; nothing is downloaded. LocalSend is a project by Tien Do Nam and contributors; SendCtrl implements its open protocol and is not affiliated with it.

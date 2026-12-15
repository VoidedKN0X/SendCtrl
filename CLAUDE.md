# SendCtrl

LocalSend-compatible file, folder, text and link sharing over your own network, in the VKNXWorks Ctrl series. The Android port of SendCtrl-Linux (Rust/GTK, `~/SendCtrl-Linux` on the dev PC): same features, strings and settings format where Android allows. Kotlin, Jetpack Compose, Material 3, manual DI (`AppContainer`), DataStore for settings. Template: DocCtrl.

## Layout

- `net/` is pure Kotlin/JVM (no Android imports), the port of SendCtrl-Linux's `src/net`, tested on the JVM:
  - `Dto.kt` (protocol JSON, v2.2 + v1 fields), `Model.kt` (devices, config, transfers, events), `Platform.kt` (`Storage`, `HistorySink`, `Item`, interfaces, safe names).
  - `Tls.kt`: the device identity (P-256 key, self-signed certificate written with a small DER encoder, fingerprint = SHA-256 of the DER, upper-case hex), key/trust managers (client certificate both ways, fingerprint pinning).
  - `Http.kt`: a small HTTP/1.1 server (thread per connection, keep-alive, chunked) and client (one request per connection, cancellable). No platform HTTP stack, so cleartext rules and connection retries don't apply.
  - `Engine.kt`, `Server.kt` (routes, sessions, PIN, uploads), `Sender.kt`, `Discovery.kt` (multicast, register, scan), `Web.kt` (share via link; page in `src/main/resources/web/index.html`, copied from Linux).
- `data/`: `Hub` (the engine for the screens: flows, lifecycle, notifications, multicast lock), `Saving` (MediaStore Downloads/SendCtrl or a SAF tree), `Picks` (items from URIs, folders, clipboard), `Secrets` (identity + receive PIN, sealed), `History` (sealed), `settings/`.
- `service/`: `ReceiveService` (foreground service, type connectedDevice; only with "Run in the background" or while a transfer runs), `Notifier`, `ActionReceiver` (not exported), `BootReceiver`.
- `ui/`: `receive/`, `send/` (tabs, selection, favourites), `transfer/` (request, progress, message, share via link, root dialogs), `history/`, `settings/`, `common/`.

## Hard rules

- Only devices on the local network; never anything on the internet. Permissions are checked by CI against a fixed list.
- The receive side never saves anything before Accept unless Quick save says so; names are made safe (`Names.safeRelative`).
- Google-free, telemetry-free. arm64-v8a only (`-Pctrl.emulatorAbi=x86_64` for local emulator tests only).
- Every user-facing string in `strings.xml` in en/nl/fr/de: add new ones to `~/ctrl-android-tools/sendctrl-strings.py` and run `android-strings.py` (translations from SendCtrl-Linux's `data/i18n`).
- `GroupRow`'s last parameter is `trailing`: always pass `onClick = { … }` by name.
- Settings open only from the profile picture. The backup format uses the field names of SendCtrl-Linux's settings.json (both ways).

## Tests

`./gradlew testDebugUnitTest`: DTOs, names, TLS identity, settings backup, and `EngineTest` (two engines on 127.0.0.1: HTTPS/HTTP, v1, PIN, cancel both ways, busy, checksums, share via link). `LinuxInteropTest` runs against SendCtrl for Linux when `SENDCTRL_LINUX_PEER` points to a `--features testhooks` build.

## Build, signing, releasing, changelog

As DocCtrl: AGP 9.5.1, Gradle 9.9.2, Kotlin 2.4.21, Compose BOM 2026.09.00, compileSdk 37, minSdk 35, targetSdk 36; dependency verification in `gradle/verification-metadata.xml`; `build.yml` with an unsigned build job and a separate sign job checking `EXPECTED_CERT_SHA256` (must match README.md and SECURITY.md); a release only when `versionName` is bumped, with a CHANGELOG section for it.

# Security policy

Thank you for helping keep DocCtrl and its users safe.

## Reporting a problem

**Please don't report security problems in a public issue.** Report them privately instead:

1. Go to the [Security tab](https://github.com/VoidedKN0X/DocCtrl/security) of this repo.
2. Click **Report a vulnerability** and describe what you found, how to reproduce it, and which version of DocCtrl you used.

Only the maintainer can see the report. I'll reply as soon as I can, work on a fix, and credit you in the changelog if you'd like.

## Supported versions

Only the latest release gets security fixes. Please update before reporting, and check the [changelog](CHANGELOG.md) to see whether it's already fixed.

## What counts

SendCtrl has no server of its own: it talks LocalSend with devices on your network. So these count:

- Any way for another device on the network to save files on this phone without your OK (with Quick save off), read files you didn't share, get past the receive PIN, or make SendCtrl write outside its destination folder
- Ways to pose as another device (a fingerprint that isn't proven by its certificate shown as verified), or to read or change a transfer in HTTPS mode
- A request, file name or message that crashes or hangs SendCtrl in a way that could be abused
- Ways around the app lock, or protected screens showing up in screenshots when they shouldn't
- Another app on the phone being able to read SendCtrl's data (history, device key, PIN) or make SendCtrl send something you didn't ask for
- Anything that lets someone run code or read files they shouldn't

Plain HTTP while sharing by link, and with encryption turned off, is by design (as in LocalSend) and says so in the app.

## How releases are protected

Every release is built from this repo by GitHub Actions and signed with the same release key. Its SHA-256 certificate fingerprint is:

```
3F:B1:0E:B0:8D:A0:89:D8:CA:10:59:5C:B6:F7:B2:48:A4:56:E3:07:D1:0B:B4:8F:C7:58:AD:A5:B4:AA:A7:23
```

The key never meets the build: the job that runs Gradle (and with it every plugin and library) has no secrets and produces an unsigned APK. A separate job that checks out nothing and runs no build code signs that APK, then refuses to pass it on unless it is signed by exactly this certificate and its contents are unchanged.

The [CtrlF-Droid repo](https://voidedkn0x.github.io/CtrlF-Droid/) only accepts APKs signed with this key.

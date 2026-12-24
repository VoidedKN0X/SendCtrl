# Changelog

What changed in each SendCtrl release. Every release on the [Releases page](https://github.com/VoidedKN0X/SendCtrl/releases) also lists the exact changes in that build.

To publish a new version: bump `versionCode` and `versionName` in `app/build.gradle.kts`, add a section here, and push to `main`. Pushes without a version bump only build; they don't make a release.

## v0.1.5 (2026-12-24)

Checked on a test phone (Galaxy S9) with test builds of 0.1.4 and this version, a made-up history and a receive PIN, without a crash. The builds had no network permission, so nothing was sent to or received from another device. In 0.1.4, a start in which the key didn't answer gave this phone another identity for as long as it lasted, and what was added to the history then was gone afterwards. After the update the identity, the receive PIN and the history were still there, also when the app was stopped at each step of the change of keys, and the app's PIN still worked. With a key that doesn't answer, SendCtrl said so, had no other identity, and everything was back by itself when the key answered. With a key that doesn't work, nothing was replaced; after choosing a new identity, the old one came back with its PIN and history when its key worked again. With the PIN's key gone, a new PIN could be chosen after the fingerprint and after the phone's screen lock. A half typed address was still there after turning the phone and back. That phone has no separate security chip, so the faults themselves, the fingerprint and the screen lock were imitated.

### Fixed
- **A way back in when a phone update broke the key behind your PIN.** Some phones lose the key behind the PIN when the system is updated, and then refuse the right PIN. SendCtrl now says so, and lets you in with your fingerprint or by resetting the lock with your phone's screen lock; you then choose a PIN again. Your history and settings stay.
- **This phone keeps its identity when the phone's secure storage doesn't give the key.** Earlier versions then went on with a temporary new one, so other devices saw a new device. SendCtrl now doesn't receive or send until the key works, says why, and keeps trying. A new identity is only made when you choose it.
- **The receive history no longer looks empty without a word** when it can't be opened. SendCtrl says so, what arrives meanwhile joins it later, and it is never saved unencrypted. If the key is really lost, no app can open that history any more; it is kept and a new one starts.
- **Something kept aside is never replaced** by the next thing that can't be opened.
- **SendCtrl keeps trying** while the key doesn't work: soon at first, then every five minutes for a day. The question whether to set a receive PIN waits until one can be saved.
- **Turning the phone keeps what you were typing** and the page you were on.

### Behind the scenes
- The keys no longer depend on the phone's separate security chip; a key that still works moves over by itself.
- A save that can't be put in its place no longer removes the copy that was there.

## v0.1.4 (2026-12-23)

Checked before this release was published, with test builds on a Samsung Galaxy S9: updating from 0.1.3 with the app lock on, and going back to the top on Receive (bar and side rail) and Send (side rail). No other device was involved: the app was kept off the network.

### Fixed
- **Tap the tab you're on to go back to the top** of its page, in the bar at the bottom and in the side rail in landscape. Until now that did nothing.

## v0.1.3 (2026-12-16)

### Security
- **A PIN is offered once.** The Receive tab asks one time whether to protect receiving with a PIN ("Set a PIN" or "Not now"); this also shows once after updating if you have no PIN. Settings > Require PIN does the same later.
- New switch **Visible only while Receive is open** (Settings, off by default): other devices find and reach this phone only while SendCtrl shows its Receive tab, or while something is coming in. Receiving in the background needs it off.
- The PIN screens are always kept out of screenshots, recordings and casting.
- Text SendCtrl copies is marked sensitive, so Android shows no preview of it.
- The keyboard is asked not to learn from what you type in SendCtrl. Words it already knows are still suggested.
- Releases are signed with APK Signature Scheme v3 as well as v2, with the same key: updates install as before.

### Fixed
- Single-line texts end in an ellipsis or shrink instead of being cut off.

## v0.1.2 (2026-12-15)

### Changed
- The **bottom bar** sits lower, closer to the bottom edge, like the other Ctrl apps.

### Fixed
- A file shared to SendCtrl or a notification tapped after Android had closed SendCtrl in the background is no longer ignored.
- **Back** tapped twice quickly could close the main screen too and leave an empty screen.
- **Phone on its side:** screens keep clear of the navigation buttons and the camera cutout at the left or right edge.
- **Large text:** the bottom bar shows the selected tab's name only when it fits whole; a switch's explanation in Settings is never cut short; empty screens keep clear of the bar.

## v0.1.1 (2026-12-15)

### Fixed
- **Nearby devices show up by themselves again.** Multicast discovery never started (its socket asked for an invalid port), so devices were only found with Scan or by address. SendCtrl now announces itself and hears other devices' announcements, and they register with it, as in the official LocalSend apps.
- The Wi-Fi multicast lock is now held while SendCtrl listens (open, with Run in the background, or during a transfer), not only while the Send tab is open, so other devices' announcements reach the phone.
- With a VPN on, LocalSend traffic to devices on your Wi-Fi goes over the Wi-Fi instead of into the VPN.
- Cellular data interfaces (such as qmapmux) are no longer used for discovery or listed as addresses.
- SendCtrl announces itself again whenever it comes back on screen, and the Receive tab says so when multicast isn't working.

## v0.1.0 (2026-12-15)

The first Android version of SendCtrl, the Ctrl series' LocalSend-compatible file sharing app (until now only on Linux phones).

### New
- **LocalSend protocol v2.2** (and v1 for old apps): works with the official LocalSend apps and with SendCtrl for Linux. HTTPS with this phone's own certificate, multicast discovery, register, info, prepare-upload, upload, cancel, PINs, checksums.
- **Receive** files, folders, text and links: incoming requests with the file list, tick what you want, pick another folder for this transfer, accept or decline. **Quick save** off, from favourites, or on.
- Files go to **Downloads/SendCtrl** without a storage permission, or a folder you pick. Folders keep their structure; taken names get " (1)".
- **Messages:** copy, open the link, or reply.
- **Progress** with percentage, speed, time left and every file's state; cancel either way. **Auto finish** closes it when everything arrived.
- **Receive history**, stored encrypted: open, show in folder, copy, delete (with the file if you like), clear.
- **Receive PIN** (3 wrong tries per device, then refused) and **SHA-256 checksums** both ways.
- **Send** files, a folder, a text or the clipboard; **"Send with SendCtrl"** in every app's share menu. **Single**, **Multiple** or **Link** (share via a web address for devices without LocalSend).
- **Nearby devices**, **Refresh**, **Scan** the network, **add by address**, and **favourites** you can send to by their last address.
- **Run in the background** (optional): keeps receiving with SendCtrl closed and after a restart, with requests as notifications with Accept and Decline.
- **Settings backup** that works as SendCtrl for Linux's settings.json, both ways; the **app lock** with PIN and fingerprint, **Hide in screenshots** and **Hide in recent apps**.
- English, Dutch, French and German.

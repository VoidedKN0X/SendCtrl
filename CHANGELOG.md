# Changelog

What changed in each SendCtrl release. Every release on the [Releases page](https://github.com/VoidedKN0X/SendCtrl/releases) also lists the exact changes in that build.

To publish a new version: bump `versionCode` and `versionName` in `app/build.gradle.kts`, add a section here, and push to `main`. Pushes without a version bump only build; they don't make a release.

## v0.1.10 (2027-01-01)

Checked before this release was published, with builds shrunk like the released one, without internet, and without a crash. **On a Samsung Galaxy S9:** updated from 0.1.9 with the app lock on, where a wrong PIN was refused and the right one opened the app; a new PIN, with Back tapped twice while it was being saved; the lock off and on again, with restarts; a text picked to send; wrong ports under "Add by address", which were marked; 17 settings changed, which were kept after a restart; and its tallest panel, when to lock again, in six text sizes on its side and in three upright: opened, an entry tapped, scrolled to its last line and closed with Back. **Not tried:** sending to or receiving from another device, and a real fingerprint; nothing in them changed.

### Fixed
- **A panel that fills almost the whole screen reacts to taps.** In two of the Ctrl apps, such a panel took no tap and didn't close with Back, with the phone on its side or with large text. SendCtrl has the same kind of panel; a narrow strip above it stays free now.
- **The port under "Add by address" stays as you type it.** A point was left out before, so that 53.5 became 535. A port that can't exist is marked, and "Add" can't be pressed.
- In the settings, the icons of rows with a switch have the same tile as the other rows.
- With large text or the phone on its side, the question about settings that can't be read scrolls to its end, like the other questions.

## v0.1.9 (2026-12-31)

Checked before this release was published, with builds shrunk like the released one, without network permission, with a made-up history, and without a crash. **On a Samsung Galaxy S9:** updated from 0.1.8 with the app lock on, where a wrong PIN was refused and the PIN, this phone's identity, the PIN for receiving and the history stayed; "Forgot PIN?" read to its end in German with the largest text, upright and on its side, and left with "Cancel"; the app lock turned off and on again, with a restart after each; and this phone's name changed with the phone on its side and its own keyboard open, in German with the largest text. **On an Android emulator:** "Forgot PIN?" in German, English, Dutch and French with the largest text, upright and on its side, to its last word, where 0.1.8 cut it off on its side; the question for the name with the keyboard open, upright and on its side, with normal text and in German with the largest: the typed text stayed in sight, also when the phone was turned, and "Save" saved it; the menu of a received file on its side, to "Delete"; and 21 settings, all changed and still there after a new start. **Not tried:** sending to or receiving from another device.

### Fixed
- **With large text or the phone on its side, a question uses more of the screen and scrolls as a whole,** so that a long one can be read to its end. Buttons that don't fit beside each other stand under each other.
- With large text, the buttons beside the chosen files stand under the text instead of squeezing it.
- With large text, titles get more lines instead of ending in dots.
- **While you type in a question, the field stays in sight and the buttons come right after it.** Before, they were behind the keyboard, with large text and with the phone on its side.
- While a list is open at the bottom of the screen, the letters of the status bar follow a change between light and dark.

## v0.1.8 (2026-12-28)

Checked before this release was published, with test builds shrunk like the released ones, made-up files, without network permission and without a crash. **On an Android emulator, with SendCtrl really ended by Android each time:** two files and a text were picked, SendCtrl was ended while the file page was open, and one more file was picked: 0.1.7 kept only the last one, 0.1.8 had all three files in the same order and named the text. A file that was deleted meanwhile was named; a file that another app shared to SendCtrl was still there once; with a PIN on, the selection and that message were only shown after the PIN; turning the screen while the selection was being read kept it. With test commands in place of a second device: the selection was empty after everything was sent, and came back when one of two devices refused. **On a Samsung Galaxy S9:** with a PIN on, SendCtrl was ended while the file page was open and one more file was picked: the selection and the message with the names came only after the PIN, and after "Forgot PIN?" the selection was empty and stayed empty after a new start; updating from 0.1.7 with the app lock on, where this phone's identity, the PIN and the history stayed; your settings saved to a file while Android ended SendCtrl behind the file page; and when the settings couldn't be read, no new file was left and an earlier one stayed as it was. **Only in automatic tests:** a settings file that couldn't be written to its end. **Not tried again,** because nothing in them changed: turning the lock off and on, the fingerprint, languages, large text and the light theme. **Not tried:** sending to a real second device. **Known:** a transfer ends when Android closes SendCtrl, as before.

### Fixed
- **What you picked to send stays when Android closes SendCtrl in the background,** for example while you choose more files. Files that can no longer be read, and texts, are named so that you can pick them again. Before, only what you picked last was left.
- "Forgot PIN?" also clears what was picked to send.
- A settings file that couldn't be written to its end is deleted, not left half.

## v0.1.7 (2026-12-26)

Checked before this release was published, with test builds shrunk like the released ones, a made-up history and a receive PIN, without network permission and without a crash. **On a Samsung Galaxy S9:** updating from 0.1.6 with the app lock on, where this phone's identity, the receive PIN and the history stayed; a wrong PIN, after which every key looked as before; turning the lock off and on again with a restart after each, also with Cancel and Back tapped while it was being saved; typing four digits, turning the phone and finishing the PIN, in Dutch and German with large text; saving the settings to a file after Android had ended SendCtrl behind the file page; damaged settings, where the export said so, left no file and didn't change an earlier one; "Forgot PIN?" to the end; and the first page in German. It opened in 0.34 seconds instead of 0.45 (average of three starts). **On an Android emulator:** the update, the PIN pages and the export once more; the fingerprint, which now asks for the PIN first; the first page in Dutch and French; and the pages with large text and in the light theme. **Only in automatic tests:** a lock that can't be turned off because the app locks at that moment, and the message when not everything can be deleted. **Not tried:** sending to or receiving from another device, and a real fingerprint.

### Changed
- **Turning on fingerprint unlock asks for your PIN first.** That way nobody can add their own finger while the app happens to be open. If it is on already, nothing changes.

### Fixed
- **A settings file never holds the standard settings in place of yours.** That could happen when Android ended SendCtrl while you picked the file. Now SendCtrl waits until your settings have been read, and saves nothing and says so when they can't be.
- Turning the lock off is refused when the app locks at that same moment.
- Back and Cancel no longer leave a PIN page while your PIN is being checked or saved. The page says "Saving…" meanwhile.
- The PIN keys no longer move when a longer message comes or goes.
- With the phone on its side, the PIN keys are beside the title. Before, some or all of them were below the edge of the screen.
- The message when "Forgot PIN?" couldn't delete everything is short enough to be read whole.
- After a wrong PIN, some of the keys you had pressed lost their background.
- When your settings can't be read, saving them to a file says so and leaves no empty file behind.

## v0.1.6 (2026-12-25)

Checked before this release was published, on a Samsung Galaxy S9 with test builds shrunk like the released ones, a made-up history and a receive PIN, without network permission and without a crash: updating from 0.1.5 with the app lock on, where this phone's identity, the receive PIN and the history stayed; turning the lock off and on again; damaged settings, which 0.1.5 silently replaced by the standard ones, with receiving on, and this version says and keeps, with "Try again" and "Start over"; a damaged lock file, where the PIN still worked; and "Forgot PIN?" to the end. **Only in automatic tests:** a full storage, a lock that can't be turned off or reset because nothing can be saved, both lock files damaged, a change without a key, and choosing another folder. **Not tried:** sending to or receiving from another device, and a real fingerprint.

### Fixed
- **Settings that can't be read are no longer taken for the standard ones.** SendCtrl says so and lets you try again or start over. Until then SendCtrl hides itself in screenshots and recent apps and neither sends nor receives, because other devices would take your phone for another one, and nothing is written over the damaged file.
- **A damaged lock file no longer turns the app lock off.** SendCtrl keeps a second copy, and your PIN is checked with that. If both can't be read, the app stays locked.
- When the phone's secure storage gives no key for a change you made, SendCtrl says that the change is only in memory until it does.
- Choosing another folder for received files only lets go of the old one once the new one is saved.
- "Forgot PIN?" only turns the app lock off once everything it deletes is gone from the phone. When something can't be deleted, the lock stays on and SendCtrl says so.
- Turning the app lock off only counts once that is saved. When it can't be, the lock stays on, your PIN keeps working and SendCtrl says so.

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

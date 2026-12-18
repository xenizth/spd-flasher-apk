# Unisoc Tool — by Kryvexx

Android app around spd_dump for Unisoc / Spreadtrum phones. Works with root (su) or without.

Android app with buttons for the common Unisoc/Spreadtrum download-mode jobs:
flash an `.img`, erase `persist`, disable/enable verity (+ verification), back up
partitions, reboot modes, plus a custom-command box and a live log.

It bundles the vendored TomKing `spd_dump` from
https://github.com/Seuj09/Spd_dump_termux (`no-root/spd_dump`, pin f2fc779) and
libusb 1.0.27, compiled into the app. Android's `UsbManager` opens the phone
(OTG), and the file descriptor is handed to a forked `spd_dump` process
(`--usb-fd`). No root and no Termux needed.

## Build the APK (no Android Studio needed)

1. Create a new GitHub repository and push this folder to it (the
   `.github/workflows/build-apk.yml` file must be included).
2. Open the repo's **Actions** tab -> **Build APK** -> wait for the green check.
3. Open the run, download the artifact **Unisoc-Tool-apk**, unzip it and
   install `Unisoc Tool.apk` (allow "install unknown apps").

Two workflows are included (folder `.github/workflows/`, a hidden dot-folder):
`build-apk.yml` builds on every push; `release.yml` publishes an APK to the
Releases page when you push a tag such as `v1.0`.

Or locally with Android SDK 34 + NDK 26.3.11579264 + CMake 3.22.1:
`./gradlew assembleDebug` -> `app/build/outputs/apk/debug/Unisoc Tool.apk`.

## Use

1. Pick FDL1/FDL2 for your exact chip and enter their load addresses
   (or tap the Infinix UMS9230 example). `exec_addr` is only needed for the
   BROM signature-bypass route.
2. Tap an action. The app waits for the device (default 60 s): hold the
   download-mode key combo and plug in the OTG cable, then tap OK on the
   Android USB permission dialog.
3. Keep the screen on until it says finished.

What the buttons run (spd_dump syntax):

| Button | Commands after `fdl ... exec` |
| --- | --- |
| Flash image | `w <partition> <file>` |
| Erase persist | `[path <backups> r persist] e persist` |
| Remove FRP | `e frp` |
| Disable verity | `verity 0` (vbmeta flags byte = 1, hashtree only) |
| Disable verity + verification | `wov vbmeta 0x78 0x03000000` (vbmeta flags = 3) |
| Re-enable verity | `verity 1` |
| Back up partition | `path <backups> r <partition>` |
| Reboot buttons | `reset`, `reboot-recovery`, `reboot-fastboot`, `poweroff` |

Backups are written to the app's external files folder (path shown in the log);
use **Export backups** to copy them somewhere you can reach.

## Honest limitations

* Not tested on a phone. The native layer was compile-checked and linked, and the
  fork/pipe/exit and descriptor hand-off paths were run on a PC; the Android UI
  and the real USB path have not been run.
* **Reconnect (new).** If the phone drops off USB and comes back after FDL1 starts,
  the app now reconnects by itself: spd_dump notices the dead descriptor during
  the FDL1 CHECK_BAUD step, asks the app for a new one, the app waits for the
  Unisoc device to return (up to 90 s), asks for USB permission again if needed
  (tap OK, or tick "use by default" on the Android dialog so it is automatic),
  and hands the new descriptor to spd_dump, which carries on. It only reconnects
  during that FDL1 start window; if the cable is pulled mid-flash the session
  fails instead of resuming a half-written partition. The descriptor hand-off was
  tested on a PC; the USB side has not been tested on a real phone.
* The source repo says FDL2 / full flash success on the no-root path is **not
  proven yet**, so treat the first runs as experiments.
* A wrong loader/address or partition can brick the phone. Erasing `persist`
  loses calibration and MAC data; back it up first.
* No foreground service: do not leave the app during a flash.

## Licences

`app/src/main/cpp/spd_dump/` is vendored from TomKing062/spreadtrum_flash (see
NOTICE; check its upstream licence before distributing a built APK).
libusb is LGPL-2.1. `LICENSE-spdhost-repo.txt` is the MIT licence of the
Spd_dump_termux repo.


## New in this version
- **2.4, console search:** the Console has a search box with a match count, Prev and Next buttons, and an *Errors* button that jumps from one error line to the next. Matches are highlighted, and the console stops auto-scrolling while you are looking at a match.
- **2.4, operation history:** every finished session (backup, flash, restore, erase, reboot) is recorded with its time, result, duration and commands. Open it from the Console's save menu; you can share it or save it as a file.
- **2.4, partition browser:** a new Operations tile lists the partitions from the saved table. Tap one to back it up, or flash its image from Input Files.
- **2.4, critical backup:** "Back up IMEI, NV & persist" now includes persist, and checks every file against its checksum when the backup finishes.
- **2.4, device profiles:** partition sizes are saved per device profile. The Device tab shows when they were saved. Plugging in a phone selects the only saved profile automatically. The phone's model cannot be read over USB, so the app cannot tell which profile a phone really is.
- **2.4, flashing:** the confirmation shows the SHA-256 of every image, so you can compare it with the download page before anything is written.
- **2.4, settings:** the Settings dialog sets how many console logs to keep (5 to 200) and the reboot mode after an operation.
- **2.3, backup checksums:** each backup file gets a `<name>.bin.sha256` file when its session succeeds. *Restore* checks the chosen files first: files that no longer match are skipped, and files without a checksum (older backups) are restored only after a warning. Checksum files are hidden from the Files list, included in *Export backups*, and removed when their backup is deleted.
- **2.3, partition size check:** *Partition Table* saves the sizes it reads. *Flash Partitions* and *Flash firmware from .pac* refuse an image that does not fit its partition (spd_dump prints whole MiB, so one extra MiB is allowed). Without a saved table the check is skipped, and the confirmation says so.
- **2.3, first run and storage:** a one-time risk notice at the first start. The all-files prompt no longer appears at startup; use *Files > Allow access to SPD-FLASHER folder* to get shared backups.
- **2.3, crash log:** the About dialog has a *Crash log* button that shows the newest crash entries, with Share and Clear.
- **2.3, accessibility:** icon-only buttons have screen-reader labels and 48 dp touch targets.
- **FRP remove (new):** *Danger zone -> FRP* tile, types `e frp` after a typed-FRP confirmation to erase the Factory Reset Protection partition. If the device uses a different partition name, check *Partition Table* first.
- **Connection Mode** (Device tab): *No Root* (Android USB permission) or *Root* (su opens the USB node itself; experimental, untested).
- **Repartition** tile: pick a partition-list XML (`<Partition id="name" size="MB"/>`), it is validated like spd_dump does, then applied after a typed confirmation. Erases data.
- **Backups** go to `/storage/emulated/0/SPD-FLASHER` (needs "All files access"; falls back to the app folder).
- New logo / launcher icon: flash-chip mark (chip outline with a filled bolt, vector only), emojis replaced by flat Material Symbols-style vector icons, compact UI.
- **Bootloader unlock (new):** UMS9230 (T606/T616) devices. Guided flow on the
  Operations tab (*Danger zone -> Bootloader Unlock*): reads the stock
  `splloader` + `uboot`, patches them offline (ports of TomKing's `chsize` and
  `gen_spl-unlock` from the CVE-2022-38694_unlock_bootloader repo), flashes the
  UMS9230 unlock U-Boot (`fdl2-cboot.bin`, universal EMMC build, release 1.72),
  boots the patched SPL once so the unlock state is written, checks it
  (`read_part miscdata 8192 64`), then restores the loaders. Several download-mode
  reconnections; the phone does not boot normally until the last step.
- Loaders folder: `/storage/emulated/0/SPD-FLASHER/FDLS/<chipset>/<brand>/` (fdl1.bin, fdl2.bin), e.g. `FDLS/ums9230/infinix`.


## Credits
- `spd_dump` by TomKing062 and contributors; Termux `--usb-fd` variant from Seuj09/Spd_dump_termux.
- Bootloader unlock flow and the `chsize` / `gen_spl-unlock` patch steps are from
  TomKing062/CVE-2022-38694_unlock_bootloader (the bundled `fdl2-cboot.bin` loader is
  from its release 1.72); see the upstream repos before distributing a built APK.
- libusb 1.0.27 (LGPL-2.1).
- App by Kryvexx.

## Updating without a terminal
- Upload a file named `update.zip` (the project zip) to the repo with GitHub's **Add file -> Upload files**.
  The *Apply update zip* workflow unpacks it, commits, and starts the build.
- To publish a release without tags: **Actions -> Release APK -> Run workflow**, type a tag such as `v2.1`.
- Files under `.github/workflows` are not changed by update.zip (GitHub does not allow that); push those from a terminal.

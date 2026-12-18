package com.spdflasher;

import android.app.Activity;
import androidx.appcompat.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.content.pm.PackageManager;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.textfield.TextInputLayout;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Part of the main screen. Calls back into MainActivity through host. */
final class UnlockFlow {
    private final MainActivity host;

    UnlockFlow(MainActivity host) { this.host = host; }

    /** The unlock U-Boot (fdl2-cboot), TomKing's UMS9230 universal EMMC build, release 1.72. */
    static final String FDL2_CBOOT_SHA256 =
            "7e047dc508911f02d6d9f56f0fb3cec1d4067be55e9ffb3bb65e372b9d3ebdf6";

    /** The bundled Infinix UMS9230 download loader (fdl2-dl). */
    static final String FDL2_DL_SHA256 =
            "dd51088b4a43a3d18b52ebf9cbf215eec8a133892f18e38d2e83bc9ed253e819";

    File unlockWork(String n) { return new File(host.workDir, n); }

    File unlockDump(String n) { return new File(host.backupDir, n); }

    void opUnlock() {
        if (host.busy) { host.toast("A session is running"); return; }
        String problem = host.tabDevice.profileProblem();
        if (problem != null) { host.toast(problem); return; }
        if (!"ums9230".equals(host.chipId)) {
            host.toast("Bootloader unlock needs a UMS9230 (T606/T616) profile - the bundled unlock loader is a UMS9230 build.");
            return;
        }
        String msg = "Patch-and-flash method by TomKing062 (CVE-2022-38694), the same developer as the bundled spd_dump.\n\n"
                + "What happens:\n"
                + "1. Back up the stock splloader and uboot, then erase SPL - the phone will only enter download mode until the last step.\n"
                + "2. The SPL is patched offline: its signature check is NOP-ed out.\n"
                + "3. A modified U-Boot (cboot) is flashed to uboot and booted once through the patched SPL; it writes the unlock state.\n"
                + "4. The unlock state is checked (miscdata), then stock loaders go back and misc is wiped.\n"
                + "Writing the patched SPL back keeps the signature bypass (that is what makes the unlock permanent).\n\n"
                + "Optional: on the next screen you can import your own splloader and unlock U-Boot, if the automatic\n"
                + "patch or the bundled universal cboot does not fit your device.\n\n"
                + "Warnings: the phone will NOT boot normally until step 4 finishes; keep the cable and this screen handy. A wrong\n"
                + "loader or partition can brick the phone. Back up persist and NV data first (Operations tab). Follow the prompts\n"
                + "between the download-mode reconnections.";
        host.confirmTyped("Unlock bootloader (UMS9230)", msg, "UNLOCK", this::unlockLoaders);
    }

    void unlockFail(String step, final Runnable retry) {
        Ui.dialog(host).setTitle("Unlock step failed")
                .setMessage("The '" + step + "' step failed - details are in the Console.\n\n"
                        + "The phone may be download-mode-only right now: it does not boot normally until the restore step runs. "
                        + "You can retry this step, or stop here and re-run 'Bootloader unlock' later (any earlier dumps get overwritten).")
                .setNegativeButton("Stop the unlock", null)
                .setPositiveButton("Retry", (d, w) -> retry.run()).show();
    }

    TextView unlockSplLabel, unlockUbLabel;

    View unlockSplClear, unlockUbClear;

    File customSplFile() { return new File(host.workDir, "unlock-spl-custom.bin"); }

    File customUbFile() { return new File(host.workDir, "unlock-uboot-custom.bin"); }

    String loaderState(boolean spl) {
        File f = spl ? customSplFile() : customUbFile();
        return f.isFile() ? f.getName() + "  ·  " + MainActivity.sizeText(f.length()) + "  (your file)"
                : "Automatic";
    }

    /** Lets the user bring their own splloader / unlock U-Boot, so the flow does not depend on the device dump or the bundled universal cboot. */
    void unlockLoaders() {
        LinearLayout box = host.dialogBox(loaderRow("SPL loader", true), loaderRow("U-Boot for the unlock step", false));
        box.addView(Ui.text(host, "SPL loader: what gets patched and booted. Import a DHTB splloader (e.g. dumped from another phone or "
                + "updated firmware) - if it ships already patched, it is used as-is.\n"
                + "U-Boot: replaces the bundled UMS9230 universal EMMC cboot in the flash step - useful for UFS storage or matching firmware.\n"
                + "Leave both automatic to use the phone dump + bundled cboot.",
                13, Ui.MUTED, false), Ui.fullLp(host, 4, 0));
        AlertDialog dlg = Ui.dialog(host).setTitle("Unlock loaders")
                .setView(box)
                .setNegativeButton("Stop the unlock", null)
                .setPositiveButton("Start unlock", (d, w) -> unlockStageBackup()).create();
        // clear the row-label references once the prompt is gone
        dlg.setOnDismissListener(d -> {
            unlockSplLabel = null; unlockUbLabel = null;
            unlockSplClear = null; unlockUbClear = null;
        });
        dlg.show();
        Ui.styleDialog(dlg);
    }

    LinearLayout loaderRow(String title, final boolean spl) {
        LinearLayout row = Ui.hbox(host);
        LinearLayout mid = Ui.vbox(host);
        mid.addView(Ui.text(host, title, 14, Ui.TEXT, true));
        TextView state = Ui.ellipsized(Ui.text(host, loaderState(spl), 12, Ui.ACCENT, false), 2);
        if (spl) unlockSplLabel = state; else unlockUbLabel = state;
        mid.addView(state);
        row.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView imp = Ui.outlineButton(host, "Import", v -> {
            host.haptic(v);
            host.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*"), spl ? MainActivity.REQ_UNLOCK_SPL : MainActivity.REQ_UNLOCK_UBOOT);
        });
        row.addView(imp, Ui.wrapLp(host, 0, 0, 6, 0));
        File f = spl ? customSplFile() : customUbFile();
        View clr = Ui.iconButton(host, Icons.CLOSE, Ui.MUTED, v -> { f.delete(); refreshUnlockRows(); });
        clr.setVisibility(f.isFile() ? View.VISIBLE : View.GONE);
        if (spl) unlockSplClear = clr; else unlockUbClear = clr;
        row.addView(clr);
        return row;
    }

    void refreshUnlockRows() {
        if (unlockSplLabel != null) unlockSplLabel.setText(loaderState(true));
        if (unlockUbLabel != null) unlockUbLabel.setText(loaderState(false));
        if (unlockSplClear != null) unlockSplClear.setVisibility(customSplFile().isFile() ? View.VISIBLE : View.GONE);
        if (unlockUbClear != null) unlockUbClear.setVisibility(customUbFile().isFile() ? View.VISIBLE : View.GONE);
    }

    void importUnlockFile(final Uri uri, final boolean spl) {
        final File dest = spl ? customSplFile() : customUbFile();
        new Thread(() -> {
            try {
                long size = host.querySize(uri);
                if (size <= 0 || size > 16 << 20) { host.main.post(() -> host.toast("That file does not look like a loader")); return; }
                host.copy(uri, dest, size);
                if (spl && !isDhtb(dest)) {
                    host.main.post(() -> { dest.delete(); refreshUnlockRows(); host.toast("SPL loader must be sprd trusted firmware (DHTB header)"); });
                    return;
                }
            } catch (IOException e) {
                host.main.post(() -> host.toast("Import failed: " + e.getMessage()));
                return;
            }
            host.main.post(() -> {
                host.log("Imported " + (spl ? "custom SPL loader" : "custom unlock U-Boot") + ": " + dest.getName() + "\n");
                refreshUnlockRows();
            });
        }, "import-unlock").start();
    }

    static boolean isDhtb(File f) {
        try (InputStream in = new FileInputStream(f)) {
            return in.read() == 'D' && in.read() == 'H' && in.read() == 'T' && in.read() == 'B';
        } catch (IOException e) {
            return false;
        }
    }

    void unlockStageBackup() {
        for (String n : new String[]{"spl-unlock.bin", "u-boot-spl-16k-sign.bin", "uboot_bak.bin",
                "fdl2-cboot.bin", "miscdata-unlock-stamp.bin", "misc-wipe.bin"})
            unlockWork(n).delete();
        List<String> a = MainActivity.list("path", host.backupDir.getAbsolutePath(),
                "r", "splloader",
                "r", "uboot",
                "path", host.workDir.getAbsolutePath(),
                "e", "splloader",
                "e", "splloader_bak");
        host.sessionDone = ok -> { if (ok) unlockPatch(); else unlockFail("backup+erase SPL", this::unlockStageBackup); };
        host.startSessionFull(host.buildSessionArgs(a, 0, true));
    }

    void unlockPatch() {
        final File splDump = unlockDump("splloader.bin"), ubootDump = unlockDump("uboot.bin");
        final File customSpl = customSplFile();
        final boolean useCustomSpl = customSpl.isFile();
        final File splSrc = useCustomSpl ? customSpl : splDump;
        final File splUnlock = unlockWork("spl-unlock.bin"), splSign = unlockWork("u-boot-spl-16k-sign.bin");
        final File ubootBak = unlockWork("uboot_bak.bin");
        host.status("Patching loaders...");
        host.append("Patching the loaders offline...\n" + (useCustomSpl ? "SPL source: custom file " + customSpl.getName() + "\n"
                : "SPL source: splloader dump from the phone\n"));
        new Thread(() -> {
            final Unlocker.SplResult r;
            final String ubNote;
            try {
                byte[] spl = MainActivity.readAll(splSrc);
                Unlocker.SplResult res = Unlocker.genSplUnlock(spl);
                if (res.patches == 0 && !res.alreadySized) res = Unlocker.genSplUnlockLegacy(spl);
                r = res;
                byte[] ub = Unlocker.chsize(MainActivity.readAll(ubootDump));
                MainActivity.writeAll(ubootBak, ub);
                ubNote = String.format(Locale.US, "%d bytes", ub.length);
                MainActivity.writeAll(splUnlock, r.data);
                MainActivity.writeAll(splSign, r.data);
            } catch (Exception e) {
                host.main.post(() -> unlockFail("patch (" + e.getMessage() + ")", this::unlockStageBackup));
                return;
            }
            host.main.post(() -> {
                final int sites = r.patches;
                host.append("splloader: patched to " + r.data.length + " bytes, " + sites + " signature site(s) NOP-ed"
                        + (r.alreadySized ? " (image already real-sized - " + (useCustomSpl ? "imported file" : "dumped SPL")
                        + " looks odd)" : "") + "\n"
                        + "uboot: trimmed to " + ubNote + " total for the restore copy\n");
                if (r.alreadySized || sites == 0) {
                    if (useCustomSpl) {
                        host.append("Custom splloader has no patch sites - using it as-is, assuming it already ships patched.\n");
                    } else {
                        unlockFail("patch (no signature-check site found - wrong device firmware?)", this::unlockStageBackup);
                        return;
                    }
                }
                unlockStageErase();
            });
        }, "unlock-patch").start();
    }

    void unlockStageErase() {
        Ui.dialog(host).setTitle("Step 2/5 - confirm loaders erased")
                .setMessage("Loaders patched.\n\nUnplug the phone, put it back into download mode (key combo while plugging the cable) and keep it connected.\n\n"
                        + "This session erases splloader and splloader_bak once more, then reboots the phone into download mode again.")
                .setNegativeButton("Stop the unlock", null)
                .setPositiveButton("Continue", (d, w) -> {
                    host.sessionDone = ok -> { if (ok) unlockStageCboot(); else unlockFail("erase SPL", this::unlockStageErase); };
                    host.startSessionFull(host.buildSessionArgs(MainActivity.list("e", "splloader", "e", "splloader_bak"), 0, true));
                }).show();
    }

    void unlockStageCboot() {
        final File customUb = customUbFile();
        final File cboot;
        if (customUb.isFile()) {
            cboot = customUb;
            host.append("Custom unlock U-Boot: " + customUb.getName() + " (" + MainActivity.sizeText(customUb.length()) + ") - bundled cboot skipped\n");
        } else {
            cboot = unlockWork("fdl2-cboot.bin");
            if (!prepareCboot(cboot)) return;
        }
        Ui.dialog(host).setTitle("Step 3/5 - flash modified U-Boot")
                .setMessage(customUb.isFile()
                        ? "Writes YOUR U-Boot (" + customUb.getName() + ", " + MainActivity.sizeText(customUb.length())
                        + ") into the uboot partition, then reboots.\n\n"
                        + "This file is used exactly as provided - check it is an UMS9230 build for your storage type (EMMC/UFS) "
                        + "and that 'size_part uboot' fits it.\n\nUnplug the phone and enter download mode again before continuing."
                        : "Writes the UMS9230 unlock U-Boot (fdl2-cboot, universal EMMC build) into the uboot partition, then reboots.\n\n"
                        + "If your storage is UFS (not EMMC) this build may not fit - check 'size_part uboot' against "
                        + MainActivity.sizeText(cboot.length()) + " or stop.\n\nUnplug the phone and enter download mode again before continuing.")
                .setNegativeButton("Stop the unlock", null)
                .setPositiveButton("Continue", (d, w) -> {
                    host.sessionDone = ok -> { if (ok) unlockStageUnlock(1); else unlockFail("flash cboot", this::unlockStageCboot); };
                    host.startSessionFull(host.buildSessionArgs(MainActivity.list("w", "uboot", cboot.getAbsolutePath()), 0, true));
                }).show();
    }

    boolean prepareCboot(File out) {
        try {
            host.assetCopy("fdl/ums9230/fdl2-cboot.bin", out);
        } catch (IOException e) {
            host.toast("Could not unpack the unlock loader: " + e.getMessage());
            return false;
        }
        try {
            if (!FDL2_CBOOT_SHA256.equals(host.tabOps.fileSha256(out))) {
                out.delete();
                host.toast("fdl2-cboot failed its integrity check - not running");
                return false;
            }
        } catch (Exception e) {
            host.toast("Could not validate fdl2-cboot: " + e.getMessage());
            return false;
        }
        return true;
    }

    void unlockStageUnlock(final int attempt) {
        final File splUnlock = unlockWork("spl-unlock.bin");
        if (!splUnlock.isFile()) { unlockFail("unlock boot (patched SPL missing)", this::unlockStageBackup); return; }
        final String a1 = host.tabDevice.addr("fdl1");
        if (!MainActivity.ADDR.matcher(a1).matches()) { host.toast("Invalid FDL1 address in the Device tab"); return; }
        Ui.dialog(host).setTitle("Step 4/5 - run the unlock" + (attempt > 1 ? " (try " + attempt + ")" : ""))
                .setMessage("Unplug the phone and enter download mode again.\n\n"
                        + "The app sends the PATCHED SPL to RAM and then just waits. Watch the console: as soon as the download finishes, UNPLUG the USB cable.\n"
                        + "The patched SPL then boots the modified U-Boot from the uboot partition, which writes the unlock state. The session ends "
                        + "when the cable is pulled ('device removed, exiting').\n\nThis may need to run twice - you get another try next.")
                .setNegativeButton("Stop the unlock", null)
                .setPositiveButton("Send patched SPL", (d, w) -> {
                    List<String> args = new ArrayList<>();
                    args.add("--verbose"); args.add("1");
                    String exec = host.hexMode == 0 ? host.tabDevice.addr("exec") : host.hexMode == 1 ? host.tabDevice.addr("alt") : "";
                    if (!exec.isEmpty()) {
                        if (!MainActivity.ADDR.matcher(exec).matches()) { host.toast("Invalid exec_addr in the Device tab"); return; }
                        args.add("exec_addr"); args.add(exec);
                    }
                    args.add("fdl"); args.add(splUnlock.getAbsolutePath()); args.add(a1);
                    host.sessionDone = ok -> {
                        if (ok) {
                            Ui.dialog(host).setTitle("Unlock boot ran")
                                    .setMessage("The session ended (cable pulled). The modified U-Boot should have written the unlock state.\n\n"
                                            + "Run it once more (\"may need twice\"), or check whether the phone is unlocked now (step 5).")
                                    .setNegativeButton("Run again", (d2, w2) -> unlockStageUnlock(attempt + 1))
                                    .setPositiveButton("Check state", (d2, w2) -> unlockStageCheck()).show();
                        } else {
                            unlockFail("unlock boot", () -> unlockStageUnlock(attempt));
                        }
                    };
                    host.startSessionFull(args);
                }).show();
    }

    void unlockStageCheck() {
        Ui.dialog(host).setTitle("Step 5/5 - check unlock state")
                .setMessage("Unplug the phone and enter download mode again.\n\n"
                        + "The app reads the unlock-state stamp (miscdata, offset 8192, 64 bytes). All zeros = still locked; otherwise the phone reports unlocked.")
                .setNegativeButton("Stop the unlock", null)
                .setPositiveButton("Continue", (d, w) -> {
                    final File stamp = unlockWork("miscdata-unlock-stamp.bin");
                    stamp.delete();
                    host.sessionDone = ok -> { if (ok) unlockCheckResult(); else unlockFail("state check", this::unlockStageCheck); };
                    host.startSessionFull(host.buildSessionArgs(
                            MainActivity.list("read_part", "miscdata", "8192", "64", stamp.getAbsolutePath()), 0, true));
                }).show();
    }

    void unlockCheckResult() {
        final File stamp = unlockWork("miscdata-unlock-stamp.bin");
        boolean unlocked;
        String preview;
        try {
            byte[] b = MainActivity.readAll(stamp);
            unlocked = !Unlocker.stampAllZero(b, 64);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(32, b.length); i++) sb.append(String.format(Locale.US, "%02X", 0xFF & b[i]));
            preview = sb.toString();
        } catch (IOException e) {
            host.toast("Could not read the state dump: " + e.getMessage());
            return;
        }
        if (unlocked) {
            Ui.dialog(host).setTitle("Bootloader state: UNLOCKED")
                    .setMessage("The 64-byte state at miscdata offset 8192 is populated (starts with: "
                            + preview + ").\n\nLast step: restore the loaders and wipe misc so the phone boots normally.")
                    .setNegativeButton("Stop the unlock", null)
                    .setPositiveButton("Continue", (d, w) -> unlockStageRestore()).show();
        } else {
            Ui.dialog(host).setTitle("Bootloader state: still locked")
                    .setMessage("The state stamp is all zeros. Run the unlock boot again (step 4) - the state write may need to run twice.")
                    .setNegativeButton("Stop the unlock", null)
                    .setPositiveButton("Run unlock again", (d, w) -> unlockStageUnlock(1)).show();
        }
    }

    void unlockStageRestore() {
        final File splSign = unlockWork("u-boot-spl-16k-sign.bin"), ubootBak = unlockWork("uboot_bak.bin");
        final File bcb = host.tabOps.prepareWipeBcb();
        if (!splSign.isFile() || !ubootBak.isFile() || bcb == null) {
            host.toast("Restore files missing - run the unlock flow again");
            return;
        }
        List<String> a = MainActivity.list("path", host.backupDir.getAbsolutePath(), "r", "boot",
                "path", host.workDir.getAbsolutePath(),
                "w", "splloader", splSign.getAbsolutePath(),
                "w", "uboot", ubootBak.getAbsolutePath(),
                "w", "misc", bcb.getAbsolutePath());
        host.confirmTyped("Finish unlock: flash loaders back",
                "Writes the patched SPL to splloader, the stock uboot backup to uboot, and the recovery wipe to misc, then reboots.\n\n"
                        + "The patched SPL keeps the signature bypass, so the phone boots normally with the bootloader reported "
                        + "unlocked. OTA updates and warranty may stop working - keep the backups in Backup Files.",
                "RESTORE", () -> {
                    host.sessionDone = ok -> {
                        if (ok) unlockFinished();
                        else unlockFail("restore", this::unlockStageRestore);
                    };
                    host.startSessionFull(host.buildSessionArgs(a, 0, true));
                });
    }

    void unlockFinished() {
        host.append("\nBootloader unlock finished. splloader.bin and uboot.bin stay in Backup Files for a future relock.\n\n");
        Ui.dialog(host).setTitle("Bootloader unlock finished")
                .setMessage("The phone reboots now and should boot normally while reporting an unlocked bootloader.\n\n"
                        + "Keep the backups (splloader.bin and uboot.bin in Backup Files) in case something breaks.\n"
                        + "OTA updates may not install anymore from now on.")
                .setPositiveButton("Close", null).show();
    }
}

package com.spdflasher;

import java.io.IOException;
import java.util.Map;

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
final class OperationsTab {
    private final MainActivity host;

    OperationsTab(MainActivity host) { this.host = host; }

    void renderOps() {
        if (host.opsBox == null) return;
        host.opsBox.removeAllViews();
        host.opsBox.addView(Ui.text(host, "Operations", 20, Ui.TEXT, true), Ui.fullLp(host, 6, 0));
        host.opsBox.addView(Ui.text(host, "Tap an operation to run it. Plug the phone in after you tap.", 13, Ui.MUTED, false),
                Ui.fullLp(host, 4, 12));

        String problem = host.tabDevice.profileProblem();
        if (problem != null) {
            host.opsBox.addView(Ui.banner(host, Icons.WARNING, problem, Ui.RED_BANNER, Ui.RED_TEXT), Ui.fullLp(host, 0, 12));
        }

        Ui.Card opts = Ui.card(host, Ui.CARD);
        opts.addView(Ui.text(host, "Hex Mode (exec_addr)", 14, Ui.TEXT, true));
        opts.addView(Ui.text(host, "Which exec_addr from the Device tab is sent before FDL1. Standard and Alternate use "
                + "their own address; None sends no exec_addr. Only needed for the BROM signature-bypass route.",
                12, Ui.MUTED, false), Ui.fullLp(host, 2, 0));
        ChipGroup hex = Ui.chipGroup(host);
        for (int i = 0; i < MainActivity.HEX_LABELS.length; i++) {
            final int idx = i;
            hex.addView(Ui.chip(host, MainActivity.HEX_LABELS[i], i == host.hexMode, v -> { host.hexMode = idx; host.savePrefs(); renderOps(); }));
        }
        opts.addView(hex, Ui.fullLp(host, 8, 0));
        opts.addView(Ui.divider(host), Ui.lp(host, ViewGroup.LayoutParams.MATCH_PARENT, 1, 0, 14, 0, 14));
        opts.addView(Ui.text(host, "Reboot Mode After Execution", 14, Ui.TEXT, true));
        ChipGroup rb = Ui.chipGroup(host);
        for (int i = 0; i < MainActivity.REBOOT_LABELS.length; i++) {
            final int idx = i;
            rb.addView(Ui.chip(host, MainActivity.REBOOT_LABELS[i], i == host.rebootMode, v -> { host.rebootMode = idx; host.savePrefs(); renderOps(); }));
        }
        opts.addView(rb, Ui.fullLp(host, 8, 0));
        host.opsBox.addView(opts, Ui.fullLp(host, 0, 12));

        Tile[] tiles = {
                new Tile(Icons.BOLT, "FLASH", 0, "Flash Partitions", "Write every image in Input Files to its partition", this::opFlash),
                new Tile(Icons.DOWNLOAD, "PAC", 0, "Flash PAC Firmware", "Flash a ResearchDownload .pac package you pick (prompt asks to type continue)", this::opPac),
                new Tile(Icons.CLIPBOARD, "INFO", 0, "Partition Table", "Connect and list the phone's partitions (read-only)", this::opTable),
                new Tile(Icons.FOLDER, "BROWSE", 0, "Partition Browser", "Pick a partition from the saved table to back it up or flash its image", this::opBrowser),
                new Tile(Icons.BOX, "BACKUP", 0, "Backup Partitions", "Dump chosen partitions to Backup Files", this::opBackup),
                new Tile(Icons.SIGNAL, "IMEI", 0, "Back up IMEI, NV & persist", "Dump miscdata, prodnv, modem NV and persist, then check each file's checksum", this::opBackupNv),
                new Tile(Icons.REFRESH, "RESTORE", 0, "Restore Backup", "Write backed-up .bin files back to the phone", this::opRestore),
                new Tile(Icons.TRASH, "WIPE", 0, "Wipe Userdata", "Factory reset through recovery on the next boot", this::opWipe),
                new Tile("A", "SLOT A", 1, "Slot A (SPD)", "Switch the active boot slot to A", () -> opSlot("a")),
                new Tile("B", "SLOT B", 1, "Slot B (SPD)", "Switch the active boot slot to B", () -> opSlot("b")),
                new Tile(Icons.UNLOCK, "AVB 0", 1, "Disable Verity", "verity 0: turn off dm-verity in vbmeta", this::opVerity),
                new Tile(Icons.SHIELD, "AVB 3", 1, "Disable Verification", "Turn off verity and verification in vbmeta", this::opVerityAll),
                new Tile(Icons.LOCK, "AVB 1", 1, "Enable Verity", "verity 1: turn dm-verity back on", this::opVerityOn),
                new Tile(Icons.ERASER, "ERASE", 2, "Erase Persist", "Wipe the persist partition (backup offered)", this::opErasePersist),
                new Tile(Icons.KEY, "FRP", 2, "Remove FRP Lock", "Erase the frp partition (optionally the FRP block in persist) so Factory Reset Protection is cleared", this::opEraseFrp),
                new Tile(Icons.GRID, "REPART", 2, "Repartition", "Apply a partition-list XML you choose (erases all data)", this::opRepartition),
                new Tile(Icons.UNLOCK, "UNLOCK BL", 2, "Bootloader Unlock", "Patch stock SPL + uboot and flash them (CVE-2022-38694, UMS9230)", host.tabUnlock::opUnlock),
                new Tile(Icons.WRENCH, "RECOVERY", 3, "Reboot Recovery", "Reboot the device into recovery", () -> opReboot(1)),
                new Tile(Icons.BOLT, "FASTBOOT", 3, "Reboot Fastboot", "Reboot the device into fastbootd", () -> opReboot(2)),
                new Tile(Icons.POWER, "POWER", 3, "Power Off Device", "Shut the device down", () -> opReboot(3)),
                new Tile(Icons.TERMINAL, "CLI", 4, "Custom spd_dump", "Type your own spd_dump commands", this::opCustom),
        };
        host.tileIndex = 0;
        String[] secNames = {"Flash & data", "Boot & security", "Danger zone", "Device control", "Advanced"};
        int cols = Ui.tileColumns(host);
        for (int s = 0; s < secNames.length; s++) {
            List<Tile> inSec = new ArrayList<>();
            for (Tile t : tiles) if (t.kind == s) inSec.add(t);
            if (inSec.isEmpty()) continue;
            host.opsBox.addView(Ui.section(host, secNames[s], SECTION_COLORS[s]), Ui.fullLp(host, 14, 8));
            for (int a = 0; a < inSec.size(); a += cols) {
                LinearLayout row = Ui.hbox(host);
                row.setBaselineAligned(false);
                for (int k = 0; k < cols; k++) {
                    View v = a + k < inSec.size() ? tileView(inSec.get(a + k)) : new View(host);
                    row.addView(v, tileLp(k == 0, k == cols - 1));
                }
                host.opsBox.addView(row, Ui.fullLp(host, 0, 8));
            }
        }
    }

    static final int[] SECTION_COLORS = {0xFF5CCFE8, 0xFFE58FE0, 0xFFFF8A5A, 0xFF7ADC96, 0xFFF2CE7B};

    static final class Tile {
        final int icon;            // flat vector icon kind, 0 if the tile shows a letter
        final String glyph, tag, title, desc;
        final int kind;
        final Runnable action;
        Tile(int icon, String tag, int kind, String title, String desc, Runnable action) {
            this.icon = icon; this.glyph = null; this.tag = tag; this.kind = kind; this.title = title;
            this.desc = desc; this.action = action;
        }
        Tile(String glyph, String tag, int kind, String title, String desc, Runnable action) {
            this.icon = 0; this.glyph = glyph; this.tag = tag; this.kind = kind; this.title = title;
            this.desc = desc; this.action = action;
        }
    }

    LinearLayout.LayoutParams tileLp(boolean first, boolean last) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        p.leftMargin = host.dp(first ? 0 : 5);
        p.rightMargin = host.dp(last ? 0 : 5);
        return p;
    }

    /** One operation tile: a clickable Material 3 card with icon, tag, title and description. */
    View tileView(final Tile t) {
        final int accent = SECTION_COLORS[t.kind];
        Ui.Card card = Ui.card(host, Ui.mix(Ui.CARD, accent, 0.18f), 26, 12);
        card.setClickable(true);
        card.setOnClickListener(v -> { host.haptic(v); if (ready()) t.action.run(); });
        card.setOnTouchListener((v, ev) -> {
            if (!host.animOn()) return false;
            int a = ev.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90).start();
            else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL)
                v.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
            return false;
        });
        if (host.animateTiles) {
            card.setAlpha(0f);
            card.setTranslationY(host.dp(18));
            card.animate().alpha(1f).translationY(0f).setStartDelay(Math.min(host.tileIndex++, 14) * 28L).setDuration(260).start();
        }
        LinearLayout top = Ui.hbox(host);
        top.addView(t.icon != 0
                ? Ui.iconBox(host, t.icon, Ui.mix(Ui.CARD, accent, 0.24f), accent, 40)
                : Ui.iconBox(host, t.glyph, Ui.mix(Ui.CARD, accent, 0.24f), accent, 40));
        top.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1f));
        top.addView(Ui.badge(host, t.tag, accent, Ui.mix(Ui.CARD, accent, 0.16f)));
        card.addView(top);
        card.addView(Ui.ellipsized(Ui.text(host, t.title, 15, Ui.TEXT, true), 1), Ui.fullLp(host, 10, 0));
        card.addView(Ui.ellipsized(Ui.mono(host, t.desc, 11, Ui.MUTED), 3), Ui.fullLp(host, 3, 0));
        return card;
    }

    /** Common gate for every operation tile. */
    boolean ready() {
        if (host.busy) { host.toast("A session is already running - see the Console tab"); return false; }
        String p = host.tabDevice.profileProblem();
        if (p != null) { host.toast(p); return false; }
        for (String k : new String[]{"fdl1", "fdl2"})
            if (!MainActivity.ADDR.matcher(host.tabDevice.addr(k)).matches()) { host.toast("Invalid " + k + " address"); return false; }
        return true;
    }

    void opTable() {
        host.confirm("Read partition table?", "Connects to the phone and lists its partitions. Nothing is written. "
                + "The sizes are saved so that flashes can be checked against them.", "Run", () -> {
            host.sessionDone = ok -> { if (ok) savePartitionTable(host.lastSessionText); };
            host.startSession(MainActivity.list("p"), host.rebootMode);
            host.sessionDone = null;   // startSession did not start a session (for example, the settings were invalid)
        });
    }

    /** Saves the sizes from a finished partition listing. An empty result leaves the saved table unchanged. */
    void savePartitionTable(String text) {
        if (host.sizesFile() == null) { host.log("Select a device profile first - sizes are saved per profile.\n"); return; }
        Map<String, Long> table = PartitionTable.parse(text);
        if (table.isEmpty()) {
            host.log("Partition table: no partition lines found, so the saved sizes were not changed.\n");
            return;
        }
        try {
            PartitionTable.save(host.sizesFile(), table);
            host.log("Saved the sizes of " + table.size() + " partitions for the flash size check.\n");
        } catch (IOException e) {
            host.log("Could not save the partition sizes: " + e.getMessage() + "\n");
        }
    }

    /** Partition sizes from the last Partition Table run (empty when there is none). */
    Map<String, Long> savedSizes() {
        File sf = host.sizesFile();
        return sf == null ? new java.util.LinkedHashMap<String, Long>() : PartitionTable.load(sf);
    }

    /** Extra text for a confirmation when there is no size table to check against. */
    String sizeNote(Map<String, Long> sizes) {
        return sizes.isEmpty()
                ? "\n\nNo partition sizes saved yet, so image sizes were not checked. Run Partition Table first (Operations tab)."
                : "";
    }

    /** Refuses a write whose image would not fit its partition. Nothing is written. */
    void refuseOversize(String problems) {
        Ui.dialog(host).setTitle("Image too big for its partition")
                .setMessage(problems + "\nNothing was flashed. Use an image that fits, or read the partition table again if the phone changed.")
                .setPositiveButton("OK", null).show();
    }

    void opFlash() {
        File[] files = host.inputDir.listFiles();
        if (files == null || files.length == 0) { host.toast("Add images in Files > Input Files first"); return; }
        Arrays.sort(files);
        flashImages(Arrays.asList(files));
    }

    /**
     * Confirms, then writes the given images. Each file name must be a partition name. The SHA-256 of every image is
     * worked out on a worker thread first and shown in the confirmation, so it can be compared with the download page.
     */
    void flashImages(List<File> files) {
        final Map<String, Long> sizes = savedSizes();
        final List<String> actions = new ArrayList<>();
        final List<File> use = new ArrayList<>();
        final StringBuilder listing = new StringBuilder();
        StringBuilder tooBig = new StringBuilder();
        boolean risky = false, touchesNv = false;
        List<String> targets = new ArrayList<>();
        for (File f : files) {
            if (!f.isFile()) continue;
            String part = MainActivity.partFromName(f.getName());
            if (part == null) { listing.append("skip  ").append(f.getName()).append(" (name is not a partition)\n"); continue; }
            if (f.length() == 0) { listing.append("skip  ").append(f.getName()).append(" (file is empty)\n"); continue; }
            String problem = PartitionTable.sizeProblem(sizes, part, f.length());
            if (problem != null) tooBig.append(problem).append('\n');
            listing.append(f.getName()).append("  ->  ").append(part).append("  (")
                    .append(MainActivity.sizeText(f.length())).append(")\n");
            actions.add("w"); actions.add(part); actions.add(f.getAbsolutePath());
            use.add(f);
            targets.add(part);
            if (MainActivity.RISKY.contains(part.toLowerCase(Locale.US))) risky = true;
            if (isNvPartition(part)) touchesNv = true;
        }
        if (actions.isEmpty()) { host.toast("No usable images: names must match partitions (boot.img -> boot) and files must not be empty"); return; }
        if (tooBig.length() > 0) { refuseOversize(tooBig.toString()); return; }
        final String warn = backupWarning(targets, touchesNv) + sizeNote(sizes);
        final boolean critical = risky;
        final int exit = host.rebootMode;
        host.status("Checking image checksums...");
        new Thread(() -> {
            StringBuilder hashes = new StringBuilder();
            for (File f : use) {
                String h;
                try {
                    h = BackupIntegrity.sha256(f);
                } catch (IOException e) {
                    h = "could not be read (" + e.getMessage() + ")";
                }
                hashes.append(f.getName()).append('\n').append("   SHA-256 ").append(h).append('\n');
            }
            final String shown = hashes.toString();
            host.main.post(() -> {
                host.status("");
                String msg = listing + "\nSHA-256 of each image (compare with the download page):\n" + shown
                        + "\nThe old contents of these partitions are overwritten." + warn;
                if (critical) {
                    host.confirmTyped("Flash critical partition", msg + "\nAt least one target is critical or holds unique device data. A bad write can brick the phone.",
                            "FLASH", () -> host.startSession(actions, exit));
                } else {
                    host.confirm("Flash partitions?", msg, "Flash", () -> host.startSession(actions, exit));
                }
            });
        }, "flash-hash").start();
    }

    /** True for partitions that store the IMEI or other modem calibration/NV data. */
    static boolean isNvPartition(String part) {
        String p = part.toLowerCase(Locale.US);
        return p.equals("miscdata") || p.contains("nv");
    }

    /** The names in {@code parts} that have no &lt;name&gt;.bin (or other extension) in Backup Files yet. */
    List<String> missingBackups(List<String> parts) {
        Set<String> have = new HashSet<>();
        for (File f : host.listFiles(host.backupDir)) {
            String n = f.getName().toLowerCase(Locale.US);
            int dot = n.lastIndexOf('.');
            have.add(dot > 0 ? n.substring(0, dot) : n);
        }
        List<String> missing = new ArrayList<>();
        for (String p : parts) if (!have.contains(p.toLowerCase(Locale.US))) missing.add(p);
        return missing;
    }

    /** Text added to a write confirmation: which targets have no backup yet, and whether IMEI/NV is backed up. Empty when all is saved. */
    String backupWarning(List<String> targets, boolean touchesNv) {
        StringBuilder sb = new StringBuilder();
        List<String> miss = missingBackups(targets);
        if (!miss.isEmpty()) sb.append("\n\nNo backup in Backup Files yet for: ").append(MainActivity.join(miss)).append('.');
        if (touchesNv && !missingBackups(Arrays.asList(MainActivity.NV_PARTS)).isEmpty())
            sb.append("\n\nIMEI/NV is not backed up yet. Those partitions hold the phone's IMEI - run Operations > Backup IMEI & NV first.");
        return sb.toString();
    }

    void opBackup() {
        final EditText names = host.dialogField("boot vbmeta vendor_boot", "boot");
        final CheckBox all = Ui.checkBox(host, "Everything except userdata/cache (all_lite, large)", false);
        LinearLayout box = host.dialogBox(names, all);
        Ui.dialog(host).setTitle("Backup partitions")
                .setMessage("Partition names, separated by spaces. Files are saved as <name>.bin in Backup Files.")
                .setView(box).setNegativeButton("Cancel", null)
                .setPositiveButton("Back up", (d, w) -> {
                    List<String> a = new ArrayList<>();
                    a.add("path"); a.add(host.backupDir.getAbsolutePath());
                    if (all.isChecked()) { a.add("r"); a.add("all_lite"); }
                    else {
                        List<String> toks = MainActivity.tokenize(names.getText().toString());
                        if (toks.isEmpty()) { host.toast("Enter at least one partition"); return; }
                        for (String t : toks) {
                            if (!MainActivity.PART.matcher(t).matches()) { host.toast("Bad partition name: " + t); return; }
                            a.add("r"); a.add(t);
                        }
                    }
                    a.add("path"); a.add(host.workDir.getAbsolutePath());
                    host.startSession(a, host.rebootMode);
                }).show();
    }

    void opBackupNv() {
        final List<String> parts = new ArrayList<>(Arrays.asList(MainActivity.NV_PARTS));
        parts.add("persist");
        host.confirm("Back up IMEI, NV & persist?", "Dumps " + MainActivity.join(parts)
                + " to Backup Files. Each file is checked against its checksum when the backup finishes. "
                + "Do this before any flashing or erasing.", "Back up", () -> {
            List<String> a = new ArrayList<>();
            a.add("path"); a.add(host.backupDir.getAbsolutePath());
            for (String p : parts) { a.add("r"); a.add(p); }
            a.add("path"); a.add(host.workDir.getAbsolutePath());
            host.sessionDone = ok -> {
                if (ok) verifyBackups(parts);
                else host.toast("The backup did not finish. Check the Console before flashing anything.");
            };
            host.startSession(a, host.rebootMode);
            host.sessionDone = null;   // startSession did not start a session (for example, the settings were invalid)
        });
    }

    /** The file in Backup Files that belongs to a partition (name.bin, name.img and so on), or null. */
    File backupFor(String part) {
        for (File f : host.listFiles(host.backupDir))
            if (part.equals(MainActivity.partFromName(f.getName()))) return f;
        return null;
    }

    /** Checks each named backup against its saved checksum on a worker thread, then reports the result. */
    void verifyBackups(final List<String> parts) {
        host.status("Checking backup checksums...");
        new Thread(() -> {
            final List<String> good = new ArrayList<>(), bad = new ArrayList<>();
            for (String p : parts) {
                File f = backupFor(p);
                if (f == null) { bad.add(p + " (file missing)"); continue; }
                try {
                    BackupIntegrity.Verdict v = BackupIntegrity.check(f);
                    if (v == BackupIntegrity.Verdict.OK) good.add(p);
                    else if (v == BackupIntegrity.Verdict.CHANGED) bad.add(p + " (checksum does not match)");
                    else bad.add(p + " (no checksum saved)");
                } catch (IOException e) {
                    bad.add(p + " (could not be read)");
                }
            }
            host.main.post(() -> { host.status(""); showVerifyResult(good, bad); });
        }, "verify-backup").start();
    }

    void showVerifyResult(List<String> good, List<String> bad) {
        StringBuilder sb = new StringBuilder();
        sb.append("Verified: ").append(good.isEmpty() ? "none" : MainActivity.join(good)).append('\n');
        if (!bad.isEmpty())
            sb.append("\nProblems: ").append(MainActivity.join(bad)).append("\n\nDo not flash or erase until these are backed up again.");
        Ui.dialog(host).setTitle(bad.isEmpty() ? "Backups saved and verified" : "Some backups need a look")
                .setMessage(sb.toString().trim()).setPositiveButton("OK", null).show();
    }

    /** Lists the partitions of the saved table for the active device profile. Tap one to back it up or flash its image. */
    void opBrowser() {
        final Map<String, Long> sizes = savedSizes();
        if (sizes.isEmpty()) {
            Ui.dialog(host).setTitle("Partition browser")
                    .setMessage("No partition sizes are saved for this device profile yet. Read the partition table once (read-only) to fill the list.")
                    .setNegativeButton("Close", null)
                    .setPositiveButton("Read partition table", (d, w) -> { if (ready()) opTable(); }).show();
            return;
        }
        final List<String> names = new ArrayList<>(sizes.keySet());
        String[] items = new String[names.size()];
        for (int i = 0; i < names.size(); i++) {
            String n = names.get(i);
            items[i] = n + "   " + sizes.get(n) + " MB"
                    + (missingBackups(Arrays.asList(n)).isEmpty() ? "   | backed up" : "")
                    + (inputImage(n) != null ? "   | image ready" : "");
        }
        Ui.dialog(host).setTitle("Partitions for " + host.tabDevice.chipLabel() + " / " + host.tabDevice.brandLabel())
                .setItems(items, (d, which) -> partitionActions(names.get(which), sizes.get(names.get(which))))
                .setNegativeButton("Close", null).show();
    }

    /** The image in Input Files for a partition (boot.img for boot), or null. */
    File inputImage(String part) {
        File[] files = host.inputDir.listFiles();
        if (files == null) return null;
        for (File f : files)
            if (part.equals(MainActivity.partFromName(f.getName())) && f.length() > 0) return f;
        return null;
    }

    void partitionActions(final String part, final long mb) {
        final File image = inputImage(part);
        String flashLabel = image != null ? "Flash " + image.getName() : "Flash (add " + part + ".img to Input Files first)";
        Ui.dialog(host).setTitle(part + "  (" + mb + " MB)")
                .setItems(new String[]{"Back up this partition", flashLabel}, (d, which) -> {
                    if (!ready()) return;
                    if (which == 0) {
                        List<String> a = new ArrayList<>();
                        a.add("path"); a.add(host.backupDir.getAbsolutePath());
                        a.add("r"); a.add(part);
                        a.add("path"); a.add(host.workDir.getAbsolutePath());
                        host.startSession(a, host.rebootMode);
                    } else if (image != null) {
                        flashImages(Arrays.asList(image));
                    } else {
                        host.toast("Put " + part + ".img in Input Files first");
                    }
                })
                .setNegativeButton("Close", null).show();
    }

    void opRestore() {
        final File[] files = host.listFiles(host.backupDir);
        if (files.length == 0) { host.toast("No backups yet - run a backup first"); return; }
        final String[] names = new String[files.length];
        final boolean[] on = new boolean[files.length];
        for (int i = 0; i < files.length; i++) names[i] = files[i].getName();
        Ui.dialog(host).setTitle("Restore which backups?")
                .setMultiChoiceItems(names, on, (d, which, checked) -> on[which] = checked)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Next", (d, w) -> {
                    List<File> chosen = new ArrayList<>();
                    for (int i = 0; i < files.length; i++) if (on[i]) chosen.add(files[i]);
                    if (chosen.isEmpty()) { host.toast("Nothing selected"); return; }
                    checkBeforeRestore(chosen);
                }).show();
    }

    /** Compares each chosen backup with the SHA-256 saved when it was made. Runs on a worker thread, then asks to restore. */
    void checkBeforeRestore(final List<File> chosen) {
        host.status("Checking backup checksums...");
        new Thread(() -> {
            final List<File> ok = new ArrayList<>();
            final List<String> changed = new ArrayList<>(), unchecked = new ArrayList<>();
            for (File f : chosen) {
                BackupIntegrity.Verdict v;
                try {
                    v = BackupIntegrity.check(f);
                } catch (IOException e) {
                    v = BackupIntegrity.Verdict.CHANGED;   // unreadable, so it cannot be verified and is not restored
                }
                if (v == BackupIntegrity.Verdict.CHANGED) {
                    changed.add(f.getName());
                } else {
                    ok.add(f);
                    if (v == BackupIntegrity.Verdict.UNCHECKED) unchecked.add(f.getName());
                }
            }
            host.main.post(() -> { host.status(""); askRestore(ok, changed, unchecked); });
        }, "restore-check").start();
    }

    /** Last step of Restore: lists what will be written and asks for the typed word. Files that failed their checksum are left out. */
    void askRestore(List<File> ok, List<String> changed, List<String> unchecked) {
        final List<String> a = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        List<String> notPart = new ArrayList<>();
        for (File f : ok) {
            String part = MainActivity.partFromName(f.getName());
            if (part == null) { notPart.add(f.getName()); continue; }
            a.add("w"); a.add(part); a.add(f.getAbsolutePath());
            sb.append(f.getName()).append("  ->  ").append(part).append('\n');
        }
        if (!changed.isEmpty())
            sb.append("\nSkipped, checksum does not match (changed or damaged): ").append(MainActivity.join(changed)).append('\n');
        if (!notPart.isEmpty())
            sb.append("\nSkipped, name is not a partition: ").append(MainActivity.join(notPart)).append('\n');
        if (!unchecked.isEmpty())
            sb.append("\nNo checksum saved for: ").append(MainActivity.join(unchecked))
                    .append(". These cannot be verified; restore them only if you trust the file.\n");
        if (a.isEmpty()) {
            Ui.dialog(host).setTitle("Nothing to restore")
                    .setMessage(sb.length() > 0 ? sb.toString().trim() : "No usable backups selected.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        final int exit = host.rebootMode;
        host.confirmTyped("Restore backups", sb + "\nThese partitions are overwritten with the backup contents.",
                "RESTORE", () -> host.startSession(a, exit));
    }

    void opWipe() {
        host.confirmTyped("Wipe userdata",
                "Writes a recovery command that erases ALL user data (apps, photos, accounts) on the next boot. "
                        + "The phone reboots to system so recovery can run it; the reboot mode setting is ignored for this action.",
                "WIPE", () -> {
                    File bcb = prepareWipeBcb();
                    if (bcb == null) return;
                    host.startSession(MainActivity.list("wof", "misc", "0", bcb.getAbsolutePath()), 0);
                });
    }

    /** Copies the bundled 2048-byte BCB to storage after checking it is the exact file from the source repo. */
    File prepareWipeBcb() {
        File out = new File(host.workDir, "misc-wipe.bin");
        try {
            host.assetCopy("misc-wipe.bin", out);
            if (!MainActivity.MISC_WIPE_SHA256.equals(fileSha256(out)) || out.length() != 2048) {
                host.toast("Wipe image failed its integrity check - not running");
                return null;
            }
            return out;
        } catch (Exception e) {
            host.toast("Could not prepare the wipe image: " + e.getMessage());
            return null;
        }
    }

    String fileSha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte x : md.digest()) hex.append(String.format(Locale.US, "%02x", x));
        return hex.toString();
    }

    void opSlot(final String slot) {
        host.confirm("Switch to slot " + slot.toUpperCase(Locale.US) + "?", "Runs: set_active " + slot
                + "\nOnly valid on A/B (VAB) devices.", "Switch", () -> host.startSession(MainActivity.list("set_active", slot), host.rebootMode));
    }

    void opVerity() {
        host.confirm("Disable verity?", "Runs: verity 0\nPatches the vbmeta flags so dm-verity is off. Needs an FDL2 that allows writing.",
                "Disable", () -> host.startSession(MainActivity.list("verity", "0"), host.rebootMode));
    }

    void opVerityAll() {
        host.confirm("Disable verity + verification?", "Runs: wov vbmeta 0x78 0x03000000\nSets the vbmeta flags to 3 (hashtree and verification disabled).",
                "Disable", () -> host.startSession(MainActivity.list("wov", "vbmeta", "0x78", "0x03000000"), host.rebootMode));
    }

    void opVerityOn() {
        host.confirm("Enable verity?", "Runs: verity 1", "Enable", () -> host.startSession(MainActivity.list("verity", "1"), host.rebootMode));
    }

    void opErasePersist() {
        final CheckBox bk = Ui.checkBox(host, "Back up persist first (recommended)", true);
        final EditText typed = host.dialogField("Type ERASE to confirm", "");
        typed.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout box = host.dialogBox(bk, typed);
        final AlertDialog dlg = Ui.dialog(host).setTitle("Erase persist partition")
                .setMessage("persist usually holds sensor, camera, fingerprint and Wi-Fi/Bluetooth calibration and MAC data that cannot be "
                        + "regenerated. Features can stop working afterwards.")
                .setView(box).setNegativeButton("Cancel", null)
                .setPositiveButton("Erase", (d, w) -> {
                    List<String> a = new ArrayList<>();
                    if (bk.isChecked()) {
                        a.add("path"); a.add(host.backupDir.getAbsolutePath());
                        a.add("r"); a.add("persist");
                        a.add("path"); a.add(host.workDir.getAbsolutePath());
                    }
                    a.add("e"); a.add("persist");
                    host.startSession(a, host.rebootMode);
                }).create();
        dlg.show();
        Ui.styleDialog(dlg);
        host.gateOnWord(dlg, typed, "ERASE");
    }

    void opEraseFrp() {
        final EditText typed = host.dialogField("Type FRP to confirm", "");
        typed.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        final CheckBox persist = Ui.checkBox(host, "Also erase persist (some devices store the FRP block there - destructive, see below)", false);
        LinearLayout box = host.dialogBox(typed, persist);
        final AlertDialog dlg = Ui.dialog(host).setTitle("Remove FRP lock")
                .setMessage("Runs: e frp\nThis erases the Factory Reset Protection partition (Google account lock data), "
                        + "letting you set the phone up with a different account after a factory reset.\n\n"
                        + "Only use this on a device you own. Not every Unisoc phone names the partition frp - if the erase "
                        + "fails, check the Partition Table tile for the FRP partition's real name on your device.\n\n"
                        + "Testers reported devices where FRP still holds after 'e frp': those keep the persistent data block "
                        + "in persist. Tick the option to erase it too - persist normally holds sensor, camera and "
                        + "Wi-Fi/Bluetooth calibration, so the app backs persist up into Backup Files first (persist.bin), "
                        + "but some features may still need re-calibration or misbehave afterwards. Use this only if plain "
                        + "'e frp' did NOT clear FRP on the device.")
                .setView(box).setNegativeButton("Cancel", null)
                .setPositiveButton("Erase", (d, w) -> {
                    boolean withPersist = persist.isChecked();
                    List<String> a = new ArrayList<>();
                    if (withPersist) {
                        a.add("path"); a.add(host.backupDir.getAbsolutePath());
                        a.add("r"); a.add("persist");
                        a.add("path"); a.add(host.workDir.getAbsolutePath());
                    }
                    a.add("e"); a.add("frp");
                    if (withPersist) { a.add("e"); a.add("persist"); }
                    host.startSession(a, host.rebootMode);
                }).create();
        dlg.show();
        Ui.styleDialog(dlg);
        host.gateOnWord(dlg, typed, "FRP");
    }

    void opReboot(final int mode) {
        host.confirm("Reboot: " + MainActivity.REBOOT_LABELS[mode == 3 ? 3 : mode] + "?", "Runs: " + MainActivity.REBOOT_CMDS[mode], "Run",
                () -> host.startSession(new ArrayList<String>(), mode));
    }

    void opRepartition() {
        host.confirm("Repartition", "Pick the partition-list XML to apply (the same format spd_dump writes to partition.xml: "
                        + "<Partitions> with <Partition id=\"name\" size=\"MB\"/> lines).\n\n"
                        + "Repartitioning rewrites the table and ERASES the data on the phone. Back up IMEI & NV and persist first.",
                "Choose XML", () -> {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    host.startActivityForResult(i, MainActivity.REQ_XML);
                });
    }

    /**
     * Mirrors the strict parser in spd_dump so a bad file is rejected here instead of aborting mid-session.
     * @return a human-readable partition summary, or null with a toast shown
     */
    String checkPartitionXml(File f) {
        String text;
        try {
            byte[] data = new byte[(int) f.length()];
            try (InputStream in = new FileInputStream(f)) {
                int off = 0, n;
                while (off < data.length && (n = in.read(data, off, data.length - off)) > 0) off += n;
            }
            text = new String(data, java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException e) {
            host.toast("Could not read the XML: " + e.getMessage());
            return null;
        }
        try {
            return PartitionXml.summarize(text);
        } catch (IllegalArgumentException e) {
            host.toast(e.getMessage());
            return null;
        }
    }

    void importPartitionXml(final Uri uri) {
        new Thread(() -> {
            final File dest = new File(host.workDir, "repartition.xml");
            try {
                long size = host.querySize(uri);
                if (size > 1 << 20) { host.main.post(() -> host.toast("That file is too big to be a partition list")); return; }
                host.copy(uri, dest, size);
            } catch (IOException e) {
                final String m = "Import failed: " + e.getMessage();
                host.main.post(() -> host.toast(m));
                return;
            }
            host.main.post(() -> {
                String summary = checkPartitionXml(dest);
                if (summary == null) return;
                final String shown = summary.length() > 1800 ? summary.substring(0, 1800) + "..." : summary;
                host.confirmTyped("Repartition the phone", shown
                                + "\nThis rewrites the partition table and ERASES the data on the phone. A table that does not fit "
                                + "this phone's storage, or an interrupted run, can brick it."
                                + backupWarning(Arrays.asList("persist"), true),
                        "REPARTITION", () -> host.startSession(MainActivity.list("repartition", dest.getAbsolutePath()), host.rebootMode));
            });
        }, "import-xml").start();
    }

    void opPac() {
        host.confirm("Flash a .pac firmware?",
                "Pick a ResearchDownload-style .pac package. The app splits it, uses every image and erase operation the "
                        + "package's XML scheme names, and flashes them in scheme order - like the stock upgrade tool.\n"
                        + "Loaders (FDL1/FDL2) come from your configured Device profile.\n\n"
                        + "The phone is completely overwritten: boot, system, modem, NV partitions (IMEI storage), even splloader. "
                        + "Back up IMEI & NV and persist first, and keep the cable connected the whole time.",
                "Choose .pac", () -> host.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), MainActivity.REQ_PAC));
    }

    void importPac(final Uri uri) {
        host.status("Copying the package...");
        final File dest = new File(host.workDir, "pac-flash.pac");
        dest.delete();
        new Thread(() -> {
            try {
                long size = host.querySize(uri);
                if (size <= ENTRY_MIN || size > PAC_MAX) {
                    host.main.post(() -> { host.status(""); host.toast("That is not a plausible firmware package"); });
                    return;
                }
                host.copy(uri, dest, size);
            } catch (IOException e) {
                final String m = "Copy failed: " + e.getMessage();
                host.main.post(() -> { host.status(""); host.toast(m); });
                return;
            }
            final Pac.Plan plan;
            try {
                plan = Pac.parse(dest);
            } catch (Exception e) {
                dest.delete();
                final String m = "Could not read the .pac: " + e.getMessage();
                host.main.post(() -> { host.status(""); host.toast(m); });
                return;
            }
            host.main.post(() -> { host.status(""); confirmPac(dest, plan); });
        }, "import-pac").start();
    }

    static final long ENTRY_MIN = 300 * 1024, PAC_MAX = 16L << 30;

    void confirmPac(final File pac, final Pac.Plan plan) {
        Map<String, Long> sizes = savedSizes();
        StringBuilder tooBig = new StringBuilder();
        for (Pac.Op o : plan.ops) {
            if (o.erase) continue;
            String problem = PartitionTable.sizeProblem(sizes, o.part, o.size);
            if (problem != null) tooBig.append(problem).append('\n');
        }
        if (tooBig.length() > 0) { refuseOversize(tooBig.toString()); return; }
        StringBuilder sb = new StringBuilder();
        sb.append("Product: ").append(plan.product);
        sb.append("\nScheme: ").append(plan.xmlName);
        sb.append("\nPackage: ").append(MainActivity.sizeText(pac.length()));
        sb.append("\n\n");
        int shown = 0;
        for (Pac.Op o : plan.ops) {
            if (shown++ < 60) {
                sb.append(o.erase ? "ERASE  " : "WRITE  ").append(o.part);
                if (!o.erase) sb.append("  <-  ").append(o.fileName).append("  (").append(o.sizeText()).append(')');
                sb.append('\n');
            }
            if (o.erase || MainActivity.RISKY.contains(o.part.toLowerCase(Locale.US)))
                sb.append("       ^ critical partition\n");
        }
        if (shown > 60) sb.append("... + ").append(shown - 60).append(" more entries\n");
        for (String n : plan.notes) sb.append("NOTE   ").append(n).append('\n');
        sb.append("\nWrites: ").append(plan.writes()).append("   Erases: ").append(plan.erases());
        sb.append("\nLoaders: your configured pair (").append(host.tabDevice.chipLabel()).append(" / ").append(host.tabDevice.brandLabel()).append(')');
        sb.append("\n\nThis flashes a FULL firmware - the phone is wiped and repartitioned data cannot be undone. "
                + "Never unplug the cable while it runs.");
        sb.append(backupWarning(Arrays.asList("persist"), true)).append(sizeNote(sizes));
        final int exit = host.rebootMode;
        host.confirmTyped("Flash firmware from .pac", sb.toString(), "continue", () -> runPacFlash(pac, plan, exit));
    }

    void runPacFlash(final File pac, final Pac.Plan plan, final int exit) {
        final File outDir = new File(host.workDir, "pac");
        MainActivity.deleteRecursive(outDir);
        outDir.mkdirs();
        host.status("Extracting package images...");
        new Thread(() -> {
            List<String> actions = new ArrayList<>();
            try {
                int wIdx = 0, idx = 0;
                for (Pac.Op o : plan.ops) {
                    final int i = ++idx;
                    if (o.erase) {
                        host.log("Erase marked in scheme: " + o.part + "\n");
                        actions.add("e");
                        actions.add(o.part);
                    } else {
                        host.main.post(() -> host.status("Extracting " + o.fileName + " (" + i + "/" + plan.ops.size() + ")"));
                        File img = new File(outDir, String.format(Locale.US, "%02d_%s.img", wIdx++, o.part));
                        Pac.extract(pac, o, img);
                        host.log("Extracted " + o.fileName + " -> " + img.getName() + " (" + MainActivity.sizeText(img.length()) + ")\n");
                        actions.add("w");
                        actions.add(o.part);
                        actions.add(img.getAbsolutePath());
                    }
                }
            } catch (IOException | RuntimeException e) {
                // RuntimeException covers malformed package headers; without this the status line stays stuck.
                MainActivity.deleteRecursive(outDir);
                final String m = "Extraction failed: " + e;
                host.main.post(() -> { host.status(""); host.toast(m); });
                return;
            }
            pac.delete();
            host.main.post(() -> {
                host.status("");
                host.startSession(actions, exit);
            });
        }, "pac-extract").start();
    }

    void opCustom() {
        final EditText args = host.dialogField("e.g. r boot", "");
        final CheckBox ex = Ui.checkBox(host, "Add the reboot command when finished", true);
        Ui.dialog(host).setTitle("Custom spd_dump commands")
                .setMessage("Runs after the loaders are sent. Quote arguments that contain spaces.")
                .setView(host.dialogBox(args, ex)).setNegativeButton("Cancel", null)
                .setPositiveButton("Run", (d, w) -> {
                    List<String> toks = MainActivity.tokenize(args.getText().toString());
                    if (toks.isEmpty()) { host.toast("Nothing to run"); return; }
                    host.startSession(toks, ex.isChecked() ? host.rebootMode : -1);
                }).show();
    }
}

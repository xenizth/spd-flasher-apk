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
final class FilesTab {
    private final MainActivity host;

    FilesTab(MainActivity host) { this.host = host; }

    /**
     * Entry point every caller should use (chip taps, post-session refresh, delete, tab select, ...).
     * Self-protecting so a crash while rendering any Files sub-tab can't take the whole app down,
     * regardless of which code path triggered the render.
     */
    void renderFiles() {
        host.safeRender(host.filesBox, this::renderFilesBody);
    }

    void renderFilesBody() {
        if (host.filesBox == null) return;
        host.filesBox.removeAllViews();
        final File[] in = host.listFiles(host.inputDir), bk = host.listFiles(host.backupDir);
        final List<String[]> fdls = host.tabDevice.listProfiles();

        ChipGroup chips = Ui.chipGroup(host);
        chips.addView(Ui.chip(host, "Input Files (" + in.length + ")", Icons.DOWNLOAD, host.filesSub == MainActivity.SUB_INPUT, v -> { host.filesSub = MainActivity.SUB_INPUT; renderFiles(); }));
        chips.addView(Ui.chip(host, "Backup Files (" + bk.length + ")", Icons.BOX, host.filesSub == MainActivity.SUB_BACKUP, v -> { host.filesSub = MainActivity.SUB_BACKUP; renderFiles(); }));
        chips.addView(Ui.chip(host, "FDLs (" + fdls.size() + ")", Icons.SAVE, host.filesSub == MainActivity.SUB_FDL, v -> { host.filesSub = MainActivity.SUB_FDL; renderFiles(); }));
        host.filesBox.addView(chips, Ui.fullLp(host, 8, 12));

        if (host.filesSub == MainActivity.SUB_INPUT) {
            host.filesBox.addView(Ui.banner(host, Icons.INFO, "Input folder: " + host.inputDir.getAbsolutePath() + "\nAdd .img / .bin files here (or copy them in with a file manager). Each file is flashed to the partition named like the file (boot.img -> boot).",
                    Ui.CARD_DARK, Ui.MUTED), Ui.fullLp(host, 0, 12));
            if (in.length == 0) {
                emptyState(Icons.DOWNLOAD, "No Input Images Found", "Tap the button to add boot.img, vbmeta.img, super.img or similar.");
            } else {
                for (final File f : in) host.filesBox.addView(fileRow(f, false, null), Ui.fullLp(host, 0, 8));
            }
            host.filesBox.addView(Ui.primaryButton(host, "+  Choose Image Files", v -> pickImages()), Ui.fullLp(host, 8, 0));
        } else if (host.filesSub == MainActivity.SUB_BACKUP) {
            host.filesBox.addView(Ui.banner(host, host.usingSharedBackup() ? Icons.CHECK : Icons.WARNING, "Backup: partitions and NV dumps are stored in:\n"
                    + host.backupDir.getAbsolutePath() + (host.usingSharedBackup() ? ""
                    : "\n\nThis is the app's private folder. Allow 'All files access' to use "
                    + host.sharedBackupDir().getAbsolutePath() + " instead."),
                    host.usingSharedBackup() ? Ui.CARD_DARK : Ui.AMBER_BG, host.usingSharedBackup() ? Ui.MUTED : Ui.AMBER), Ui.fullLp(host, 0, 12));
            if (!host.usingSharedBackup())
                host.filesBox.addView(Ui.primaryButton(host, "Allow access to SPD-FLASHER folder", v -> host.requestStorageAccess()), Ui.fullLp(host, 0, 12));
            if (bk.length == 0) {
                emptyState(Icons.FOLDER, "No Partition Backups Yet", "Run 'Backup Partitions' or 'Backup IMEI & NV' in the Operations tab to create dumps here.");
            } else {
                for (final File f : bk) host.filesBox.addView(fileRow(f, false, null), Ui.fullLp(host, 0, 8));
                host.filesBox.addView(Ui.outlineButton(host, "Export backups to a folder", v -> exportBackups()), Ui.fullLp(host, 8, 0));
            }
        } else {
            host.filesBox.addView(Ui.banner(host, Icons.INFO, "Loaders live in " + host.fdlRoot.getAbsolutePath() + "/<chipset>/<brand>/ (fdl1.bin + fdl2.bin). Drop files there with any file manager, then tap a folder to make it the active profile.",
                    Ui.CARD_DARK, Ui.MUTED), Ui.fullLp(host, 0, 12));
            LinearLayout btns = Ui.hbox(host);
            TextView b1 = Ui.outlineButton(host, "Import FDL1", v -> pickFdl(MainActivity.REQ_FDL1));
            TextView b2 = Ui.primaryButton(host, "Import FDL2", v -> pickFdl(MainActivity.REQ_FDL2));
            btns.addView(b1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            btns.addView(b2, Ui.lp(host, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 8, 0, 0, 0));
            ((LinearLayout.LayoutParams) b2.getLayoutParams()).weight = 1f;
            host.filesBox.addView(btns, Ui.fullLp(host, 0, 4));
            host.filesBox.addView(Ui.text(host, host.tabDevice.hasProfile() ? "Imports go to: " + host.tabDevice.chipLabel() + " / " + host.tabDevice.brandLabel()
                    : "Pick a chipset and brand in the Device tab to enable imports.", 13, Ui.MUTED, false), Ui.fullLp(host, 4, 12));
            if (fdls.isEmpty()) {
                emptyState(Icons.SAVE, "No Loaders Yet", "Select UMS9230 / Infinix for the built-in example, or import your own FDL1 and FDL2 files.");
            }
            for (final String[] p : fdls) {
                try {
                    final File dir = host.tabDevice.profileDir(p[0], p[1]);
                    String[] names = dir.list();
                    if (names != null) Arrays.sort(names);
                    String sub = names == null ? "" : MainActivity.join(Arrays.asList(names));
                    host.filesBox.addView(dirRow(p[0] + " / " + p[1], sub, p[0].equals(host.chipId) && p[1].equals(host.brandId),
                            () -> host.tabDevice.selectProfile(p[0], p[1]), () -> host.confirm("Delete loaders?", "Remove " + p[0] + " / " + p[1] + "?", "Delete", () -> {
                                MainActivity.deleteRecursive(dir);
                                if (p[0].equals(host.chipId) && p[1].equals(host.brandId)) { host.brandId = null; host.savePrefs(); }
                                host.renderAll();
                            })), Ui.fullLp(host, 0, 8));
                } catch (Throwable e) {
                    host.logCrash("main", e);
                    // Skip this one profile row rather than losing the whole FDLs tab over it.
                }
            }
        }
    }

    void emptyState(int kind, String title, String body) {
        Ui.Card c = Ui.card(host, Ui.CARD_DARK, 28, 24);
        c.body.setGravity(Gravity.CENTER_HORIZONTAL);
        View icon = Ui.iconBox(host, kind, Ui.CARD, Ui.MUTED, 56);
        c.addView(icon);
        TextView t = Ui.text(host, title, 18, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        c.addView(t, Ui.fullLp(host, 14, 0));
        TextView b = Ui.text(host, body, 13, Ui.MUTED, false);
        b.setGravity(Gravity.CENTER);
        b.setLineSpacing(0, 1.2f);
        c.addView(b, Ui.fullLp(host, 8, 0));
        host.filesBox.addView(c, Ui.fullLp(host, 0, 8));
    }

    View fileRow(final File f, boolean dir, Runnable tap) {
        Ui.Card row = Ui.card(host, Ui.CARD_DARK, 16, 11);
        LinearLayout line = Ui.hbox(host);
        line.addView(Ui.iconBox(host, Icons.DOC, Ui.ICON_BG, Ui.TEXT, 36), Ui.wrapLp(host, 0, 0, 11, 0));
        LinearLayout mid = Ui.vbox(host);
        mid.addView(Ui.ellipsized(Ui.text(host, f.getName(), 15, Ui.TEXT, true), 1));
        mid.addView(Ui.text(host, new SimpleDateFormat("M/d/yyyy h:mm a", Locale.US).format(new Date(f.lastModified()))
                + "  ·  " + MainActivity.sizeText(f.length()), 12, Ui.MUTED, false));
        line.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // addView(view, null) crashes (ViewGroup.generateLayoutParams(null) -> NPE) - omit the params
        // argument entirely so addView() generates a default LayoutParams instead.
        line.addView(delButton(v -> host.confirm("Delete file?", f.getName(), "Delete", () -> { f.delete(); BackupIntegrity.sidecar(f).delete(); renderFiles(); })));
        row.addView(line);
        return row;
    }

    View delButton(View.OnClickListener l) {
        return Ui.iconButton(host, Icons.TRASH, Ui.RED_TEXT, l);
    }

    View dirRow(String title, String sub, boolean active, final Runnable tap, final Runnable delete) {
        Ui.Card row = Ui.card(host, Ui.CARD_DARK, 16, 11);
        row.setClickable(true);
        row.setOnClickListener(v -> tap.run());
        if (active) {
            row.setStrokeColor(Ui.ACCENT);
            row.setStrokeWidth(host.dp(2));
        }
        LinearLayout line = Ui.hbox(host);
        line.addView(Ui.iconBox(host, Icons.FOLDER, Ui.ICON_BG, Ui.TEXT, 36), Ui.wrapLp(host, 0, 0, 11, 0));
        LinearLayout mid = Ui.vbox(host);
        mid.addView(Ui.ellipsized(Ui.text(host, title, 15, Ui.TEXT, true), 1));
        mid.addView(Ui.ellipsized(Ui.text(host, (active ? "Active  ·  " : "") + sub, 12, Ui.MUTED, false), 1));
        line.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(delButton(v -> delete.run()));
        row.addView(line);
        return row;
    }

    void pickImages() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            host.startActivityForResult(i, MainActivity.REQ_IMAGES);
        } catch (ActivityNotFoundException e) {
            host.toast("No file picker on this ROM - copy the files into the Input folder manually");
        } catch (RuntimeException e) {
            host.toast("Could not open the file picker: " + e.getMessage());
        }
    }

    void pickFdl(int req) {
        if (!host.tabDevice.hasProfile()) { host.toast("Pick a chipset and brand in the Device tab first"); return; }
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            host.startActivityForResult(i, req);
        } catch (ActivityNotFoundException e) {
            host.toast("No file picker on this ROM - copy the FDL files into the Loaders folder manually");
        } catch (RuntimeException e) {
            host.toast("Could not open the file picker: " + e.getMessage());
        }
    }

    void exportBackups() {
        try {
            host.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), MainActivity.REQ_EXPORT);
        } catch (RuntimeException e) {
            host.toast("Could not open the folder picker: " + e.getMessage());
        }
    }

    void importImages(final List<Uri> uris) {
        new Thread(() -> {
            for (Uri u : uris) {
                String name = host.displayName(u).replaceAll("[^A-Za-z0-9._\\-]", "_");
                long size = host.querySize(u);
                if (size > 0 && size > host.inputDir.getUsableSpace()) {
                    final String m = "Not enough free space for " + name;
                    host.main.post(() -> host.toast(m));
                    continue;
                }
                try {
                    host.copy(u, new File(host.inputDir, name), size);
                    host.log("Imported " + name + "\n");
                } catch (IOException e) {
                    final String m = "Import failed: " + e.getMessage();
                    host.main.post(() -> host.toast(m));
                }
            }
            host.main.post(host::renderAll);
        }, "import-img").start();
    }

    void importFdl(final Uri uri, final int n) {
        final File dest = host.tabDevice.fdlFile(n);
        new Thread(() -> {
            try {
                dest.getParentFile().mkdirs();
                host.copy(uri, dest, -1);
                if (n == 2) host.autoDetectExec();
                host.log("Imported FDL" + n + " for " + host.tabDevice.chipLabel() + " / " + host.tabDevice.brandLabel() + "\n");
                host.main.post(host::renderAll);
            } catch (IOException | RuntimeException e) {
                final String m = "Import failed: " + e.getMessage();
                host.main.post(() -> host.toast(m));
            }
        }, "import-fdl").start();
    }

    void doExport(final Uri tree) {
        new Thread(() -> {
            int n = 0;
            try {
                Uri docUri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
                // backups, then the saved console logs (logs/log-*.txt); the names do not clash
                List<File> all = new ArrayList<>(Arrays.asList(host.listFiles(host.backupDir)));
                File[] raw = host.backupDir.listFiles();   // checksum files travel with their backups
                if (raw != null) for (File s : raw) if (BackupIntegrity.isSidecar(s)) all.add(s);
                all.addAll(Arrays.asList(host.listFiles(new File(host.backupDir, "logs"))));
                for (File f : all) {
                    Uri out = DocumentsContract.createDocument(host.getContentResolver(), docUri, "application/octet-stream", f.getName());
                    if (out == null) continue;
                    try (InputStream in = new FileInputStream(f); OutputStream os = host.getContentResolver().openOutputStream(out)) {
                        byte[] buf = new byte[1 << 16];
                        int r;
                        while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
                    }
                    n++;
                }
                host.log("Exported " + n + " file(s) (backups and logs).\n");
            } catch (Exception e) {
                final String m = "Export failed: " + e.getMessage();
                host.main.post(() -> host.toast(m));
            }
        }, "export").start();
    }
}

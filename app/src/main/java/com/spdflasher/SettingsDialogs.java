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
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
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
final class SettingsDialogs {
    private final MainActivity host;

    SettingsDialogs(MainActivity host) { this.host = host; }

    void showSettings() {
        final EditText wait = host.dialogField("Seconds to wait for the device", String.valueOf(host.prefs.getInt("wait", 60)));
        wait.setInputType(InputType.TYPE_CLASS_NUMBER);
        final CompoundButton keep = Ui.switchRow(host, "Keep the screen on while a session runs", host.prefs.getBoolean("keepOn", true));
        final CompoundButton anim = Ui.switchRow(host, "Animations", host.prefs.getBoolean("anim", true));
        final CompoundButton hap = Ui.switchRow(host, "Haptic feedback on taps", host.prefs.getBoolean("haptic", true));
        final EditText keepLogs = host.dialogField("Console logs to keep (5 - 200)", String.valueOf(host.logKeep()));
        keepLogs.setInputType(InputType.TYPE_CLASS_NUMBER);
        TextView logsLabel = Ui.text(host, "Console logs kept", 15, Ui.TEXT, true);
        TextView logsHelp = Ui.text(host, "How many saved console logs to keep in Backup Files > logs. The oldest are deleted first.",
                13, Ui.MUTED, false);
        TextView rbLabel = Ui.text(host, "Reboot after an operation", 15, Ui.TEXT, true);
        final int[] rb = {host.rebootMode};
        ChipGroup rbChips = Ui.chipGroup(host);
        rbChips.setSelectionRequired(true);
        for (int i = 0; i < MainActivity.REBOOT_LABELS.length; i++) {
            final int idx = i;
            rbChips.addView(Ui.chip(host, MainActivity.REBOOT_LABELS[i], i == rb[0], v -> rb[0] = idx));
        }
        TextView themeLabel = Ui.text(host, "Theme", 15, Ui.TEXT, true);
        final int[] pick = {host.prefs.getInt("theme", 0)};
        ChipGroup themes = Ui.chipGroup(host);
        themes.setSelectionRequired(true);
        // "Dynamic" (wallpaper colours) is offered on Android 12+ only
        int themeCount = Ui.dynamicAvailable() ? Ui.THEME_NAMES.length : Ui.THEME_NAMES.length - 1;
        if (pick[0] >= themeCount) pick[0] = 0;
        for (int i = 0; i < themeCount; i++) {
            final int idx = i;
            themes.addView(Ui.chip(host, Ui.THEME_NAMES[i], i == pick[0], v -> pick[0] = idx));
        }
        TextView waitLabel = Ui.text(host, "Device wait time (seconds)", 15, Ui.TEXT, true);
        TextView waitHelp = Ui.text(host, "How long the app waits for the phone to appear on USB after you tap an operation. "
                + "Raise it if you need more time to get into download mode. Range 5 - 600.", 13, Ui.MUTED, false);
        TextView keepHelp = Ui.text(host, "Stops the screen from turning off during a flash or backup, which could interrupt it.", 13, Ui.MUTED, false);
        ScrollView sv = new ScrollView(host);
        sv.addView(host.dialogBox(themeLabel, themes, waitLabel, waitHelp, wait, keep, keepHelp, anim, hap,
                logsLabel, logsHelp, keepLogs, rbLabel, rbChips));
        Ui.dialog(host).setTitle("Settings").setView(sv)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    int s = 60;
                    try { s = Integer.parseInt(wait.getText().toString().trim()); } catch (NumberFormatException ignored) { }
                    int oldTheme = host.prefs.getInt("theme", 0);
                    host.prefs.edit().putInt("wait", Math.max(5, Math.min(600, s))).putBoolean("keepOn", keep.isChecked())
                            .putBoolean("anim", anim.isChecked()).putBoolean("haptic", hap.isChecked())
                            .putInt("theme", pick[0]).apply();
                    int keepN = 20;
                    try { keepN = Integer.parseInt(keepLogs.getText().toString().trim()); } catch (NumberFormatException ignored) { }
                    host.prefs.edit().putInt("logKeep", Math.max(5, Math.min(200, keepN))).apply();
                    host.rebootMode = rb[0];
                    host.savePrefs();
                    if (pick[0] != oldTheme) host.recreate();
                }).show();
    }

    void showAbout() {
        LinearLayout box = Ui.vbox(host);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(host.dp(18), host.dp(18), host.dp(18), host.dp(8));
        ImageView logo = new ImageView(host);
        logo.setImageDrawable(new Logo());
        box.addView(logo, Ui.lp(host, host.dp(56), host.dp(56), 0, 0, 0, 10));
        TextView name = Ui.text(host, "Unisoc Tool", 20, Ui.TEXT, true);
        name.setGravity(Gravity.CENTER);
        box.addView(name);
        TextView by = Ui.text(host, "by Kryvexx  ·  v" + versionName(), 13, Ui.ACCENT, true);
        by.setGravity(Gravity.CENTER);
        box.addView(by, Ui.fullLp(host, 2, 12));
        TextView what = Ui.text(host, "A phone-side front end for TomKing's spd_dump (with libusb) for Unisoc / Spreadtrum devices. "
                + "Works with or without root.", 14, Ui.MUTED, false);
        what.setGravity(Gravity.CENTER);
        what.setLineSpacing(0, 1.15f);
        box.addView(what, Ui.fullLp(host, 0, 14));
        box.addView(Ui.banner(host, Icons.WARNING, "A wrong loader or partition can permanently brick a phone. Back up persist and the NV "
                + "partitions first, and keep this screen open while a session runs.", Ui.AMBER_BG, Ui.AMBER), Ui.fullLp(host, 0, 12));
        TextView paths = Ui.mono(host, "Backups  " + host.backupDir.getAbsolutePath() + "\nInput    " + host.inputDir.getAbsolutePath()
                + "\nLoaders  " + host.fdlRoot.getAbsolutePath(), 11, Ui.MUTED);
        box.addView(paths, Ui.fullLp(host, 0, 8));
        ScrollView sv = new ScrollView(host);
        sv.addView(box);
        Ui.dialog(host).setView(sv).setNeutralButton("Crash log", (d, w) -> showCrashLog()).setPositiveButton("Close", null).show();
    }

    private static final int CRASH_SHOW = 20000;

    /** Shows the newest part of crash.txt, with Share and Clear. */
    void showCrashLog() {
        final File f = host.crashFile();
        String body;
        try {
            body = f.isFile() ? tail(f, CRASH_SHOW) : "";
        } catch (IOException e) {
            body = "Could not read the crash log: " + e.getMessage();
        }
        if (body.trim().isEmpty()) {
            Ui.dialog(host).setTitle("Crash log").setMessage("No crashes recorded.\n\n" + f.getAbsolutePath())
                    .setPositiveButton("Close", null).show();
            return;
        }
        final String text = body;
        TextView tv = Ui.mono(host, f.getAbsolutePath() + "\n\n" + text, 11, Ui.TEXT);
        tv.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(host);
        sv.addView(tv);
        Ui.dialog(host).setTitle("Crash log").setView(sv)
                .setPositiveButton("Close", null)
                .setNeutralButton("Share", (d, w) -> shareText("Unisoc Tool crash log", text))
                .setNegativeButton("Clear", (d, w) -> host.confirm("Clear crash log?", "Deletes " + f.getAbsolutePath() + ".", "Clear",
                        () -> { f.delete(); host.toast("Crash log cleared"); }))
                .show();
    }

    /** The last {@code max} bytes of a file as text, with a note when older text was left out. */
    static String tail(File f, int max) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            long len = raf.length();
            int n = (int) Math.min(len, max);
            byte[] b = new byte[n];
            raf.seek(len - n);
            raf.readFully(b);
            String s = new String(b, StandardCharsets.UTF_8);
            return len > max ? "(older entries not shown)\n" + s : s;
        }
    }

    void shareText(String subject, String text) {
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, text);
        try {
            host.startActivity(Intent.createChooser(i, "Share"));
        } catch (ActivityNotFoundException e) {
            host.toast("No app found to share text");
        }
    }

    String versionName() {
        try {
            return host.getPackageManager().getPackageInfo(host.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }
}

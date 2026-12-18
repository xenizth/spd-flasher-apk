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
import java.util.HashMap;
import java.util.TimeZone;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public class MainActivity extends Activity implements SpdRunner.Listener {
    // The feature areas. Each class calls back into this activity through its `host` field.
    final DeviceTab tabDevice = new DeviceTab(this);
    final OperationsTab tabOps = new OperationsTab(this);
    final UnlockFlow tabUnlock = new UnlockFlow(this);
    final FilesTab tabFiles = new FilesTab(this);
    final ConsoleTab tabConsole = new ConsoleTab(this);
    final SettingsDialogs tabSettings = new SettingsDialogs(this);


    static final int REQ_IMAGES = 1, REQ_FDL1 = 2, REQ_FDL2 = 3, REQ_EXPORT = 4, REQ_XML = 5, REQ_STORAGE = 6,
            REQ_UNLOCK_SPL = 7, REQ_UNLOCK_UBOOT = 8, REQ_PAC = 9;
    static final int TAB_DEVICE = 0, TAB_OPS = 1, TAB_FILES = 2, TAB_CONSOLE = 3;
    static final int SUB_INPUT = 0, SUB_BACKUP = 1, SUB_FDL = 2;

    static final Pattern ADDR = Util.ADDR;
    static final Pattern PART = Util.PART;
    /** Partitions that can leave a phone unbootable or hold unique device data. */
    static final Set<String> RISKY = new HashSet<>(Arrays.asList(
            "persist", "splloader", "uboot", "uboot_a", "uboot_b", "sml", "trustos", "teecfg",
            "fixnv1", "fixnv2", "runtimenv1", "runtimenv2", "prodnv", "nvitem", "miscdata", "misc",
            "l_fixnv1", "l_fixnv2", "l_runtimenv1", "l_runtimenv2", "l_modem", "l_deltanv", "frp"));
    static final String[] NV_PARTS = {
            "miscdata", "prodnv", "l_fixnv1", "l_fixnv2", "l_runtimenv1", "l_runtimenv2"};
    /** Android bootloader control block that makes recovery wipe userdata (shipped by the source repo). */
    static final String MISC_WIPE_SHA256 =
            "bd6b67e852d6072e6fb87040f2ac40216d5b661b7fa661e7024569ecf8ddb3a7";
    static final String[] REBOOT_LABELS = {"System", "Recovery", "Fastboot", "Power Off"};
    static final String[] REBOOT_CMDS = {"reset", "reboot-recovery", "reboot-fastboot", "poweroff"};
    static final String[] HEX_LABELS = {"Standard", "Alternate", "None"};

    final Handler main = new Handler(Looper.getMainLooper());
    SpdRunner runner;
    volatile boolean busy;
    SharedPreferences prefs;

    File inputDir, backupDir, workDir, fdlRoot;

    // user state (persisted)
    String chipId, brandId;
    int hexMode, rebootMode, filesSub;
    boolean rootMode;
    int currentTab = -1;

    // views
    final View[] tabViews = new View[4];
    com.google.android.material.bottomnavigation.BottomNavigationView navBar;
    LinearLayout deviceBox, opsBox, filesBox;
    TextView statusLine, logView;
    android.widget.ProgressBar progress;
    ScrollView logScroll;
    EditText stdinInput;

    final StringBuilder logBuf = new StringBuilder();
    boolean pendingCr, flushScheduled;
    String statusText = "";

    final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            UsbDevice d = i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(i.getAction()) && d != null && !busy) {
                UsbManager um = (UsbManager) getSystemService(Context.USB_SERVICE);
                SpdRunner.requestPermissionEarly(MainActivity.this, um, d);
                if (SpdRunner.isDownloadMode(d)) main.post(() -> tabDevice.onDeviceAttached());
            }
            main.post(() -> { if (currentTab == TAB_DEVICE) tabDevice.renderDevice(); });
        }
    };

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        installCrashLogger();
        try {
            startUi();
        } catch (Throwable t) {
            // Startup failed: log it and show the error on screen instead of closing the app.
            logCrash("onCreate", t);
            showStartupError(t);
        }
    }

    /** Builds the whole UI. Any exception here is caught by onCreate and shown on screen. */
    void startUi() {
        workDir = new File(getFilesDir(), "work");
        prefs = getSharedPreferences("spdflasher", MODE_PRIVATE);
        // Draw behind the system bars on every Android version (Android 15+ forces it); buildRoot() adds the insets as padding.
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        applyPalette();
        rootMode = prefs.getBoolean("root", false);
        backupDir = resolveBackupDir();
        fdlRoot = resolveFdlRoot();
        inputDir = resolveInputDir();
        inputDir.mkdirs(); workDir.mkdirs(); fdlRoot.mkdirs();
        chipId = prefs.getString("chip", null);
        brandId = prefs.getString("brand", null);
        hexMode = prefs.getInt("hex", 0);
        rebootMode = prefs.getInt("reboot", 0);
        filesSub = SUB_INPUT;
        if (chipId != null && Profiles.find(chipId) == null) { chipId = null; brandId = null; }
        tabDevice.ensurePreset();

        runner = new SpdRunner(this, this);
        runner.setSharedDir(backupDir);
        setContentView(buildRoot());
        registerBackCallback();
        append("Unisoc Tool by Kryvexx - wraps TomKing's spd_dump (libusb) for Unisoc/Spreadtrum phones.\n"
                + "Backups: " + backupDir.getAbsolutePath() + "\nLoaders: " + fdlRoot.getAbsolutePath() + "\nInput: " + inputDir.getAbsolutePath() + "\n\n");
        renderAll();
        selectTab(TAB_DEVICE);
        if (!prefs.getBoolean("riskAck", false)) showRiskNotice();
    }

    /** Plain, theme-independent screen with the startup stack trace, so the error can be read and copied. */
    void showStartupError(Throwable t) {
        try {
            TextView tv = new TextView(this);
            tv.setTextColor(0xFF000000);
            tv.setBackgroundColor(0xFFFFFFFF);
            tv.setTextSize(12);
            tv.setPadding(40, 160, 40, 40);   // top padding clears the status bar (the window is edge-to-edge)
            tv.setTextIsSelectable(true);
            tv.setText("Unisoc Tool failed to start.\n\n" + android.util.Log.getStackTraceString(t)
                    + "\n\nThe same text is saved to crash.txt in the backup folder.");
            ScrollView sv = new ScrollView(this);
            sv.addView(tv);
            setContentView(sv);
        } catch (Throwable ignored) { }
    }

    /** Writes any uncaught exception's stack trace to a readable crash.txt so crashes can be diagnosed from a file manager. */
    void installCrashLogger() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            logCrash(t == null ? "?" : t.getName(), e);
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    /** crash.txt next to the backups when that folder is writable, else the app's external folder, else private storage. */
    File crashFile() {
        File d = sharedBackupDir();
        if (!d.isDirectory() && !d.mkdirs()) d = null;
        if (d == null || !d.canWrite()) {
            File ext = getExternalFilesDir(null);
            d = ext != null && ext.canWrite() ? ext : getFilesDir();
        }
        return new File(d, "crash.txt");
    }

    /** Appends a timestamped stack trace to crash.txt. Never throws. */
    void logCrash(String threadName, Throwable e) {
        try {
            try (PrintWriter pw = new PrintWriter(new FileWriter(crashFile(), true))) {
                pw.println("\n----- " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                        + "  thread=" + threadName + " -----");
                pw.println(android.util.Log.getStackTraceString(e));
            }
        } catch (Exception ignored) { }
    }

    /**
     * Runs a tab's render logic with a recovery net: a bug or a device-specific filesystem/permission
     * quirk inside one screen no longer takes the whole app down. The exception is logged to crash.txt
     * (same file/format the global handler uses) and that one tab shows a retry card instead.
     */
    void safeRender(LinearLayout box, Runnable body) {
        try {
            body.run();
        } catch (Throwable e) {
            logCrash("main", e);
            showRenderError(box, e);
        }
    }

    void showRenderError(LinearLayout box, Throwable e) {
        if (box == null) return;
        box.removeAllViews();
        Ui.Card c = Ui.card(this, Ui.RED_BG);
        c.addView(Ui.text(this, "This screen hit a problem and couldn't load.", 15, Ui.RED_TEXT, true), Ui.fullLp(this, 0, 8));
        String msg = e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
        TextView detail = Ui.mono(this, msg, 12, Ui.RED_TEXT);
        detail.setLineSpacing(0, 1.2f);
        c.addView(detail, Ui.fullLp(this, 0, 10));
        c.addView(Ui.text(this, "Logged to crash.txt in the backup folder. Tap below to retry.", 12, Ui.MUTED, false), Ui.fullLp(this, 0, 10));
        c.addView(Ui.outlineButton(this, "Try again", v -> renderAll()), Ui.fullLp(this, 4, 0));
        box.addView(c, Ui.fullLp(this, 0, 8));
    }

    // ------------------------------------------------------------------ backup folder / storage access

    /** Folder the user asked for: /storage/emulated/0/SPD-FLASHER. */
    @SuppressWarnings("deprecation")
    File sharedBackupDir() {
        return new File(Environment.getExternalStorageDirectory(), "SPD-FLASHER");
    }

    boolean hasAllFiles() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        if (Build.VERSION.SDK_INT >= 23)
            return checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        return true;
    }

    boolean usingSharedBackup() {
        return backupDir != null && backupDir.equals(sharedBackupDir());
    }

    /** SPD-FLASHER on shared storage when we may write there, else the app's own external folder. */
    File resolveBackupDir() {
        File shared = sharedBackupDir();
        if (hasAllFiles()) {
            shared.mkdirs();
            if (shared.isDirectory() && shared.canWrite()) return shared;
        }
        File ext = getExternalFilesDir("backup");
        File d = ext != null ? ext : new File(getFilesDir(), "backup");
        d.mkdirs();
        return d;
    }

    /**
     * Loaders live in /storage/emulated/0/SPD-FLASHER/FDLS/<chip>/<brand>/ when storage access is granted,
     * so they are easy to copy in by hand; otherwise in the app's private folder.
     */
    File resolveFdlRoot() {
        File priv = new File(getFilesDir(), "fdl");
        File root = priv;
        if (usingSharedBackup()) {
            File shared = new File(sharedBackupDir(), "FDLS");
            shared.mkdirs();
            if (shared.isDirectory() && shared.canWrite()) root = shared;
        }
        root.mkdirs();
        if (!root.equals(priv)) {
            // move loaders from the old private location the first time
            if (DeviceTab.listProfilesIn(root).isEmpty() && !DeviceTab.listProfilesIn(priv).isEmpty()) copyTree(priv, root);
        }
        // empty chip/brand folders, so the layout is visible in a file manager
        for (Profiles.Chip c : Profiles.CHIPS)
            for (String b : c.brands) new File(root, c.id + "/" + b.toLowerCase(Locale.US)).mkdirs();
        return root;
    }

    /** Images to flash: /storage/emulated/0/SPD-FLASHER/input when storage access is granted. */
    File resolveInputDir() {
        File priv = new File(getFilesDir(), "input");
        File dir = priv;
        if (usingSharedBackup()) {
            File shared = new File(sharedBackupDir(), "input");
            shared.mkdirs();
            if (shared.isDirectory() && shared.canWrite()) dir = shared;
        }
        dir.mkdirs();
        if (!dir.equals(priv)) copyTree(priv, dir);
        return dir;
    }

    static void copyTree(File from, File to) {
        File[] kids = from.listFiles();
        if (kids == null) return;
        to.mkdirs();
        for (File k : kids) {
            File dest = new File(to, k.getName());
            if (k.isDirectory()) { copyTree(k, dest); continue; }
            if (dest.exists()) continue;
            try (InputStream in = new FileInputStream(k); OutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } catch (IOException ignored) {
            }
        }
    }

    /** Shown once, at the first start: flashing can brick a phone, so the user has to read and accept it. */
    void showRiskNotice() {
        Ui.dialog(this).setTitle("Before you start")
                .setMessage("Unisoc Tool writes directly to your phone's partitions. A wrong loader, a wrong address or a bad image "
                        + "can permanently brick the phone, and flashing or erasing cannot always be undone.\n\n"
                        + "Before you flash anything:\n"
                        + "1. Back up IMEI & NV and persist (Operations tab).\n"
                        + "2. Use the loader that matches your chip.\n"
                        + "3. Keep the cable connected and the screen on.\n\n"
                        + "You use it at your own risk.")
                .setCancelable(false)
                .setPositiveButton("I understand", (d, w) -> prefs.edit().putBoolean("riskAck", true).apply())
                .show();
    }

    void requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivityForResult(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())), REQ_STORAGE);
            } catch (RuntimeException e) {
                startActivityForResult(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION), REQ_STORAGE);
            }
        } else if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    android.Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_STORAGE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req == REQ_STORAGE) refreshBackupDir();
    }

    void refreshBackupDir() {
        File old = backupDir;
        backupDir = resolveBackupDir();
        fdlRoot = resolveFdlRoot();
        inputDir = resolveInputDir();
        tabDevice.ensurePreset();
        runner.setSharedDir(backupDir);
        if (!backupDir.equals(old)) append("Backup folder: " + backupDir.getAbsolutePath() + "\nLoaders folder: " + fdlRoot.getAbsolutePath() + "\n");
        if (!busy) renderAll();
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter();
        f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(usbReceiver, f);
        if (backupDir != null && !busy && !backupDir.equals(resolveBackupDir())) refreshBackupDir();
        if (currentTab == TAB_DEVICE) tabDevice.renderDevice();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(usbReceiver); } catch (IllegalArgumentException ignored) { }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration cfg) {
        super.onConfigurationChanged(cfg);
        // uiMode is handled in-place (no recreate), so re-apply the light/dark palette here
        applyPalette();
        main.post(() -> { renderAll(); });
    }

    /** Light or dark palette follows the system night mode; accent theme comes from prefs. */
    void applyPalette() {
        boolean dark = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        Ui.applyTheme(this, prefs.getInt("theme", 0), dark);
        // Bars are transparent: the root view's own background shows through. (The colour setters are ignored on
        // Android 15+, where this is already the behaviour.)
        getWindow().setStatusBarColor(0);
        getWindow().setNavigationBarColor(0);
        if (Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);
        WindowInsetsControllerCompat wic = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        wic.setAppearanceLightStatusBars(!dark);       // dark icons on the light palette
        wic.setAppearanceLightNavigationBars(!dark);
    }

    /** Used by Android 12 and older, and by apps below targetSdk 36. */
    @Override
    public void onBackPressed() { handleBack(); }

    android.window.OnBackInvokedCallback backCallback;

    /**
     * From targetSdk 36 the system no longer calls onBackPressed(), so on Android 13+ the same logic is
     * registered as a back callback. Without it, back would close the screen even while a session runs.
     */
    void registerBackCallback() {
        if (Build.VERSION.SDK_INT < 33 || backCallback != null) return;
        backCallback = this::handleBack;
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
    }

    void handleBack() {
        if (busy) {
            toast("Session still running - moved to background");
            moveTaskToBack(true);
        } else if (currentTab != TAB_DEVICE) {
            selectTab(TAB_DEVICE);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
            backCallback = null;
        }
    }

    // ------------------------------------------------------------------ shell: top bar, tabs, bottom nav

    int dp(float v) { return Ui.dp(this, v); }

    View buildRoot() {
        LinearLayout root = Ui.vbox(this);
        root.setBackgroundColor(Ui.BG);
        // System bar insets: the top, sides and cutouts become padding. The bottom stays free for the navigation bar,
        // which pads itself for the gesture area; when the keyboard is open the content is lifted above it.
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, Math.max(0, ime.bottom - bars.bottom));
            return insets;
        });

        // top bar: M3 icon buttons around the logo and the title block
        LinearLayout bar = new Ui.CappedRow(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(8), dp(10), dp(6));
        bar.addView(barButton(Icons.INFO, v -> tabSettings.showAbout()));
        FrameLayout logoBadge = new FrameLayout(this);
        logoBadge.setBackground(Ui.round(this, Ui.ICON_BG, 14));
        ImageView logo = new ImageView(this);
        logo.setImageDrawable(new Logo());
        logoBadge.addView(logo, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        bar.addView(logoBadge, Ui.lp(this, dp(38), dp(38), 0, 0, 10, 0));
        LinearLayout titleBox = Ui.vbox(this);
        titleBox.addView(Ui.text(this, "Unisoc Tool", 20, Ui.TEXT, true));
        titleBox.addView(Ui.badge(this, "BY KRYVEXX", Ui.ON_ACCENT, Ui.ACCENT), Ui.wrapLp(this, 0, 3, 0, 0));
        bar.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(barButton(Icons.REFRESH, v -> onRefresh()));
        bar.addView(barButton(Icons.SETTINGS, v -> tabSettings.showSettings()));
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barLp.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(bar, barLp);

        // Material 3 linear progress indicator (a ProgressBar subclass, so the field type stays the same)
        com.google.android.material.progressindicator.LinearProgressIndicator indicator =
                new com.google.android.material.progressindicator.LinearProgressIndicator(this);
        indicator.setIndeterminate(true);
        indicator.setIndicatorColor(Ui.ACCENT);
        indicator.setTrackColor(Ui.alpha(Ui.ACCENT, 0.18f));
        indicator.setVisibility(View.GONE);
        progress = indicator;
        root.addView(progress, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT, dp(3), 16, 0, 16, 4));

        statusLine = Ui.text(this, "", 12, Ui.ACCENT, true);
        statusLine.setPadding(dp(14), 0, dp(14), dp(3));
        statusLine.setVisibility(View.GONE);
        root.addView(statusLine);

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        deviceBox = addScrollTab(content, TAB_DEVICE);
        opsBox = addScrollTab(content, TAB_OPS);
        filesBox = addScrollTab(content, TAB_FILES);
        View console = tabConsole.buildConsole();
        tabViews[TAB_CONSOLE] = console;
        content.addView(console, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // Material 3 navigation bar: tonal active pill, labelled items, same four tabs as before.
        com.google.android.material.bottomnavigation.BottomNavigationView nav =
                new com.google.android.material.bottomnavigation.BottomNavigationView(this);
        navBar = nav;
        int[] glyphs = {Icons.PHONE, Icons.CHIP, Icons.FOLDER, Icons.TERMINAL};
        String[] labels = {"Device", "Operations", "Files", "Console"};
        for (int i = 0; i < 4; i++) {
            nav.getMenu().add(0, i, i, labels[i]).setIcon(new Icons(glyphs[i], Ui.TEXT));
        }
        nav.setLabelVisibilityMode(com.google.android.material.navigation.NavigationBarView.LABEL_VISIBILITY_LABELED);
        nav.setBackgroundColor(Ui.CARD);
        nav.setItemActiveIndicatorColor(android.content.res.ColorStateList.valueOf(Ui.CHIP_TOP));
        nav.setItemTextColor(new android.content.res.ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{Ui.ACCENT, Ui.MUTED}));
        nav.setOnItemSelectedListener(item -> { selectTab(item.getItemId()); return true; });
        root.addView(nav, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return root;
    }

    View barButton(int kind, View.OnClickListener l) {
        View v = Ui.iconButton(this, kind, Ui.ACCENT, l);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        return v;
    }

    LinearLayout addScrollTab(FrameLayout parent, int tab) {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout box = new Ui.Capped(this);
        box.setPadding(dp(12), dp(6), dp(12), dp(18));
        sv.setFillViewport(true);
        sv.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        parent.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        tabViews[tab] = sv;
        return box;
    }

    void selectTab(int tab) {
        currentTab = tab;
        for (int i = 0; i < 4; i++) {
            tabViews[i].setVisibility(i == tab ? View.VISIBLE : View.GONE);
        }
        // setChecked does not fire the listener, so this cannot loop back into selectTab
        if (navBar != null) navBar.getMenu().getItem(tab).setChecked(true);
        animateTiles = animOn();
        if (tab == TAB_DEVICE) safeRender(deviceBox, tabDevice::renderDevice);
        else if (tab == TAB_OPS) safeRender(opsBox, tabOps::renderOps);
        else if (tab == TAB_FILES) tabFiles.renderFiles();
        animateTiles = false;
        if (animOn()) {
            View v = tabViews[tab];
            v.setAlpha(0f);
            v.setTranslationY(dp(12));
            v.animate().alpha(1f).translationY(0f).setDuration(220).start();
        }
        if (navBar != null) haptic(navBar);
    }

    boolean animateTiles;
    int tileIndex;
    android.animation.ObjectAnimator pulse;

    boolean animOn() { return prefs != null && prefs.getBoolean("anim", true); }

    void haptic(View v) {
        if (prefs != null && prefs.getBoolean("haptic", true)) v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
    }

    void renderAll() {
        safeRender(deviceBox, tabDevice::renderDevice);
        safeRender(opsBox, tabOps::renderOps);
        tabFiles.renderFiles();
    }

    void onRefresh() {
        renderAll();
        toast("Refreshed");
    }

    // ------------------------------------------------------------------ Device tab









    // ------------------------------------------------------------------ profile state









    /** The partition-size file of the active device profile, or null when no profile is chosen. */
    File sizesFile() {
        String name = PartitionTable.fileName(chipId, brandId);
        return name == null ? null : new File(workDir, name);
    }

    /** How many console logs to keep in Backup Files/logs (Settings: 5 to 200, default 20). */
    int logKeep() {
        return Math.max(5, Math.min(200, prefs.getInt("logKeep", 20)));
    }

    /** The operation history, kept in the private work folder. */
    File historyFile() {
        return new File(workDir, "history.txt");
    }

    /** Adds one finished session to the operation history. Never throws. */
    void recordHistory(String summary, int rc, long startedMs) {
        String result = rc == 0 ? "ok" : rc < 0 ? "error" : "failed (exit " + rc + ")";
        try {
            File f = historyFile();
            String line = History.line(startedMs, TimeZone.getDefault(), result, System.currentTimeMillis() - startedMs, summary);
            History.write(f, History.appendTrimmed(History.read(f), line));
        } catch (IOException | RuntimeException e) {
            log("Could not record the operation history: " + e.getMessage() + "\n");
        }
    }

    void savePrefs() {
        prefs.edit().putString("chip", chipId).putString("brand", brandId)
                .putInt("hex", hexMode).putInt("reboot", rebootMode).apply();
    }






    // ------------------------------------------------------------------ Operations tab

























    // ------------------------------------------------------------------ repartition (XML)




    // ------------------------------------------------------------------ .pac firmware flashing







    // ------------------------------------------------------------------ running a session

    /** @param exitMode 0..3 index into REBOOT_CMDS, or -1 to leave the session open for typed commands */
    void startSession(List<String> actions, int exitMode) {
        List<String> args = buildSessionArgs(actions, exitMode, true);
        if (args != null) startSessionFull(args);
    }

    /**
     * Standard download-mode argument list: loaders, then the FDL2 stage verbs.
     * @param execFdl2 false for a stub-only session (bare FDL1), used by the unlock flow
     */
    List<String> buildSessionArgs(List<String> actions, int exitMode, boolean execFdl2) {
        List<String> args = new ArrayList<>();
        args.add("--verbose"); args.add("1");
        String exec = hexMode == 0 ? tabDevice.addr("exec") : hexMode == 1 ? tabDevice.addr("alt") : "";
        if (!exec.isEmpty()) {
            if (!ADDR.matcher(exec).matches()) { toast("Invalid exec_addr in the Device tab"); return null; }
            args.add("exec_addr"); args.add(exec);
        }
        args.add("fdl"); args.add(tabDevice.fdlFile(1).getAbsolutePath()); args.add(tabDevice.addr("fdl1"));
        if (execFdl2) {
            args.add("fdl"); args.add(tabDevice.fdlFile(2).getAbsolutePath()); args.add(tabDevice.addr("fdl2"));
            args.add("exec");
        }
        args.add("path"); args.add(workDir.getAbsolutePath());
        args.addAll(actions);
        if (exitMode >= 0) args.add(REBOOT_CMDS[exitMode]);
        return args;
    }

    /** Runs one spd_dump process; hands the result to {@link #sessionDone} on the main thread afterwards. */
    void startSessionFull(final List<String> args) {
        if (busy) { toast("A session is already running"); return; }
        String problem = tabDevice.profileProblem();
        if (problem != null) { toast(problem); return; }

        int wait = Math.max(5, Math.min(600, prefs.getInt("wait", 60)));
        runner.setRoot(rootMode);
        runner.setSharedDir(backupDir);
        final StepDone done = sessionDone;
        sessionDone = null;
        setBusy(true);
        selectTab(TAB_CONSOLE);
        final int logMark = logBuf.length();   // this session's output starts here (saved to a file when it ends)
        final Map<String, String> before = snapshotBackups();   // backups as they are now, to find the ones this session writes
        final long started = System.currentTimeMillis();
        final String histSummary = History.summarize(args);
        tabConsole.releaseScroll();
        new Thread(() -> {
            int rc = -1;
            try {
                rc = runner.run(workDir, args, wait);
                if (rc == 0) stampChangedBackups(before);
            } catch (Throwable t) {
                // Any unexpected failure must still release the busy state, or the app stays locked.
                logCrash("spd-session", t);
                log("Session error: " + t + "\n");
            } finally {
                final int result = rc;
                main.post(() -> {
                    setBusy(false);
                    lastSessionText = logBuf.substring(Math.min(logMark, logBuf.length()));
                    tabConsole.saveLog(lastSessionText);
                    tabFiles.renderFiles();
                    recordHistory(histSummary, result, started);
                    if (done != null) done.go(result == 0);
                });
            }
        }, "spd-session").start();
    }

    interface StepDone { void go(boolean ok); }

    StepDone sessionDone;
    /** Console text of the session that ended last (the partition table step reads it). */
    String lastSessionText = "";

    /** Name -> size and time of every backup file, taken before a session so the files it writes can be found. */
    Map<String, String> snapshotBackups() {
        Map<String, String> m = new HashMap<>();
        for (File f : listFiles(backupDir)) m.put(f.getName(), f.length() + ":" + f.lastModified());
        return m;
    }

    /** After a successful session: saves a SHA-256 checksum next to each backup file it wrote or changed. */
    void stampChangedBackups(Map<String, String> before) {
        int n = 0;
        for (File f : listFiles(backupDir)) {
            if ((f.length() + ":" + f.lastModified()).equals(before.get(f.getName()))) continue;
            try {
                BackupIntegrity.stamp(f);
                n++;
            } catch (IOException e) {
                log("Could not save the checksum for " + f.getName() + ": " + e.getMessage() + "\n");
            }
        }
        if (n > 0) log("Saved SHA-256 checksums for " + n + " backup file(s).\n");
    }

    void setBusy(boolean b) {
        busy = b;
        if (progress != null) progress.setVisibility(b ? View.VISIBLE : View.GONE);
        if (b && prefs.getBoolean("keepOn", true)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!b && statusText.startsWith("Waiting")) status("");
        updateStatusLine();
    }

    // ------------------------------------------------------------------ bootloader unlock (CVE-2022-38694)



    /**
     * Auto-detect exec_addr from the selected FDL2: the known universal UMS9230 loaders
     * carry well-documented entry addresses, so matching fingerprint fills the fields.
     * Saves per chip so a user-typed value always wins again after another edit.
     */
    void autoDetectExec() {
        if (chipId == null) return;
        File f2 = tabDevice.fdlFile(2);
        if (!f2.isFile() || f2.length() == 0) return;
        try {
            String sha = tabOps.fileSha256(f2);
            if (!UnlockFlow.FDL2_DL_SHA256.equals(sha) && !UnlockFlow.FDL2_CBOOT_SHA256.equals(sha)) return;
            String exec = "0x65015f08", alt = "0x65015f48";
            if (exec.equals(tabDevice.addr("exec")) && alt.equals(tabDevice.addr("alt"))) return;
            prefs.edit().putString(chipId + ".exec", exec).putString(chipId + ".alt", alt).apply();
            log("Auto-detected exec_addr " + exec + " (alt " + alt + ") from FDL2\n");
        } catch (Exception ignored) { }
    }





    // ------------------------------------------------------------------ unlock loaders (custom files)




















    // ------------------------------------------------------------------ Files tab

    File[] listFiles(File dir) {
        File[] f = dir.listFiles();
        if (f == null) return new File[0];
        List<File> out = new ArrayList<>();
        for (File x : f) if (x.isFile() && !BackupIntegrity.isSidecar(x)) out.add(x);
        File[] arr = out.toArray(new File[0]);
        Arrays.sort(arr, Comparator.comparing(File::getName));
        return arr;
    }










    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == REQ_STORAGE) { refreshBackupDir(); return; }
        if (result != RESULT_OK || data == null) return;
        if (req == REQ_IMAGES) {
            final List<Uri> uris = new ArrayList<>();
            ClipData cd = data.getClipData();
            if (cd != null) for (int i = 0; i < cd.getItemCount(); i++) uris.add(cd.getItemAt(i).getUri());
            else if (data.getData() != null) uris.add(data.getData());
            tabFiles.importImages(uris);
        } else if (data.getData() != null) {
            Uri uri = data.getData();
            if (req == REQ_FDL1) tabFiles.importFdl(uri, 1);
            else if (req == REQ_FDL2) tabFiles.importFdl(uri, 2);
            else if (req == REQ_UNLOCK_SPL) tabUnlock.importUnlockFile(uri, true);
            else if (req == REQ_UNLOCK_UBOOT) tabUnlock.importUnlockFile(uri, false);
            else if (req == REQ_EXPORT) tabFiles.doExport(uri);
            else if (req == REQ_XML) tabOps.importPartitionXml(uri);
            else if (req == REQ_PAC) tabOps.importPac(uri);
        }
    }




    // ------------------------------------------------------------------ Console tab






    // ------------------------------------------------------------------ dialogs




    void confirm(String title, String msg, String yes, final Runnable ok) {
        Ui.dialog(this).setTitle(title).setMessage(msg).setNegativeButton("Cancel", null)
                .setPositiveButton(yes, (d, w) -> ok.run()).show();
    }

    void confirmTyped(String title, String msg, final String word, final Runnable ok) {
        final EditText input = dialogField("Type " + word + " to confirm", "");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);

        // Message goes inside a scrollable panel, the confirm field is pinned below it
        // (setMessage+setView together gets the field clipped off-screen on long text).
        TextView body = Ui.text(this, msg, 14, Ui.TEXT, false);
        int pad = dp(16);
        FrameLayout sc = new FrameLayout(this);
        sc.addView(body, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(sc);
        LinearLayout box = Ui.vbox(this);
        box.setPadding(pad, dp(8), pad, 0);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        box.addView(scroll, scLp);
        box.addView(Ui.text(this, "Type " + word + " below, then press Proceed", 13, Ui.MUTED, false),
                Ui.fullLp(this, 12, 4));
        box.addView(Ui.wrapEdit(input, null), Ui.fullLp(this, 4, 4));

        AlertDialog dlg = Ui.dialog(this).setTitle(title)
                .setView(box)
                .setNegativeButton("Cancel", null).setPositiveButton("Proceed", (d, w) -> ok.run()).create();
        dlg.show();
        Ui.styleDialog(dlg);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(Math.min(dp(360), getResources().getDisplayMetrics().widthPixels - dp(32)),
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
        gateOnWord(dlg, input, word);
    }

    void gateOnWord(AlertDialog dlg, EditText input, final String word) {
        final android.widget.Button pos = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
        pos.setEnabled(false);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { pos.setEnabled(s.toString().trim().equalsIgnoreCase(word)); }
        });
    }

    EditText dialogField(String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        return e;
    }

    /** Stacks dialog content with Material 3 text fields around every EditText. */
    LinearLayout dialogBox(View... views) {
        LinearLayout box = Ui.vbox(this);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        for (View v : views) {
            View w = v instanceof EditText ? Ui.wrapEdit((EditText) v, null) : v;
            box.addView(w, Ui.fullLp(this, 4, 4));
        }
        return box;
    }

    // ------------------------------------------------------------------ SpdRunner.Listener / log

    @Override
    public void log(final String s) {
        main.post(() -> append(s));
    }

    @Override
    public void status(final String s) {
        main.post(() -> { statusText = s; updateStatusLine(); });
    }

    void updateStatusLine() {
        if (statusLine == null) return;
        boolean show = busy || !statusText.isEmpty();
        statusLine.setVisibility(show ? View.VISIBLE : View.GONE);
        statusLine.setText(busy && statusText.isEmpty() ? "Session running..." : statusText);
    }

    /** Colours console lines: errors red, warnings/reconnects amber, success green, commands blue. */
    CharSequence colorize(CharSequence text) {
        if (text.length() > 60_000) return text;
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(text);
        String s = text.toString();
        int start = 0;
        while (start < s.length()) {
            int end = s.indexOf('\n', start);
            if (end < 0) end = s.length();
            String line = s.substring(start, end).toLowerCase(Locale.US);
            int color = 0;
            if (ConsoleSearch.isErrorLine(line)) color = 0xFFFF7A90;
            else if (line.contains("[reconnect]") || line.contains("warn") || line.contains("waiting")) color = 0xFFF5C563;
            else if (line.contains("done") || line.contains("success") || line.contains("finished")
                    || line.contains("exited with code 0]") || line.contains("reopened")) color = 0xFF7DDBA8;
            else if (line.startsWith("$ ") || line.startsWith("> ")) color = 0xFF64D8F0;
            if (color != 0 && end > start)
                sb.setSpan(new android.text.style.ForegroundColorSpan(color), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            start = end + 1;
        }
        return sb;
    }

    void append(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\r') { pendingCr = true; continue; }
            if (pendingCr) {
                pendingCr = false;
                if (c != '\n') logBuf.setLength(logBuf.lastIndexOf("\n") + 1);
            }
            logBuf.append(c);
        }
        if (logBuf.length() > 200_000) {
            int cut = logBuf.indexOf("\n", 60_000);
            logBuf.delete(0, cut < 0 ? 60_000 : cut + 1);
        }
        if (!flushScheduled) {
            flushScheduled = true;
            main.postDelayed(() -> {
                flushScheduled = false;
                logView.setText(tabConsole.decorate(colorize(logBuf)));
                if (!tabConsole.holdScroll()) logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
            }, 120);
        }
    }

    // ------------------------------------------------------------------ helpers

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    static List<String> list(String... a) {
        return new ArrayList<>(Arrays.asList(a));
    }

    static String join(List<String> l) { return Util.join(l); }

    /** "boot.img" -> "boot"; null if the result is not a valid partition name. */
    static String partFromName(String file) { return Util.partFromName(file); }

    static String sizeText(long b) { return Util.sizeText(b); }

    /** Splits on spaces, keeping "double quoted" or 'single quoted' parts together. */
    static List<String> tokenize(String s) { return Util.tokenize(s); }

    static void deleteRecursive(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        f.delete();
    }

    static byte[] readAll(File f) throws IOException {
        byte[] b = new byte[(int) f.length()];
        try (InputStream in = new FileInputStream(f)) {
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
        }
        return b;
    }

    static void writeAll(File f, byte[] b) throws IOException {
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(b);
        }
    }

    void assetCopy(String asset, File dest) throws IOException {
        try (InputStream in = getAssets().open(asset); OutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[1 << 16];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        }
    }

    void copy(Uri uri, File dest, long expected) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(dest)) {
            if (in == null) throw new IOException("cannot open file");
            byte[] buf = new byte[1 << 17];
            long total = 0, next = 256L << 20;
            int r;
            while ((r = in.read(buf)) > 0) {
                out.write(buf, 0, r);
                total += r;
                if (expected > 0 && total >= next) {
                    log("Copied " + (total >> 20) + " / " + (expected >> 20) + " MB\n");
                    next += 256L << 20;
                }
            }
        }
    }

    String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0 && c.getString(i) != null) return c.getString(i);
            }
        } catch (Exception ignored) { }
        String s = uri.getLastPathSegment();
        return s != null ? s : "file.bin";
    }

    long querySize(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.SIZE);
                if (i >= 0 && !c.isNull(i)) return c.getLong(i);
            }
        } catch (Exception ignored) { }
        return -1;
    }
}

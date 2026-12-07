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

public class MainActivity extends Activity implements SpdRunner.Listener {

    private static final int REQ_IMAGES = 1, REQ_FDL1 = 2, REQ_FDL2 = 3, REQ_EXPORT = 4, REQ_XML = 5, REQ_STORAGE = 6,
            REQ_UNLOCK_SPL = 7, REQ_UNLOCK_UBOOT = 8, REQ_PAC = 9;
    private static final int TAB_DEVICE = 0, TAB_OPS = 1, TAB_FILES = 2, TAB_CONSOLE = 3;
    private static final int SUB_INPUT = 0, SUB_BACKUP = 1, SUB_FDL = 2;

    private static final Pattern ADDR = Pattern.compile("^(0[xX][0-9a-fA-F]+|[0-9]+)$");
    private static final Pattern PART = Pattern.compile("^[A-Za-z0-9_\\-]+$");
    /** Partitions that can leave a phone unbootable or hold unique device data. */
    private static final Set<String> RISKY = new HashSet<>(Arrays.asList(
            "persist", "splloader", "uboot", "uboot_a", "uboot_b", "sml", "trustos", "teecfg",
            "fixnv1", "fixnv2", "runtimenv1", "runtimenv2", "prodnv", "nvitem", "miscdata", "misc",
            "l_fixnv1", "l_fixnv2", "l_runtimenv1", "l_runtimenv2", "l_modem", "l_deltanv", "frp"));
    private static final String[] NV_PARTS = {
            "miscdata", "prodnv", "l_fixnv1", "l_fixnv2", "l_runtimenv1", "l_runtimenv2"};
    /** Android bootloader control block that makes recovery wipe userdata (shipped by the source repo). */
    private static final String MISC_WIPE_SHA256 =
            "bd6b67e852d6072e6fb87040f2ac40216d5b661b7fa661e7024569ecf8ddb3a7";
    private static final String[] REBOOT_LABELS = {"System", "Recovery", "Fastboot", "Power Off"};
    private static final String[] REBOOT_CMDS = {"reset", "reboot-recovery", "reboot-fastboot", "poweroff"};
    private static final String[] HEX_LABELS = {"Standard", "Alternate", "None"};

    private final Handler main = new Handler(Looper.getMainLooper());
    private SpdRunner runner;
    private volatile boolean busy;
    private SharedPreferences prefs;

    private File inputDir, backupDir, workDir, fdlRoot;

    // user state (persisted)
    private String chipId, brandId;
    private int hexMode, rebootMode, filesSub;
    private boolean rootMode;
    private int currentTab = -1;

    // views
    private final View[] tabViews = new View[4];
    private com.google.android.material.bottomnavigation.BottomNavigationView navBar;
    private LinearLayout deviceBox, opsBox, filesBox;
    private TextView statusLine, logView;
    private android.widget.ProgressBar progress;
    private ScrollView logScroll;
    private EditText stdinInput;

    private final StringBuilder logBuf = new StringBuilder();
    private boolean pendingCr, flushScheduled;
    private String statusText = "";

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            UsbDevice d = i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(i.getAction()) && d != null && !busy) {
                UsbManager um = (UsbManager) getSystemService(Context.USB_SERVICE);
                SpdRunner.requestPermissionEarly(MainActivity.this, um, d);
            }
            main.post(() -> { if (currentTab == TAB_DEVICE) renderDevice(); });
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
    private void startUi() {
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
        ensurePreset();

        runner = new SpdRunner(this, this);
        runner.setSharedDir(backupDir);
        setContentView(buildRoot());
        registerBackCallback();
        append("Unisoc Tool by Kryvexx - wraps TomKing's spd_dump (libusb) for Unisoc/Spreadtrum phones.\n"
                + "Backups: " + backupDir.getAbsolutePath() + "\nLoaders: " + fdlRoot.getAbsolutePath() + "\nInput: " + inputDir.getAbsolutePath() + "\n\n");
        renderAll();
        selectTab(TAB_DEVICE);
        if (!hasAllFiles() && !prefs.getBoolean("askedStorage", false)) {
            prefs.edit().putBoolean("askedStorage", true).apply();
            askStorageAccess();
        }
    }

    /** Plain, theme-independent screen with the startup stack trace, so the error can be read and copied. */
    private void showStartupError(Throwable t) {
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
    private void installCrashLogger() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            logCrash(t == null ? "?" : t.getName(), e);
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    /** Appends a timestamped stack trace to crash.txt. Never throws. */
    private void logCrash(String threadName, Throwable e) {
        try {
            File d = sharedBackupDir();
            if (!d.isDirectory() && !d.mkdirs()) d = null;
            if (d == null || !d.canWrite()) {
                File ext = getExternalFilesDir(null);
                d = ext != null && ext.canWrite() ? ext : getFilesDir();
            }
            try (PrintWriter pw = new PrintWriter(new FileWriter(new File(d, "crash.txt"), true))) {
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
    private void safeRender(LinearLayout box, Runnable body) {
        try {
            body.run();
        } catch (Throwable e) {
            logCrash("main", e);
            showRenderError(box, e);
        }
    }

    private void showRenderError(LinearLayout box, Throwable e) {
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
    private File sharedBackupDir() {
        return new File(Environment.getExternalStorageDirectory(), "SPD-FLASHER");
    }

    private boolean hasAllFiles() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        if (Build.VERSION.SDK_INT >= 23)
            return checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        return true;
    }

    private boolean usingSharedBackup() {
        return backupDir != null && backupDir.equals(sharedBackupDir());
    }

    /** SPD-FLASHER on shared storage when we may write there, else the app's own external folder. */
    private File resolveBackupDir() {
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
    private File resolveFdlRoot() {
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
            if (listProfilesIn(root).isEmpty() && !listProfilesIn(priv).isEmpty()) copyTree(priv, root);
        }
        // empty chip/brand folders, so the layout is visible in a file manager
        for (Profiles.Chip c : Profiles.CHIPS)
            for (String b : c.brands) new File(root, c.id + "/" + b.toLowerCase(Locale.US)).mkdirs();
        return root;
    }

    /** Images to flash: /storage/emulated/0/SPD-FLASHER/input when storage access is granted. */
    private File resolveInputDir() {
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

    private static void copyTree(File from, File to) {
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

    private void askStorageAccess() {
        Ui.dialog(this).setTitle("Backup folder access")
                .setMessage("Backups are saved to\n" + sharedBackupDir().getAbsolutePath()
                        + "\n\nAndroid needs your OK for that: on the next screen allow 'All files access' for Unisoc Tool. "
                        + "Without it, backups go to the app's private folder instead.")
                .setNegativeButton("Not now", null)
                .setPositiveButton("Allow", (d, w) -> requestStorageAccess()).show();
    }

    private void requestStorageAccess() {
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

    private void refreshBackupDir() {
        File old = backupDir;
        backupDir = resolveBackupDir();
        fdlRoot = resolveFdlRoot();
        inputDir = resolveInputDir();
        ensurePreset();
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
        if (currentTab == TAB_DEVICE) renderDevice();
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
    private void applyPalette() {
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

    private android.window.OnBackInvokedCallback backCallback;

    /**
     * From targetSdk 36 the system no longer calls onBackPressed(), so on Android 13+ the same logic is
     * registered as a back callback. Without it, back would close the screen even while a session runs.
     */
    private void registerBackCallback() {
        if (Build.VERSION.SDK_INT < 33 || backCallback != null) return;
        backCallback = this::handleBack;
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
    }

    private void handleBack() {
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

    private int dp(float v) { return Ui.dp(this, v); }

    private View buildRoot() {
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
        bar.addView(barButton(Icons.INFO, v -> showAbout()));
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
        bar.addView(barButton(Icons.SETTINGS, v -> showSettings()));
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
        View console = buildConsole();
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

    private View barButton(int kind, View.OnClickListener l) {
        View v = Ui.iconButton(this, kind, Ui.ACCENT, l);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        return v;
    }

    private LinearLayout addScrollTab(FrameLayout parent, int tab) {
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

    private void selectTab(int tab) {
        currentTab = tab;
        for (int i = 0; i < 4; i++) {
            tabViews[i].setVisibility(i == tab ? View.VISIBLE : View.GONE);
        }
        // setChecked does not fire the listener, so this cannot loop back into selectTab
        if (navBar != null) navBar.getMenu().getItem(tab).setChecked(true);
        animateTiles = animOn();
        if (tab == TAB_DEVICE) safeRender(deviceBox, this::renderDevice);
        else if (tab == TAB_OPS) safeRender(opsBox, this::renderOps);
        else if (tab == TAB_FILES) renderFiles();
        animateTiles = false;
        if (animOn()) {
            View v = tabViews[tab];
            v.setAlpha(0f);
            v.setTranslationY(dp(12));
            v.animate().alpha(1f).translationY(0f).setDuration(220).start();
        }
        if (navBar != null) haptic(navBar);
    }

    private boolean animateTiles;
    private int tileIndex;
    private android.animation.ObjectAnimator pulse;

    private boolean animOn() { return prefs != null && prefs.getBoolean("anim", true); }

    private void haptic(View v) {
        if (prefs != null && prefs.getBoolean("haptic", true)) v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void renderAll() {
        safeRender(deviceBox, this::renderDevice);
        safeRender(opsBox, this::renderOps);
        renderFiles();
    }

    private void onRefresh() {
        renderAll();
        toast("Refreshed");
    }

    // ------------------------------------------------------------------ Device tab

    private List<UsbDevice> unisocDevices() {
        List<UsbDevice> out = new ArrayList<>();
        UsbManager um = (UsbManager) getSystemService(Context.USB_SERVICE);
        if (um == null) return out;
        for (UsbDevice d : um.getDeviceList().values()) {
            if (SpdRunner.isDownloadMode(d)) out.add(d);
        }
        return out;
    }

    private void renderDevice() {
        if (deviceBox == null) return;
        deviceBox.removeAllViews();

        // hero
        Ui.Card hero = Ui.card(this, Ui.HERO, 30, 14);
        LinearLayout heroRow = Ui.hbox(this);
        ImageView hl = new ImageView(this);
        hl.setImageDrawable(new Logo());
        heroRow.addView(hl, Ui.lp(this, dp(42), dp(42), 0, 0, 12, 0));
        LinearLayout ht = Ui.vbox(this);
        ht.addView(Ui.text(this, "Unisoc Tool", 20, Ui.TEXT, true));
        ht.addView(Ui.text(this, "by Kryvexx", 12, Ui.ACCENT, true));
        ht.addView(Ui.text(this, "Unisoc / Spreadtrum toolkit  ·  Root / No Root", 12, Ui.MUTED, false), Ui.fullLp(this, 2, 0));
        LinearLayout pills = Ui.hbox(this);
        boolean linked = !unisocDevices().isEmpty();
        TextView linkBadge = Ui.badge(this, linked ? "CONNECTED" : "NO DEVICE", linked ? Ui.GREEN : Ui.RED_TEXT,
                linked ? Ui.GREEN_BG : Ui.RED_BG);
        pills.addView(linkBadge, Ui.wrapLp(this, 0, 0, 8, 0));
        if (pulse != null) pulse.cancel();
        if (linked && animOn()) {
            pulse = android.animation.ObjectAnimator.ofFloat(linkBadge, "alpha", 1f, 0.45f);
            pulse.setDuration(900);
            pulse.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            pulse.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            pulse.start();
        }
        pills.addView(Ui.badge(this, rootMode ? "ROOT" : "NO ROOT", Ui.ACCENT, 0x55000000));
        ht.addView(pills, Ui.fullLp(this, 10, 0));
        heroRow.addView(ht, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.addView(heroRow);
        deviceBox.addView(hero, Ui.fullLp(this, 8, 8));

        // connection card
        List<UsbDevice> devs = unisocDevices();
        Ui.Card c1 = Ui.card(this, Ui.CARD);
        LinearLayout head = Ui.hbox(this);
        boolean on = !devs.isEmpty();
        head.addView(Ui.iconBox(this, on ? Icons.PLUG : Icons.WARNING, on ? Ui.GREEN_BG : Ui.RED_BG,
                on ? Ui.GREEN : Ui.RED_TEXT, 40), Ui.wrapLp(this, 0, 0, 12, 0));
        head.addView(Ui.text(this, on ? "Unisoc Device Connected" : "No Device Connected", 17, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String idText = on ? String.format(Locale.US, "%04x:%04x", devs.get(0).getVendorId(),
                devs.get(0).getProductId()) : "NONE";
        head.addView(Ui.badge(this, idText.toUpperCase(Locale.US), on ? Ui.GREEN : 0xFFFFFFFF, on ? Ui.GREEN_BG : Ui.RED));
        c1.addView(head);
        String msg = on
                ? "Download-mode device detected on USB. Tap an operation and the app will connect."
                : "Nothing connected yet. Pick an operation first, then plug the phone in (OTG) while holding its download-mode key.";
        TextView m = Ui.text(this, msg, 13, Ui.MUTED, false);
        m.setLineSpacing(0, 1.15f);
        c1.addView(m, Ui.fullLp(this, 12, 0));
        deviceBox.addView(c1, Ui.fullLp(this, 8, 8));

        // connection mode card: Material 3 connected button group, exactly one mode selected
        Ui.Card cm = Ui.card(this, Ui.CARD);
        cm.addView(cardHeader(Icons.KEY, "Connection Mode"));
        com.google.android.material.button.MaterialButtonToggleGroup modes =
                new com.google.android.material.button.MaterialButtonToggleGroup(this);
        modes.setSingleSelection(true);
        modes.setSelectionRequired(true);
        int idNoRoot = View.generateViewId();
        int idRoot = View.generateViewId();
        modes.addView(Ui.segment(this, "No Root (Android USB)", idNoRoot));
        modes.addView(Ui.segment(this, "Root (su)", idRoot));
        modes.check(rootMode ? idRoot : idNoRoot);
        modes.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) setRootMode(checkedId == idRoot);
        });
        cm.addView(modes, Ui.fullLp(this, 10, 0));
        TextView mt = Ui.text(this, rootMode
                ? "Root: the app asks su to open the USB device directly. No Android USB permission pop-ups, and the phone can come back on a new "
                + "USB address without a prompt. Experimental - allow root for this app in Magisk / KernelSU."
                : "No Root: works on any phone. Android hands the app the USB device after you tap OK on the permission dialog.",
                13, Ui.MUTED, false);
        mt.setLineSpacing(0, 1.15f);
        cm.addView(mt, Ui.fullLp(this, 10, 0));
        deviceBox.addView(cm, Ui.fullLp(this, 8, 8));

        // toolchain card
        Ui.Card c2 = Ui.card(this, Ui.CARD);
        c2.addView(cardHeader(Icons.CHIP, "Platform Binaries & Toolchain"));
        c2.addView(Ui.text(this, "Everything is built into the app. No Termux or downloads, and root is optional.", 14, Ui.MUTED, false),
                Ui.fullLp(this, 6, 12));
        boolean fdlOk = hasProfile() && fdlFile(1).isFile() && fdlFile(2).isFile();
        LinearLayout r1 = Ui.hbox(this);
        r1.addView(miniStatus(Icons.BOLT, "spd_dump", "Spreadtrum BROM Engine", true), miniLp(true));
        r1.addView(miniStatus(Icons.PLUG, "libusb 1.0.27", "USB host driver", true), miniLp(false));
        c2.addView(r1, Ui.fullLp(this, 0, 0));
        LinearLayout r2 = Ui.hbox(this);
        r2.addView(miniStatus(Icons.SAVE, "FDL pair", hasProfile() ? chipLabel() + " / " + brandLabel() : "No profile", fdlOk),
                miniLp(true));
        r2.addView(miniStatus(Icons.REFRESH, "Reconnect", "Re-attaches after FDL1", true), miniLp(false));
        c2.addView(r2, Ui.fullLp(this, 8, 0));
        deviceBox.addView(c2, Ui.fullLp(this, 8, 8));

        // profile card
        Ui.Card c3 = Ui.card(this, Ui.CARD);
        LinearLayout h3 = Ui.hbox(this);
        h3.addView(cardHeader(Icons.PHONE, "Device Hardware Profile"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        h3.addView(Ui.button(this, "Auto-Detect", Ui.CHIP_SEL, Ui.TEXT, false, true, v -> autoDetect()));
        c3.addView(h3);

        String problem = profileProblem();
        if (!hasProfile()) {
            c3.addView(Ui.banner(this, Icons.WARNING, "Device setup required: pick a chipset and brand below before running operations.",
                    Ui.RED_BANNER, Ui.RED_TEXT), Ui.fullLp(this, 12, 0));
        } else {
            String ok = "Active profile: " + chipLabel() + " / " + brandLabel() + "\n"
                    + (problem == null ? "FDL pair ready" : problem);
            c3.addView(Ui.banner(this, problem == null ? Icons.CHECK : Icons.WARNING, ok,
                    problem == null ? Ui.BLUE_BANNER : Ui.AMBER_BG, problem == null ? Ui.TEXT : Ui.AMBER),
                    Ui.fullLp(this, 12, 0));
        }

        c3.addView(Ui.text(this, "Chipset Model", 14, Ui.MUTED, true), Ui.fullLp(this, 12, 6));
        ChipGroup chips = Ui.chipGroup(this);
        for (Profiles.Chip chip : Profiles.CHIPS) {
            final Profiles.Chip cc = chip;
            chips.addView(Ui.chip(this, chip.label, chip.id.equals(chipId), v -> selectChip(cc)));
        }
        c3.addView(chips);

        c3.addView(Ui.text(this, "Manufacturer / Brand", 14, Ui.MUTED, true), Ui.fullLp(this, 12, 6));
        Profiles.Chip cur = chipId == null ? null : Profiles.find(chipId);
        if (cur == null) {
            c3.addView(Ui.text(this, "Select a chipset first.", 13, Ui.MUTED, false));
        } else {
            ChipGroup brands = Ui.chipGroup(this);
            for (String b : cur.brands) {
                final String bid = b.toLowerCase(Locale.US);
                brands.addView(Ui.chip(this, b, bid.equals(brandId), v -> selectProfile(chipId, bid)));
            }
            c3.addView(brands);

            c3.addView(Ui.text(this, "Load addresses", 14, Ui.MUTED, true), Ui.fullLp(this, 12, 4));
            c3.addView(Ui.text(this, "Defaults for the chosen chipset. Change them only if your loader documents other values.",
                    13, Ui.MUTED, false), Ui.fullLp(this, 0, 4));
            c3.addView(addrBlock("FDL1 address",
                    "RAM address where the first loader (fdl1.bin) is copied.", "fdl1"), Ui.fullLp(this, 10, 0));
            c3.addView(addrBlock("FDL2 address",
                    "RAM address where the second loader (fdl2.bin) is copied.", "fdl2"), Ui.fullLp(this, 10, 0));
            c3.addView(addrBlock("exec_addr - Standard",
                    "Sent before FDL1 when Hex Mode is Standard (Operations tab). Leave empty if unused.", "exec"),
                    Ui.fullLp(this, 10, 0));
            c3.addView(addrBlock("exec_addr - Alternate",
                    "Sent before FDL1 when Hex Mode is Alternate (Operations tab). Leave empty if unused.", "alt"),
                    Ui.fullLp(this, 10, 0));
        }
        deviceBox.addView(c3, Ui.fullLp(this, 8, 8));
    }

    private void setRootMode(final boolean want) {
        if (busy) { toast("A session is running"); return; }
        if (!want) {
            rootMode = false;
            prefs.edit().putBoolean("root", false).apply();
            renderDevice();
            return;
        }
        toast("Asking for root...");
        new Thread(() -> {
            final boolean ok = SpdRunner.checkRoot();
            main.post(() -> {
                if (ok) {
                    rootMode = true;
                    prefs.edit().putBoolean("root", true).apply();
                } else {
                    toast("Root was not granted. Install Magisk / KernelSU and allow Unisoc Tool, then try again.");
                }
                renderDevice();
            });
        }, "root-check").start();
    }

    private LinearLayout cardHeader(int kind, String label) {
        LinearLayout h = Ui.hbox(this);
        h.addView(Ui.icon(this, kind, 16, Ui.ACCENT), Ui.wrapLp(this, 0, 2, 8, 0));
        h.addView(Ui.text(this, label, 15, Ui.ACCENT, true));
        return h;
    }

    private LinearLayout.LayoutParams miniLp(boolean first) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p.leftMargin = dp(first ? 0 : 4);
        p.rightMargin = dp(first ? 4 : 0);
        return p;
    }

    private View miniStatus(int kind, String name, String sub, boolean ready) {
        Ui.Card l = Ui.card(this, Ui.CARD_DARK, 16, 11);
        LinearLayout top = Ui.hbox(this);
        top.addView(Ui.iconBox(this, kind, ready ? Ui.GREEN_BG : Ui.RED_BG, ready ? Ui.GREEN : Ui.RED_TEXT, 34));
        View sp = new View(this);
        top.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));
        top.addView(Ui.badge(this, ready ? "READY" : "MISSING", ready ? Ui.GREEN : Ui.RED_TEXT,
                ready ? Ui.GREEN_BG : Ui.RED_BG));
        l.addView(top);
        l.addView(Ui.text(this, name, 14, Ui.TEXT, true), Ui.fullLp(this, 8, 0));
        TextView s = Ui.text(this, sub, 12, Ui.MUTED, false);
        l.addView(Ui.ellipsized(s, 1), Ui.fullLp(this, 2, 0));
        return l;
    }

    /** A visible label and description above an address field, so the name stays readable after typing. */
    private View addrBlock(String title, String description, String key) {
        LinearLayout box = Ui.vbox(this);
        box.addView(Ui.text(this, title, 14, Ui.TEXT, true));
        box.addView(Ui.text(this, description, 12, Ui.MUTED, false), Ui.fullLp(this, 2, 0));
        box.addView(addrField(title, key), Ui.fullLp(this, 6, 0));
        return box;
    }

    /** Address text field (Material 3 outlined). The name stays visible above it, so it is never lost after typing. */
    private View addrField(String hint, final String key) {
        TextInputLayout til = Ui.field(this, "Address (hex or decimal)", true);
        final EditText e = til.getEditText();
        e.setText(addr(key));
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                prefs.edit().putString(chipId + "." + key, s.toString().trim()).apply();
            }
        });
        return til;
    }

    // ------------------------------------------------------------------ profile state

    private boolean hasProfile() { return chipId != null && brandId != null; }

    private String chipLabel() {
        Profiles.Chip c = chipId == null ? null : Profiles.find(chipId);
        return c == null ? "-" : c.label;
    }

    private String brandLabel() {
        if (brandId == null) return "-";
        Profiles.Chip c = chipId == null ? null : Profiles.find(chipId);
        if (c != null) for (String b : c.brands) if (b.toLowerCase(Locale.US).equals(brandId)) return b;
        return brandId;
    }

    private File profileDir(String chip, String brand) { return new File(fdlRoot, chip + "/" + brand); }

    private File fdlFile(int n) { return new File(profileDir(chipId, brandId), "fdl" + n + ".bin"); }

    private String addr(String key) {
        Profiles.Chip c = Profiles.find(chipId);
        String def = "";
        if (c != null) def = key.equals("fdl1") ? c.fdl1 : key.equals("fdl2") ? c.fdl2
                : key.equals("exec") ? c.exec : c.execAlt;
        return prefs.getString(chipId + "." + key, def);
    }

    private void selectChip(Profiles.Chip chip) {
        chipId = chip.id;
        brandId = chip.brands.length == 1 ? chip.brands[0].toLowerCase(Locale.US) : null;
        savePrefs();
        ensurePreset();
        autoDetectExec();
        renderAll();
    }

    private void selectProfile(String chip, String brand) {
        chipId = chip;
        brandId = brand;
        savePrefs();
        ensurePreset();
        autoDetectExec();
        renderAll();
    }

    private void savePrefs() {
        prefs.edit().putString("chip", chipId).putString("brand", brandId)
                .putInt("hex", hexMode).putInt("reboot", rebootMode).apply();
    }

    /** The one loader pair bundled with the app: Infinix UMS9230. */
    private void ensurePreset() {
        if (!"ums9230".equals(chipId) || !"infinix".equals(brandId)) return;
        File dir = profileDir("ums9230", "infinix");
        File f1 = new File(dir, "fdl1.bin"), f2 = new File(dir, "fdl2.bin");
        if (f1.isFile() && f2.isFile()) return;
        dir.mkdirs();
        try {
            assetCopy("fdl/ums9230_infinix/fdl1-dl.bin", f1);
            assetCopy("fdl/ums9230_infinix/fdl2-dl.bin", f2);
        } catch (IOException e) {
            toast("Could not unpack the built-in loaders: " + e.getMessage());
        }
    }

    private List<String[]> listProfiles() { return listProfilesIn(fdlRoot); }

    private static List<String[]> listProfilesIn(File root) {
        List<String[]> out = new ArrayList<>();
        File[] chips = root.listFiles();
        if (chips == null) return out;
        Arrays.sort(chips);
        for (File c : chips) {
            File[] brands = c.listFiles();
            if (brands == null) continue;
            Arrays.sort(brands);
            for (File b : brands) {
                String[] files = b.list();
                if (b.isDirectory() && files != null && files.length > 0) out.add(new String[]{c.getName(), b.getName()});
            }
        }
        return out;
    }

    private void autoDetect() {
        if (listProfiles().isEmpty()) {
            chipId = "ums9230";
            brandId = "infinix";
            ensurePreset();
        }
        final List<String[]> found = listProfiles();
        if (found.isEmpty()) { toast("No loader files found. Import them in Files > FDLs."); return; }
        if (found.size() == 1) {
            selectProfile(found.get(0)[0], found.get(0)[1]);
            toast("Profile: " + found.get(0)[0] + " / " + found.get(0)[1]);
            return;
        }
        String[] names = new String[found.size()];
        for (int i = 0; i < names.length; i++) names[i] = found.get(i)[0] + " / " + found.get(i)[1];
        Ui.dialog(this).setTitle("Choose profile").setItems(names,
                (d, w) -> selectProfile(found.get(w)[0], found.get(w)[1])).show();
    }

    /** null if the profile can run operations, otherwise a short reason. */
    private String profileProblem() {
        if (!hasProfile()) return "Select a chipset and brand in the Device tab first.";
        if (!fdlFile(1).isFile() || !fdlFile(2).isFile())
            return "FDL1/FDL2 missing for " + chipLabel() + " / " + brandLabel() + ". Import them in Files > FDLs.";
        if (!ADDR.matcher(addr("fdl1")).matches() || !ADDR.matcher(addr("fdl2")).matches())
            return "Enter valid FDL1 and FDL2 addresses (like 0x65000800) in the Device tab.";
        return null;
    }

    // ------------------------------------------------------------------ Operations tab

    private void renderOps() {
        if (opsBox == null) return;
        opsBox.removeAllViews();
        opsBox.addView(Ui.text(this, "Operations", 20, Ui.TEXT, true), Ui.fullLp(this, 6, 0));
        opsBox.addView(Ui.text(this, "Tap an operation to run it. Plug the phone in after you tap.", 13, Ui.MUTED, false),
                Ui.fullLp(this, 4, 12));

        String problem = profileProblem();
        if (problem != null) {
            opsBox.addView(Ui.banner(this, Icons.WARNING, problem, Ui.RED_BANNER, Ui.RED_TEXT), Ui.fullLp(this, 0, 12));
        }

        Ui.Card opts = Ui.card(this, Ui.CARD);
        opts.addView(Ui.text(this, "Hex Mode (exec_addr)", 14, Ui.TEXT, true));
        opts.addView(Ui.text(this, "Which exec_addr from the Device tab is sent before FDL1. Standard and Alternate use "
                + "their own address; None sends no exec_addr. Only needed for the BROM signature-bypass route.",
                12, Ui.MUTED, false), Ui.fullLp(this, 2, 0));
        ChipGroup hex = Ui.chipGroup(this);
        for (int i = 0; i < HEX_LABELS.length; i++) {
            final int idx = i;
            hex.addView(Ui.chip(this, HEX_LABELS[i], i == hexMode, v -> { hexMode = idx; savePrefs(); renderOps(); }));
        }
        opts.addView(hex, Ui.fullLp(this, 8, 0));
        opts.addView(Ui.divider(this), Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT, 1, 0, 14, 0, 14));
        opts.addView(Ui.text(this, "Reboot Mode After Execution", 14, Ui.TEXT, true));
        ChipGroup rb = Ui.chipGroup(this);
        for (int i = 0; i < REBOOT_LABELS.length; i++) {
            final int idx = i;
            rb.addView(Ui.chip(this, REBOOT_LABELS[i], i == rebootMode, v -> { rebootMode = idx; savePrefs(); renderOps(); }));
        }
        opts.addView(rb, Ui.fullLp(this, 8, 0));
        opsBox.addView(opts, Ui.fullLp(this, 0, 12));

        Tile[] tiles = {
                new Tile(Icons.BOLT, "FLASH", 0, "Flash Partitions", "Write every image in Input Files to its partition", this::opFlash),
                new Tile(Icons.DOWNLOAD, "PAC", 0, "Flash PAC Firmware", "Flash a ResearchDownload .pac package you pick (prompt asks to type continue)", this::opPac),
                new Tile(Icons.CLIPBOARD, "INFO", 0, "Partition Table", "Connect and list the phone's partitions (read-only)", this::opTable),
                new Tile(Icons.BOX, "BACKUP", 0, "Backup Partitions", "Dump chosen partitions to Backup Files", this::opBackup),
                new Tile(Icons.SIGNAL, "IMEI", 0, "Backup IMEI & NV", "Dump miscdata, prodnv and the modem NV partitions", this::opBackupNv),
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
                new Tile(Icons.UNLOCK, "UNLOCK BL", 2, "Bootloader Unlock", "Patch stock SPL + uboot and flash them (CVE-2022-38694, UMS9230)", this::opUnlock),
                new Tile(Icons.WRENCH, "RECOVERY", 3, "Reboot Recovery", "Reboot the device into recovery", () -> opReboot(1)),
                new Tile(Icons.BOLT, "FASTBOOT", 3, "Reboot Fastboot", "Reboot the device into fastbootd", () -> opReboot(2)),
                new Tile(Icons.POWER, "POWER", 3, "Power Off Device", "Shut the device down", () -> opReboot(3)),
                new Tile(Icons.TERMINAL, "CLI", 4, "Custom spd_dump", "Type your own spd_dump commands", this::opCustom),
        };
        tileIndex = 0;
        String[] secNames = {"Flash & data", "Boot & security", "Danger zone", "Device control", "Advanced"};
        int cols = Ui.tileColumns(this);
        for (int s = 0; s < secNames.length; s++) {
            List<Tile> inSec = new ArrayList<>();
            for (Tile t : tiles) if (t.kind == s) inSec.add(t);
            if (inSec.isEmpty()) continue;
            opsBox.addView(Ui.section(this, secNames[s], SECTION_COLORS[s]), Ui.fullLp(this, 14, 8));
            for (int a = 0; a < inSec.size(); a += cols) {
                LinearLayout row = Ui.hbox(this);
                row.setBaselineAligned(false);
                for (int k = 0; k < cols; k++) {
                    View v = a + k < inSec.size() ? tileView(inSec.get(a + k)) : new View(this);
                    row.addView(v, tileLp(k == 0, k == cols - 1));
                }
                opsBox.addView(row, Ui.fullLp(this, 0, 8));
            }
        }
    }

    private static final int[] SECTION_COLORS = {0xFF5CCFE8, 0xFFE58FE0, 0xFFFF8A5A, 0xFF7ADC96, 0xFFF2CE7B};

    private static final class Tile {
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

    private LinearLayout.LayoutParams tileLp(boolean first, boolean last) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        p.leftMargin = dp(first ? 0 : 5);
        p.rightMargin = dp(last ? 0 : 5);
        return p;
    }

    /** One operation tile: a clickable Material 3 card with icon, tag, title and description. */
    private View tileView(final Tile t) {
        final int accent = SECTION_COLORS[t.kind];
        Ui.Card card = Ui.card(this, Ui.mix(Ui.CARD, accent, 0.18f), 26, 12);
        card.setClickable(true);
        card.setOnClickListener(v -> { haptic(v); if (ready()) t.action.run(); });
        card.setOnTouchListener((v, ev) -> {
            if (!animOn()) return false;
            int a = ev.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90).start();
            else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL)
                v.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
            return false;
        });
        if (animateTiles) {
            card.setAlpha(0f);
            card.setTranslationY(dp(18));
            card.animate().alpha(1f).translationY(0f).setStartDelay(Math.min(tileIndex++, 14) * 28L).setDuration(260).start();
        }
        LinearLayout top = Ui.hbox(this);
        top.addView(t.icon != 0
                ? Ui.iconBox(this, t.icon, Ui.mix(Ui.CARD, accent, 0.24f), accent, 40)
                : Ui.iconBox(this, t.glyph, Ui.mix(Ui.CARD, accent, 0.24f), accent, 40));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        top.addView(Ui.badge(this, t.tag, accent, Ui.mix(Ui.CARD, accent, 0.16f)));
        card.addView(top);
        card.addView(Ui.ellipsized(Ui.text(this, t.title, 15, Ui.TEXT, true), 1), Ui.fullLp(this, 10, 0));
        card.addView(Ui.ellipsized(Ui.mono(this, t.desc, 11, Ui.MUTED), 3), Ui.fullLp(this, 3, 0));
        return card;
    }

    /** Common gate for every operation tile. */
    private boolean ready() {
        if (busy) { toast("A session is already running - see the Console tab"); return false; }
        String p = profileProblem();
        if (p != null) { toast(p); return false; }
        for (String k : new String[]{"fdl1", "fdl2"})
            if (!ADDR.matcher(addr(k)).matches()) { toast("Invalid " + k + " address"); return false; }
        return true;
    }

    private void opTable() {
        confirm("Read partition table?", "Connects to the phone and lists its partitions. Nothing is written.", "Run",
                () -> startSession(list("p"), rebootMode));
    }

    private void opFlash() {
        File[] files = inputDir.listFiles();
        if (files == null || files.length == 0) { toast("Add images in Files > Input Files first"); return; }
        Arrays.sort(files);
        final List<String> actions = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean risky = false, touchesNv = false;
        List<String> targets = new ArrayList<>();
        for (File f : files) {
            String part = partFromName(f.getName());
            if (part == null) { sb.append("skip  ").append(f.getName()).append(" (name is not a partition)\n"); continue; }
            if (f.length() == 0) { sb.append("skip  ").append(f.getName()).append(" (file is empty)\n"); continue; }
            sb.append(f.getName()).append("  ->  ").append(part).append("  (")
                    .append(sizeText(f.length())).append(")\n");
            actions.add("w"); actions.add(part); actions.add(f.getAbsolutePath());
            targets.add(part);
            if (RISKY.contains(part.toLowerCase(Locale.US))) risky = true;
            if (isNvPartition(part)) touchesNv = true;
        }
        if (actions.isEmpty()) { toast("No usable images: names must match partitions (boot.img -> boot) and files must not be empty"); return; }
        String msg = sb + "\nThe old contents of these partitions are overwritten." + backupWarning(targets, touchesNv);
        final int exit = rebootMode;
        if (risky) {
            confirmTyped("Flash critical partition", msg + "\nAt least one target is critical or holds unique device data. A bad write can brick the phone.",
                    "FLASH", () -> startSession(actions, exit));
        } else {
            confirm("Flash partitions?", msg, "Flash", () -> startSession(actions, exit));
        }
    }

    /** True for partitions that store the IMEI or other modem calibration/NV data. */
    private static boolean isNvPartition(String part) {
        String p = part.toLowerCase(Locale.US);
        return p.equals("miscdata") || p.contains("nv");
    }

    /** The names in {@code parts} that have no &lt;name&gt;.bin (or other extension) in Backup Files yet. */
    private List<String> missingBackups(List<String> parts) {
        Set<String> have = new HashSet<>();
        for (File f : listFiles(backupDir)) {
            String n = f.getName().toLowerCase(Locale.US);
            int dot = n.lastIndexOf('.');
            have.add(dot > 0 ? n.substring(0, dot) : n);
        }
        List<String> missing = new ArrayList<>();
        for (String p : parts) if (!have.contains(p.toLowerCase(Locale.US))) missing.add(p);
        return missing;
    }

    /** Text added to a write confirmation: which targets have no backup yet, and whether IMEI/NV is backed up. Empty when all is saved. */
    private String backupWarning(List<String> targets, boolean touchesNv) {
        StringBuilder sb = new StringBuilder();
        List<String> miss = missingBackups(targets);
        if (!miss.isEmpty()) sb.append("\n\nNo backup in Backup Files yet for: ").append(join(miss)).append('.');
        if (touchesNv && !missingBackups(Arrays.asList(NV_PARTS)).isEmpty())
            sb.append("\n\nIMEI/NV is not backed up yet. Those partitions hold the phone's IMEI - run Operations > Backup IMEI & NV first.");
        return sb.toString();
    }

    private void opBackup() {
        final EditText names = dialogField("boot vbmeta vendor_boot", "boot");
        final CheckBox all = Ui.checkBox(this, "Everything except userdata/cache (all_lite, large)", false);
        LinearLayout box = dialogBox(names, all);
        Ui.dialog(this).setTitle("Backup partitions")
                .setMessage("Partition names, separated by spaces. Files are saved as <name>.bin in Backup Files.")
                .setView(box).setNegativeButton("Cancel", null)
                .setPositiveButton("Back up", (d, w) -> {
                    List<String> a = new ArrayList<>();
                    a.add("path"); a.add(backupDir.getAbsolutePath());
                    if (all.isChecked()) { a.add("r"); a.add("all_lite"); }
                    else {
                        List<String> toks = tokenize(names.getText().toString());
                        if (toks.isEmpty()) { toast("Enter at least one partition"); return; }
                        for (String t : toks) {
                            if (!PART.matcher(t).matches()) { toast("Bad partition name: " + t); return; }
                            a.add("r"); a.add(t);
                        }
                    }
                    a.add("path"); a.add(workDir.getAbsolutePath());
                    startSession(a, rebootMode);
                }).show();
    }

    private void opBackupNv() {
        confirm("Backup IMEI & NV?", "Dumps " + join(Arrays.asList(NV_PARTS)) + " to Backup Files. Do this before any flashing or erasing.",
                "Back up", () -> {
                    List<String> a = new ArrayList<>();
                    a.add("path"); a.add(backupDir.getAbsolutePath());
                    for (String p : NV_PARTS) { a.add("r"); a.add(p); }
                    a.add("path"); a.add(workDir.getAbsolutePath());
                    startSession(a, rebootMode);
                });
    }

    private void opRestore() {
        final File[] files = listFiles(backupDir);
        if (files.length == 0) { toast("No backups yet - run a backup first"); return; }
        final String[] names = new String[files.length];
        final boolean[] on = new boolean[files.length];
        for (int i = 0; i < files.length; i++) names[i] = files[i].getName();
        Ui.dialog(this).setTitle("Restore which backups?")
                .setMultiChoiceItems(names, on, (d, which, checked) -> on[which] = checked)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Next", (d, w) -> {
                    final List<String> a = new ArrayList<>();
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < files.length; i++) {
                        if (!on[i]) continue;
                        String part = partFromName(files[i].getName());
                        if (part == null) continue;
                        a.add("w"); a.add(part); a.add(files[i].getAbsolutePath());
                        sb.append(files[i].getName()).append("  ->  ").append(part).append('\n');
                    }
                    if (a.isEmpty()) { toast("Nothing selected"); return; }
                    final int exit = rebootMode;
                    confirmTyped("Restore backups", sb + "\nThese partitions are overwritten with the backup contents.",
                            "RESTORE", () -> startSession(a, exit));
                }).show();
    }

    private void opWipe() {
        confirmTyped("Wipe userdata",
                "Writes a recovery command that erases ALL user data (apps, photos, accounts) on the next boot. "
                        + "The phone reboots to system so recovery can run it; the reboot mode setting is ignored for this action.",
                "WIPE", () -> {
                    File bcb = prepareWipeBcb();
                    if (bcb == null) return;
                    startSession(list("wof", "misc", "0", bcb.getAbsolutePath()), 0);
                });
    }

    /** Copies the bundled 2048-byte BCB to storage after checking it is the exact file from the source repo. */
    private File prepareWipeBcb() {
        File out = new File(workDir, "misc-wipe.bin");
        try {
            assetCopy("misc-wipe.bin", out);
            if (!MISC_WIPE_SHA256.equals(fileSha256(out)) || out.length() != 2048) {
                toast("Wipe image failed its integrity check - not running");
                return null;
            }
            return out;
        } catch (Exception e) {
            toast("Could not prepare the wipe image: " + e.getMessage());
            return null;
        }
    }

    private String fileSha256(File f) throws Exception {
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

    private void opSlot(final String slot) {
        confirm("Switch to slot " + slot.toUpperCase(Locale.US) + "?", "Runs: set_active " + slot
                + "\nOnly valid on A/B (VAB) devices.", "Switch", () -> startSession(list("set_active", slot), rebootMode));
    }

    private void opVerity() {
        confirm("Disable verity?", "Runs: verity 0\nPatches the vbmeta flags so dm-verity is off. Needs an FDL2 that allows writing.",
                "Disable", () -> startSession(list("verity", "0"), rebootMode));
    }

    private void opVerityAll() {
        confirm("Disable verity + verification?", "Runs: wov vbmeta 0x78 0x03000000\nSets the vbmeta flags to 3 (hashtree and verification disabled).",
                "Disable", () -> startSession(list("wov", "vbmeta", "0x78", "0x03000000"), rebootMode));
    }

    private void opVerityOn() {
        confirm("Enable verity?", "Runs: verity 1", "Enable", () -> startSession(list("verity", "1"), rebootMode));
    }

    private void opErasePersist() {
        final CheckBox bk = Ui.checkBox(this, "Back up persist first (recommended)", true);
        final EditText typed = dialogField("Type ERASE to confirm", "");
        typed.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout box = dialogBox(bk, typed);
        final AlertDialog dlg = Ui.dialog(this).setTitle("Erase persist partition")
                .setMessage("persist usually holds sensor, camera, fingerprint and Wi-Fi/Bluetooth calibration and MAC data that cannot be "
                        + "regenerated. Features can stop working afterwards.")
                .setView(box).setNegativeButton("Cancel", null)
                .setPositiveButton("Erase", (d, w) -> {
                    List<String> a = new ArrayList<>();
                    if (bk.isChecked()) {
                        a.add("path"); a.add(backupDir.getAbsolutePath());
                        a.add("r"); a.add("persist");
                        a.add("path"); a.add(workDir.getAbsolutePath());
                    }
                    a.add("e"); a.add("persist");
                    startSession(a, rebootMode);
                }).create();
        dlg.show();
        Ui.styleDialog(dlg);
        gateOnWord(dlg, typed, "ERASE");
    }

    private void opEraseFrp() {
        final EditText typed = dialogField("Type FRP to confirm", "");
        typed.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        final CheckBox persist = Ui.checkBox(this, "Also erase persist (some devices store the FRP block there - destructive, see below)", false);
        LinearLayout box = dialogBox(typed, persist);
        final AlertDialog dlg = Ui.dialog(this).setTitle("Remove FRP lock")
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
                        a.add("path"); a.add(backupDir.getAbsolutePath());
                        a.add("r"); a.add("persist");
                        a.add("path"); a.add(workDir.getAbsolutePath());
                    }
                    a.add("e"); a.add("frp");
                    if (withPersist) { a.add("e"); a.add("persist"); }
                    startSession(a, rebootMode);
                }).create();
        dlg.show();
        Ui.styleDialog(dlg);
        gateOnWord(dlg, typed, "FRP");
    }

    private void opReboot(final int mode) {
        confirm("Reboot: " + REBOOT_LABELS[mode == 3 ? 3 : mode] + "?", "Runs: " + REBOOT_CMDS[mode], "Run",
                () -> startSession(new ArrayList<String>(), mode));
    }

    // ------------------------------------------------------------------ repartition (XML)

    private static final Pattern XML_PART = Pattern.compile(
            "^<Partition id=\"([^\"]{1,35})\" size=\"(0[xX][0-9a-fA-F]+|[0-9]+)\"/>$");

    private void opRepartition() {
        confirm("Repartition", "Pick the partition-list XML to apply (the same format spd_dump writes to partition.xml: "
                        + "<Partitions> with <Partition id=\"name\" size=\"MB\"/> lines).\n\n"
                        + "Repartitioning rewrites the table and ERASES the data on the phone. Back up IMEI & NV and persist first.",
                "Choose XML", () -> {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    startActivityForResult(i, REQ_XML);
                });
    }

    /**
     * Mirrors the strict parser in spd_dump so a bad file is rejected here instead of aborting mid-session.
     * @return a human-readable partition summary, or null with a toast shown
     */
    private String checkPartitionXml(File f) {
        String text;
        try {
            byte[] data = new byte[(int) f.length()];
            try (InputStream in = new FileInputStream(f)) {
                int off = 0, n;
                while (off < data.length && (n = in.read(data, off, data.length - off)) > 0) off += n;
            }
            text = new String(data, java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException e) {
            toast("Could not read the XML: " + e.getMessage());
            return null;
        }
        if (text.indexOf('\0') >= 0) { toast("XML contains a zero byte"); return null; }
        text = text.replaceAll("(?s)<!--.*?-->", "");
        int a = text.indexOf("<Partitions>"), b = text.indexOf("</Partitions>");
        if (a < 0 || b < a || text.indexOf("<Partitions>", a + 1) >= 0) {
            toast("XML needs exactly one <Partitions> ... </Partitions> block");
            return null;
        }
        String body = text.substring(a + 12, b);
        java.util.regex.Matcher tags = Pattern.compile("<[^>]*>").matcher(body);
        StringBuilder sb = new StringBuilder();
        int count = 0, last = 0;
        long totalMb = 0;
        boolean unlimited = false;
        while (tags.find()) {
            if (!body.substring(last, tags.start()).trim().isEmpty()) { toast("XML has stray text between partitions"); return null; }
            last = tags.end();
            java.util.regex.Matcher m = XML_PART.matcher(tags.group());
            if (!m.matches()) {
                toast("Line not accepted by spd_dump (use exactly <Partition id=\"x\" size=\"N\"/>): " + tags.group());
                return null;
            }
            long size;
            try {
                String sz = m.group(2);
                size = sz.toLowerCase(Locale.US).startsWith("0x") ? Long.parseLong(sz.substring(2), 16) : Long.parseLong(sz);
            } catch (NumberFormatException e) { toast("Bad size in " + tags.group()); return null; }
            count++;
            if (count > 128) { toast("More than 128 partitions"); return null; }
            if (size == 0xffffffffL) { unlimited = true; sb.append(m.group(1)).append("  (rest of storage)\n"); }
            else { totalMb += size; sb.append(m.group(1)).append("  ").append(size).append(" MB\n"); }
        }
        if (!body.substring(last).trim().isEmpty()) { toast("XML has stray text after the last partition"); return null; }
        if (count == 0) { toast("No <Partition> entries found"); return null; }
        return count + " partitions, " + totalMb + " MB" + (unlimited ? " + remainder" : "") + "\n\n" + sb;
    }

    private void importPartitionXml(final Uri uri) {
        new Thread(() -> {
            final File dest = new File(workDir, "repartition.xml");
            try {
                long size = querySize(uri);
                if (size > 1 << 20) { main.post(() -> toast("That file is too big to be a partition list")); return; }
                copy(uri, dest, size);
            } catch (IOException e) {
                final String m = "Import failed: " + e.getMessage();
                main.post(() -> toast(m));
                return;
            }
            main.post(() -> {
                String summary = checkPartitionXml(dest);
                if (summary == null) return;
                final String shown = summary.length() > 1800 ? summary.substring(0, 1800) + "..." : summary;
                confirmTyped("Repartition the phone", shown
                                + "\nThis rewrites the partition table and ERASES the data on the phone. A table that does not fit "
                                + "this phone's storage, or an interrupted run, can brick it."
                                + backupWarning(Arrays.asList("persist"), true),
                        "REPARTITION", () -> startSession(list("repartition", dest.getAbsolutePath()), rebootMode));
            });
        }, "import-xml").start();
    }

    // ------------------------------------------------------------------ .pac firmware flashing

    private void opPac() {
        confirm("Flash a .pac firmware?",
                "Pick a ResearchDownload-style .pac package. The app splits it, uses every image and erase operation the "
                        + "package's XML scheme names, and flashes them in scheme order - like the stock upgrade tool.\n"
                        + "Loaders (FDL1/FDL2) come from your configured Device profile.\n\n"
                        + "The phone is completely overwritten: boot, system, modem, NV partitions (IMEI storage), even splloader. "
                        + "Back up IMEI & NV and persist first, and keep the cable connected the whole time.",
                "Choose .pac", () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_PAC));
    }

    private void importPac(final Uri uri) {
        status("Copying the package...");
        final File dest = new File(workDir, "pac-flash.pac");
        dest.delete();
        new Thread(() -> {
            try {
                long size = querySize(uri);
                if (size <= ENTRY_MIN || size > PAC_MAX) {
                    main.post(() -> { status(""); toast("That is not a plausible firmware package"); });
                    return;
                }
                copy(uri, dest, size);
            } catch (IOException e) {
                final String m = "Copy failed: " + e.getMessage();
                main.post(() -> { status(""); toast(m); });
                return;
            }
            final Pac.Plan plan;
            try {
                plan = Pac.parse(dest);
            } catch (Exception e) {
                dest.delete();
                final String m = "Could not read the .pac: " + e.getMessage();
                main.post(() -> { status(""); toast(m); });
                return;
            }
            main.post(() -> { status(""); confirmPac(dest, plan); });
        }, "import-pac").start();
    }

    private static final long ENTRY_MIN = 300 * 1024, PAC_MAX = 16L << 30;

    private void confirmPac(final File pac, final Pac.Plan plan) {
        StringBuilder sb = new StringBuilder();
        sb.append("Product: ").append(plan.product);
        sb.append("\nScheme: ").append(plan.xmlName);
        sb.append("\nPackage: ").append(sizeText(pac.length()));
        sb.append("\n\n");
        int shown = 0;
        for (Pac.Op o : plan.ops) {
            if (shown++ < 60) {
                sb.append(o.erase ? "ERASE  " : "WRITE  ").append(o.part);
                if (!o.erase) sb.append("  <-  ").append(o.fileName).append("  (").append(o.sizeText()).append(')');
                sb.append('\n');
            }
            if (o.erase || RISKY.contains(o.part.toLowerCase(Locale.US)))
                sb.append("       ^ critical partition\n");
        }
        if (shown > 60) sb.append("... + ").append(shown - 60).append(" more entries\n");
        for (String n : plan.notes) sb.append("NOTE   ").append(n).append('\n');
        sb.append("\nWrites: ").append(plan.writes()).append("   Erases: ").append(plan.erases());
        sb.append("\nLoaders: your configured pair (").append(chipLabel()).append(" / ").append(brandLabel()).append(')');
        sb.append("\n\nThis flashes a FULL firmware - the phone is wiped and repartitioned data cannot be undone. "
                + "Never unplug the cable while it runs.");
        sb.append(backupWarning(Arrays.asList("persist"), true));
        final int exit = rebootMode;
        confirmTyped("Flash firmware from .pac", sb.toString(), "continue", () -> runPacFlash(pac, plan, exit));
    }

    private void runPacFlash(final File pac, final Pac.Plan plan, final int exit) {
        final File outDir = new File(workDir, "pac");
        deleteRecursive(outDir);
        outDir.mkdirs();
        status("Extracting package images...");
        new Thread(() -> {
            List<String> actions = new ArrayList<>();
            try {
                int wIdx = 0, idx = 0;
                for (Pac.Op o : plan.ops) {
                    final int i = ++idx;
                    if (o.erase) {
                        log("Erase marked in scheme: " + o.part + "\n");
                        actions.add("e");
                        actions.add(o.part);
                    } else {
                        main.post(() -> status("Extracting " + o.fileName + " (" + i + "/" + plan.ops.size() + ")"));
                        File img = new File(outDir, String.format(Locale.US, "%02d_%s.img", wIdx++, o.part));
                        Pac.extract(pac, o, img);
                        log("Extracted " + o.fileName + " -> " + img.getName() + " (" + sizeText(img.length()) + ")\n");
                        actions.add("w");
                        actions.add(o.part);
                        actions.add(img.getAbsolutePath());
                    }
                }
            } catch (IOException | RuntimeException e) {
                // RuntimeException covers malformed package headers; without this the status line stays stuck.
                deleteRecursive(outDir);
                final String m = "Extraction failed: " + e;
                main.post(() -> { status(""); toast(m); });
                return;
            }
            pac.delete();
            main.post(() -> {
                status("");
                startSession(actions, exit);
            });
        }, "pac-extract").start();
    }

    private void opCustom() {
        final EditText args = dialogField("e.g. r boot", "");
        final CheckBox ex = Ui.checkBox(this, "Add the reboot command when finished", true);
        Ui.dialog(this).setTitle("Custom spd_dump commands")
                .setMessage("Runs after the loaders are sent. Quote arguments that contain spaces.")
                .setView(dialogBox(args, ex)).setNegativeButton("Cancel", null)
                .setPositiveButton("Run", (d, w) -> {
                    List<String> toks = tokenize(args.getText().toString());
                    if (toks.isEmpty()) { toast("Nothing to run"); return; }
                    startSession(toks, ex.isChecked() ? rebootMode : -1);
                }).show();
    }

    // ------------------------------------------------------------------ running a session

    /** @param exitMode 0..3 index into REBOOT_CMDS, or -1 to leave the session open for typed commands */
    private void startSession(List<String> actions, int exitMode) {
        List<String> args = buildSessionArgs(actions, exitMode, true);
        if (args != null) startSessionFull(args);
    }

    /**
     * Standard download-mode argument list: loaders, then the FDL2 stage verbs.
     * @param execFdl2 false for a stub-only session (bare FDL1), used by the unlock flow
     */
    private List<String> buildSessionArgs(List<String> actions, int exitMode, boolean execFdl2) {
        List<String> args = new ArrayList<>();
        args.add("--verbose"); args.add("1");
        String exec = hexMode == 0 ? addr("exec") : hexMode == 1 ? addr("alt") : "";
        if (!exec.isEmpty()) {
            if (!ADDR.matcher(exec).matches()) { toast("Invalid exec_addr in the Device tab"); return null; }
            args.add("exec_addr"); args.add(exec);
        }
        args.add("fdl"); args.add(fdlFile(1).getAbsolutePath()); args.add(addr("fdl1"));
        if (execFdl2) {
            args.add("fdl"); args.add(fdlFile(2).getAbsolutePath()); args.add(addr("fdl2"));
            args.add("exec");
        }
        args.add("path"); args.add(workDir.getAbsolutePath());
        args.addAll(actions);
        if (exitMode >= 0) args.add(REBOOT_CMDS[exitMode]);
        return args;
    }

    /** Runs one spd_dump process; hands the result to {@link #sessionDone} on the main thread afterwards. */
    private void startSessionFull(final List<String> args) {
        if (busy) { toast("A session is already running"); return; }
        String problem = profileProblem();
        if (problem != null) { toast(problem); return; }

        int wait = Math.max(5, Math.min(600, prefs.getInt("wait", 60)));
        runner.setRoot(rootMode);
        runner.setSharedDir(backupDir);
        final StepDone done = sessionDone;
        sessionDone = null;
        setBusy(true);
        selectTab(TAB_CONSOLE);
        final int logMark = logBuf.length();   // this session's output starts here (saved to a file when it ends)
        new Thread(() -> {
            int rc = -1;
            try {
                rc = runner.run(workDir, args, wait);
            } catch (Throwable t) {
                // Any unexpected failure must still release the busy state, or the app stays locked.
                logCrash("spd-session", t);
                log("Session error: " + t + "\n");
            } finally {
                final int result = rc;
                main.post(() -> {
                    setBusy(false);
                    saveLog(logBuf.substring(Math.min(logMark, logBuf.length())));
                    renderFiles();
                    if (done != null) done.go(result == 0);
                });
            }
        }, "spd-session").start();
    }

    private interface StepDone { void go(boolean ok); }

    private StepDone sessionDone;

    private void setBusy(boolean b) {
        busy = b;
        if (progress != null) progress.setVisibility(b ? View.VISIBLE : View.GONE);
        if (b && prefs.getBoolean("keepOn", true)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!b && statusText.startsWith("Waiting")) status("");
        updateStatusLine();
    }

    // ------------------------------------------------------------------ bootloader unlock (CVE-2022-38694)

    /** The unlock U-Boot (fdl2-cboot), TomKing's UMS9230 universal EMMC build, release 1.72. */
    private static final String FDL2_CBOOT_SHA256 =
            "7e047dc508911f02d6d9f56f0fb3cec1d4067be55e9ffb3bb65e372b9d3ebdf6";

    /** The bundled Infinix UMS9230 download loader (fdl2-dl). */
    private static final String FDL2_DL_SHA256 =
            "dd51088b4a43a3d18b52ebf9cbf215eec8a133892f18e38d2e83bc9ed253e819";

    /**
     * Auto-detect exec_addr from the selected FDL2: the known universal UMS9230 loaders
     * carry well-documented entry addresses, so matching fingerprint fills the fields.
     * Saves per chip so a user-typed value always wins again after another edit.
     */
    private void autoDetectExec() {
        if (chipId == null) return;
        File f2 = fdlFile(2);
        if (!f2.isFile() || f2.length() == 0) return;
        try {
            String sha = fileSha256(f2);
            if (!FDL2_DL_SHA256.equals(sha) && !FDL2_CBOOT_SHA256.equals(sha)) return;
            String exec = "0x65015f08", alt = "0x65015f48";
            if (exec.equals(addr("exec")) && alt.equals(addr("alt"))) return;
            prefs.edit().putString(chipId + ".exec", exec).putString(chipId + ".alt", alt).apply();
            log("Auto-detected exec_addr " + exec + " (alt " + alt + ") from FDL2\n");
        } catch (Exception ignored) { }
    }

    private File unlockWork(String n) { return new File(workDir, n); }

    private File unlockDump(String n) { return new File(backupDir, n); }

    private void opUnlock() {
        if (busy) { toast("A session is running"); return; }
        String problem = profileProblem();
        if (problem != null) { toast(problem); return; }
        if (!"ums9230".equals(chipId)) {
            toast("Bootloader unlock needs a UMS9230 (T606/T616) profile - the bundled unlock loader is a UMS9230 build.");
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
        confirmTyped("Unlock bootloader (UMS9230)", msg, "UNLOCK", this::unlockLoaders);
    }

    private void unlockFail(String step, final Runnable retry) {
        Ui.dialog(this).setTitle("Unlock step failed")
                .setMessage("The '" + step + "' step failed - details are in the Console.\n\n"
                        + "The phone may be download-mode-only right now: it does not boot normally until the restore step runs. "
                        + "You can retry this step, or stop here and re-run 'Bootloader unlock' later (any earlier dumps get overwritten).")
                .setNegativeButton("Stop the unlock", null)
                .setPositiveButton("Retry", (d, w) -> retry.run()).show();
    }

    // ------------------------------------------------------------------ unlock loaders (custom files)

    private TextView unlockSplLabel, unlockUbLabel;
    private View unlockSplClear, unlockUbClear;

    private File customSplFile() { return new File(workDir, "unlock-spl-custom.bin"); }

    private File customUbFile() { return new File(workDir, "unlock-uboot-custom.bin"); }

    private String loaderState(boolean spl) {
        File f = spl ? customSplFile() : customUbFile();
        return f.isFile() ? f.getName() + "  ·  " + sizeText(f.length()) + "  (your file)"
                : "Automatic";
    }

    /** Lets the user bring their own splloader / unlock U-Boot, so the flow does not depend on the device dump or the bundled universal cboot. */
    private void unlockLoaders() {
        LinearLayout box = dialogBox(loaderRow("SPL loader", true), loaderRow("U-Boot for the unlock step", false));
        box.addView(Ui.text(this, "SPL loader: what gets patched and booted. Import a DHTB splloader (e.g. dumped from another phone or "
                + "updated firmware) - if it ships already patched, it is used as-is.\n"
                + "U-Boot: replaces the bundled UMS9230 universal EMMC cboot in the flash step - useful for UFS storage or matching firmware.\n"
                + "Leave both automatic to use the phone dump + bundled cboot.",
                13, Ui.MUTED, false), Ui.fullLp(this, 4, 0));
        AlertDialog dlg = Ui.dialog(this).setTitle("Unlock loaders")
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

    private LinearLayout loaderRow(String title, final boolean spl) {
        LinearLayout row = Ui.hbox(this);
        LinearLayout mid = Ui.vbox(this);
        mid.addView(Ui.text(this, title, 14, Ui.TEXT, true));
        TextView state = Ui.ellipsized(Ui.text(this, loaderState(spl), 12, Ui.ACCENT, false), 2);
        if (spl) unlockSplLabel = state; else unlockUbLabel = state;
        mid.addView(state);
        row.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView imp = Ui.outlineButton(this, "Import", v -> {
            haptic(v);
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*"), spl ? REQ_UNLOCK_SPL : REQ_UNLOCK_UBOOT);
        });
        row.addView(imp, Ui.wrapLp(this, 0, 0, 6, 0));
        File f = spl ? customSplFile() : customUbFile();
        View clr = Ui.iconButton(this, Icons.CLOSE, Ui.MUTED, v -> { f.delete(); refreshUnlockRows(); });
        clr.setVisibility(f.isFile() ? View.VISIBLE : View.GONE);
        if (spl) unlockSplClear = clr; else unlockUbClear = clr;
        row.addView(clr);
        return row;
    }

    private void refreshUnlockRows() {
        if (unlockSplLabel != null) unlockSplLabel.setText(loaderState(true));
        if (unlockUbLabel != null) unlockUbLabel.setText(loaderState(false));
        if (unlockSplClear != null) unlockSplClear.setVisibility(customSplFile().isFile() ? View.VISIBLE : View.GONE);
        if (unlockUbClear != null) unlockUbClear.setVisibility(customUbFile().isFile() ? View.VISIBLE : View.GONE);
    }

    private void importUnlockFile(final Uri uri, final boolean spl) {
        final File dest = spl ? customSplFile() : customUbFile();
        new Thread(() -> {
            try {
                long size = querySize(uri);
                if (size <= 0 || size > 16 << 20) { main.post(() -> toast("That file does not look like a loader")); return; }
                copy(uri, dest, size);
                if (spl && !isDhtb(dest)) {
                    main.post(() -> { dest.delete(); refreshUnlockRows(); toast("SPL loader must be sprd trusted firmware (DHTB header)"); });
                    return;
                }
            } catch (IOException e) {
                main.post(() -> toast("Import failed: " + e.getMessage()));
                return;
            }
            main.post(() -> {
                log("Imported " + (spl ? "custom SPL loader" : "custom unlock U-Boot") + ": " + dest.getName() + "\n");
                refreshUnlockRows();
            });
        }, "import-unlock").start();
    }

    private static boolean isDhtb(File f) {
        try (InputStream in = new FileInputStream(f)) {
            return in.read() == 'D' && in.read() == 'H' && in.read() == 'T' && in.read() == 'B';
        } catch (IOException e) {
            return false;
        }
    }

    private void unlockStageBackup() {
        for (String n : new String[]{"spl-unlock.bin", "u-boot-spl-16k-sign.bin", "uboot_bak.bin",
                "fdl2-cboot.bin", "miscdata-unlock-stamp.bin", "misc-wipe.bin"})
            unlockWork(n).delete();
        List<String> a = list("path", backupDir.getAbsolutePath(),
                "r", "splloader",
                "r", "uboot",
                "path", workDir.getAbsolutePath(),
                "e", "splloader",
                "e", "splloader_bak");
        sessionDone = ok -> { if (ok) unlockPatch(); else unlockFail("backup+erase SPL", this::unlockStageBackup); };
        startSessionFull(buildSessionArgs(a, 0, true));
    }

    private void unlockPatch() {
        final File splDump = unlockDump("splloader.bin"), ubootDump = unlockDump("uboot.bin");
        final File customSpl = customSplFile();
        final boolean useCustomSpl = customSpl.isFile();
        final File splSrc = useCustomSpl ? customSpl : splDump;
        final File splUnlock = unlockWork("spl-unlock.bin"), splSign = unlockWork("u-boot-spl-16k-sign.bin");
        final File ubootBak = unlockWork("uboot_bak.bin");
        status("Patching loaders...");
        append("Patching the loaders offline...\n" + (useCustomSpl ? "SPL source: custom file " + customSpl.getName() + "\n"
                : "SPL source: splloader dump from the phone\n"));
        new Thread(() -> {
            final Unlocker.SplResult r;
            final String ubNote;
            try {
                byte[] spl = readAll(splSrc);
                Unlocker.SplResult res = Unlocker.genSplUnlock(spl);
                if (res.patches == 0 && !res.alreadySized) res = Unlocker.genSplUnlockLegacy(spl);
                r = res;
                byte[] ub = Unlocker.chsize(readAll(ubootDump));
                writeAll(ubootBak, ub);
                ubNote = String.format(Locale.US, "%d bytes", ub.length);
                writeAll(splUnlock, r.data);
                writeAll(splSign, r.data);
            } catch (Exception e) {
                main.post(() -> unlockFail("patch (" + e.getMessage() + ")", this::unlockStageBackup));
                return;
            }
            main.post(() -> {
                final int sites = r.patches;
                append("splloader: patched to " + r.data.length + " bytes, " + sites + " signature site(s) NOP-ed"
                        + (r.alreadySized ? " (image already real-sized - " + (useCustomSpl ? "imported file" : "dumped SPL")
                        + " looks odd)" : "") + "\n"
                        + "uboot: trimmed to " + ubNote + " total for the restore copy\n");
                if (r.alreadySized || sites == 0) {
                    if (useCustomSpl) {
                        append("Custom splloader has no patch sites - using it as-is, assuming it already ships patched.\n");
                    } else {
                        unlockFail("patch (no signature-check site found - wrong device firmware?)", this::unlockStageBackup);
                        return;
                    }
                }
                unlockStageErase();
            });
        }, "unlock-patch").start();
    }

    private void unlockStageErase() {
        Ui.dialog(this).setTitle("Step 2/5 - confirm loaders erased")
                .setMessage("Loaders patched.\n\nUnplug the phone, put it back into download mode (key combo while plugging the cable) and keep it connected.\n\n"
                        + "This session erases splloader and splloader_bak once more, then reboots the phone into download mode again.")
                .setNegativeButton("Stop the unlock", null)
                .setPositiveButton("Continue", (d, w) -> {
                    sessionDone = ok -> { if (ok) unlockStageCboot(); else unlockFail("erase SPL", this::unlockStageErase); };
                    startSessionFull(buildSessionArgs(list("e", "splloader", "e", "splloader_bak"), 0, true));
                }).show();
    }

    private void unlockStageCboot() {
        final File customUb = customUbFile();
        final File cboot;
        if (customUb.isFile()) {
            cboot = customUb;
            append("Custom unlock U-Boot: " + customUb.getName() + " (" + sizeText(customUb.length()) + ") - bundled cboot skipped\n");
        } else {
            cboot = unlockWork("fdl2-cboot.bin");
            if (!prepareCboot(cboot)) return;
        }
        Ui.dialog(this).setTitle("Step 3/5 - flash modified U-Boot")
                .setMessage(customUb.isFile()
                        ? "Writes YOUR U-Boot (" + customUb.getName() + ", " + sizeText(customUb.length())
                        + ") into the uboot partition, then reboots.\n\n"
                        + "This file is used exactly as provided - check it is an UMS9230 build for your storage type (EMMC/UFS) "
                        + "and that 'size_part uboot' fits it.\n\nUnplug the phone and enter download mode again before continuing."
                        : "Writes the UMS9230 unlock U-Boot (fdl2-cboot, universal EMMC build) into the uboot partition, then reboots.\n\n"
                        + "If your storage is UFS (not EMMC) this build may not fit - check 'size_part uboot' against "
                        + sizeText(cboot.length()) + " or stop.\n\nUnplug the phone and enter download mode again before continuing.")
                .setNegativeButton("Stop the unlock", null)
                .setPositiveButton("Continue", (d, w) -> {
                    sessionDone = ok -> { if (ok) unlockStageUnlock(1); else unlockFail("flash cboot", this::unlockStageCboot); };
                    startSessionFull(buildSessionArgs(list("w", "uboot", cboot.getAbsolutePath()), 0, true));
                }).show();
    }

    private boolean prepareCboot(File out) {
        try {
            assetCopy("fdl/ums9230/fdl2-cboot.bin", out);
        } catch (IOException e) {
            toast("Could not unpack the unlock loader: " + e.getMessage());
            return false;
        }
        try {
            if (!FDL2_CBOOT_SHA256.equals(fileSha256(out))) {
                out.delete();
                toast("fdl2-cboot failed its integrity check - not running");
                return false;
            }
        } catch (Exception e) {
            toast("Could not validate fdl2-cboot: " + e.getMessage());
            return false;
        }
        return true;
    }

    private void unlockStageUnlock(final int attempt) {
        final File splUnlock = unlockWork("spl-unlock.bin");
        if (!splUnlock.isFile()) { unlockFail("unlock boot (patched SPL missing)", this::unlockStageBackup); return; }
        final String a1 = addr("fdl1");
        if (!ADDR.matcher(a1).matches()) { toast("Invalid FDL1 address in the Device tab"); return; }
        Ui.dialog(this).setTitle("Step 4/5 - run the unlock" + (attempt > 1 ? " (try " + attempt + ")" : ""))
                .setMessage("Unplug the phone and enter download mode again.\n\n"
                        + "The app sends the PATCHED SPL to RAM and then just waits. Watch the console: as soon as the download finishes, UNPLUG the USB cable.\n"
                        + "The patched SPL then boots the modified U-Boot from the uboot partition, which writes the unlock state. The session ends "
                        + "when the cable is pulled ('device removed, exiting').\n\nThis may need to run twice - you get another try next.")
                .setNegativeButton("Stop the unlock", null)
                .setPositiveButton("Send patched SPL", (d, w) -> {
                    List<String> args = new ArrayList<>();
                    args.add("--verbose"); args.add("1");
                    String exec = hexMode == 0 ? addr("exec") : hexMode == 1 ? addr("alt") : "";
                    if (!exec.isEmpty()) {
                        if (!ADDR.matcher(exec).matches()) { toast("Invalid exec_addr in the Device tab"); return; }
                        args.add("exec_addr"); args.add(exec);
                    }
                    args.add("fdl"); args.add(splUnlock.getAbsolutePath()); args.add(a1);
                    sessionDone = ok -> {
                        if (ok) {
                            Ui.dialog(this).setTitle("Unlock boot ran")
                                    .setMessage("The session ended (cable pulled). The modified U-Boot should have written the unlock state.\n\n"
                                            + "Run it once more (\"may need twice\"), or check whether the phone is unlocked now (step 5).")
                                    .setNegativeButton("Run again", (d2, w2) -> unlockStageUnlock(attempt + 1))
                                    .setPositiveButton("Check state", (d2, w2) -> unlockStageCheck()).show();
                        } else {
                            unlockFail("unlock boot", () -> unlockStageUnlock(attempt));
                        }
                    };
                    startSessionFull(args);
                }).show();
    }

    private void unlockStageCheck() {
        Ui.dialog(this).setTitle("Step 5/5 - check unlock state")
                .setMessage("Unplug the phone and enter download mode again.\n\n"
                        + "The app reads the unlock-state stamp (miscdata, offset 8192, 64 bytes). All zeros = still locked; otherwise the phone reports unlocked.")
                .setNegativeButton("Stop the unlock", null)
                .setPositiveButton("Continue", (d, w) -> {
                    final File stamp = unlockWork("miscdata-unlock-stamp.bin");
                    stamp.delete();
                    sessionDone = ok -> { if (ok) unlockCheckResult(); else unlockFail("state check", this::unlockStageCheck); };
                    startSessionFull(buildSessionArgs(
                            list("read_part", "miscdata", "8192", "64", stamp.getAbsolutePath()), 0, true));
                }).show();
    }

    private void unlockCheckResult() {
        final File stamp = unlockWork("miscdata-unlock-stamp.bin");
        boolean unlocked;
        String preview;
        try {
            byte[] b = readAll(stamp);
            unlocked = !Unlocker.stampAllZero(b, 64);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(32, b.length); i++) sb.append(String.format(Locale.US, "%02X", 0xFF & b[i]));
            preview = sb.toString();
        } catch (IOException e) {
            toast("Could not read the state dump: " + e.getMessage());
            return;
        }
        if (unlocked) {
            Ui.dialog(this).setTitle("Bootloader state: UNLOCKED")
                    .setMessage("The 64-byte state at miscdata offset 8192 is populated (starts with: "
                            + preview + ").\n\nLast step: restore the loaders and wipe misc so the phone boots normally.")
                    .setNegativeButton("Stop the unlock", null)
                    .setPositiveButton("Continue", (d, w) -> unlockStageRestore()).show();
        } else {
            Ui.dialog(this).setTitle("Bootloader state: still locked")
                    .setMessage("The state stamp is all zeros. Run the unlock boot again (step 4) - the state write may need to run twice.")
                    .setNegativeButton("Stop the unlock", null)
                    .setPositiveButton("Run unlock again", (d, w) -> unlockStageUnlock(1)).show();
        }
    }

    private void unlockStageRestore() {
        final File splSign = unlockWork("u-boot-spl-16k-sign.bin"), ubootBak = unlockWork("uboot_bak.bin");
        final File bcb = prepareWipeBcb();
        if (!splSign.isFile() || !ubootBak.isFile() || bcb == null) {
            toast("Restore files missing - run the unlock flow again");
            return;
        }
        List<String> a = list("path", backupDir.getAbsolutePath(), "r", "boot",
                "path", workDir.getAbsolutePath(),
                "w", "splloader", splSign.getAbsolutePath(),
                "w", "uboot", ubootBak.getAbsolutePath(),
                "w", "misc", bcb.getAbsolutePath());
        confirmTyped("Finish unlock: flash loaders back",
                "Writes the patched SPL to splloader, the stock uboot backup to uboot, and the recovery wipe to misc, then reboots.\n\n"
                        + "The patched SPL keeps the signature bypass, so the phone boots normally with the bootloader reported "
                        + "unlocked. OTA updates and warranty may stop working - keep the backups in Backup Files.",
                "RESTORE", () -> {
                    sessionDone = ok -> {
                        if (ok) unlockFinished();
                        else unlockFail("restore", this::unlockStageRestore);
                    };
                    startSessionFull(buildSessionArgs(a, 0, true));
                });
    }

    private void unlockFinished() {
        append("\nBootloader unlock finished. splloader.bin and uboot.bin stay in Backup Files for a future relock.\n\n");
        Ui.dialog(this).setTitle("Bootloader unlock finished")
                .setMessage("The phone reboots now and should boot normally while reporting an unlocked bootloader.\n\n"
                        + "Keep the backups (splloader.bin and uboot.bin in Backup Files) in case something breaks.\n"
                        + "OTA updates may not install anymore from now on.")
                .setPositiveButton("Close", null).show();
    }

    // ------------------------------------------------------------------ Files tab

    private File[] listFiles(File dir) {
        File[] f = dir.listFiles();
        if (f == null) return new File[0];
        List<File> out = new ArrayList<>();
        for (File x : f) if (x.isFile()) out.add(x);
        File[] arr = out.toArray(new File[0]);
        Arrays.sort(arr, Comparator.comparing(File::getName));
        return arr;
    }

    /**
     * Entry point every caller should use (chip taps, post-session refresh, delete, tab select, ...).
     * Self-protecting so a crash while rendering any Files sub-tab can't take the whole app down,
     * regardless of which code path triggered the render.
     */
    private void renderFiles() {
        safeRender(filesBox, this::renderFilesBody);
    }

    private void renderFilesBody() {
        if (filesBox == null) return;
        filesBox.removeAllViews();
        final File[] in = listFiles(inputDir), bk = listFiles(backupDir);
        final List<String[]> fdls = listProfiles();

        ChipGroup chips = Ui.chipGroup(this);
        chips.addView(Ui.chip(this, "Input Files (" + in.length + ")", Icons.DOWNLOAD, filesSub == SUB_INPUT, v -> { filesSub = SUB_INPUT; renderFiles(); }));
        chips.addView(Ui.chip(this, "Backup Files (" + bk.length + ")", Icons.BOX, filesSub == SUB_BACKUP, v -> { filesSub = SUB_BACKUP; renderFiles(); }));
        chips.addView(Ui.chip(this, "FDLs (" + fdls.size() + ")", Icons.SAVE, filesSub == SUB_FDL, v -> { filesSub = SUB_FDL; renderFiles(); }));
        filesBox.addView(chips, Ui.fullLp(this, 8, 12));

        if (filesSub == SUB_INPUT) {
            filesBox.addView(Ui.banner(this, Icons.INFO, "Input folder: " + inputDir.getAbsolutePath() + "\nAdd .img / .bin files here (or copy them in with a file manager). Each file is flashed to the partition named like the file (boot.img -> boot).",
                    Ui.CARD_DARK, Ui.MUTED), Ui.fullLp(this, 0, 12));
            if (in.length == 0) {
                emptyState(Icons.DOWNLOAD, "No Input Images Found", "Tap the button to add boot.img, vbmeta.img, super.img or similar.");
            } else {
                for (final File f : in) filesBox.addView(fileRow(f, false, null), Ui.fullLp(this, 0, 8));
            }
            filesBox.addView(Ui.primaryButton(this, "+  Choose Image Files", v -> pickImages()), Ui.fullLp(this, 8, 0));
        } else if (filesSub == SUB_BACKUP) {
            filesBox.addView(Ui.banner(this, usingSharedBackup() ? Icons.CHECK : Icons.WARNING, "Backup: partitions and NV dumps are stored in:\n"
                    + backupDir.getAbsolutePath() + (usingSharedBackup() ? ""
                    : "\n\nThis is the app's private folder. Allow 'All files access' to use "
                    + sharedBackupDir().getAbsolutePath() + " instead."),
                    usingSharedBackup() ? Ui.CARD_DARK : Ui.AMBER_BG, usingSharedBackup() ? Ui.MUTED : Ui.AMBER), Ui.fullLp(this, 0, 12));
            if (!usingSharedBackup())
                filesBox.addView(Ui.primaryButton(this, "Allow access to SPD-FLASHER folder", v -> requestStorageAccess()), Ui.fullLp(this, 0, 12));
            if (bk.length == 0) {
                emptyState(Icons.FOLDER, "No Partition Backups Yet", "Run 'Backup Partitions' or 'Backup IMEI & NV' in the Operations tab to create dumps here.");
            } else {
                for (final File f : bk) filesBox.addView(fileRow(f, false, null), Ui.fullLp(this, 0, 8));
                filesBox.addView(Ui.outlineButton(this, "Export backups to a folder", v -> exportBackups()), Ui.fullLp(this, 8, 0));
            }
        } else {
            filesBox.addView(Ui.banner(this, Icons.INFO, "Loaders live in " + fdlRoot.getAbsolutePath() + "/<chipset>/<brand>/ (fdl1.bin + fdl2.bin). Drop files there with any file manager, then tap a folder to make it the active profile.",
                    Ui.CARD_DARK, Ui.MUTED), Ui.fullLp(this, 0, 12));
            LinearLayout btns = Ui.hbox(this);
            TextView b1 = Ui.outlineButton(this, "Import FDL1", v -> pickFdl(REQ_FDL1));
            TextView b2 = Ui.primaryButton(this, "Import FDL2", v -> pickFdl(REQ_FDL2));
            btns.addView(b1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            btns.addView(b2, Ui.lp(this, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 8, 0, 0, 0));
            ((LinearLayout.LayoutParams) b2.getLayoutParams()).weight = 1f;
            filesBox.addView(btns, Ui.fullLp(this, 0, 4));
            filesBox.addView(Ui.text(this, hasProfile() ? "Imports go to: " + chipLabel() + " / " + brandLabel()
                    : "Pick a chipset and brand in the Device tab to enable imports.", 13, Ui.MUTED, false), Ui.fullLp(this, 4, 12));
            if (fdls.isEmpty()) {
                emptyState(Icons.SAVE, "No Loaders Yet", "Select UMS9230 / Infinix for the built-in example, or import your own FDL1 and FDL2 files.");
            }
            for (final String[] p : fdls) {
                try {
                    final File dir = profileDir(p[0], p[1]);
                    String[] names = dir.list();
                    if (names != null) Arrays.sort(names);
                    String sub = names == null ? "" : join(Arrays.asList(names));
                    filesBox.addView(dirRow(p[0] + " / " + p[1], sub, p[0].equals(chipId) && p[1].equals(brandId),
                            () -> selectProfile(p[0], p[1]), () -> confirm("Delete loaders?", "Remove " + p[0] + " / " + p[1] + "?", "Delete", () -> {
                                deleteRecursive(dir);
                                if (p[0].equals(chipId) && p[1].equals(brandId)) { brandId = null; savePrefs(); }
                                renderAll();
                            })), Ui.fullLp(this, 0, 8));
                } catch (Throwable e) {
                    logCrash("main", e);
                    // Skip this one profile row rather than losing the whole FDLs tab over it.
                }
            }
        }
    }

    private void emptyState(int kind, String title, String body) {
        Ui.Card c = Ui.card(this, Ui.CARD_DARK, 28, 24);
        c.body.setGravity(Gravity.CENTER_HORIZONTAL);
        View icon = Ui.iconBox(this, kind, Ui.CARD, Ui.MUTED, 56);
        c.addView(icon);
        TextView t = Ui.text(this, title, 18, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        c.addView(t, Ui.fullLp(this, 14, 0));
        TextView b = Ui.text(this, body, 13, Ui.MUTED, false);
        b.setGravity(Gravity.CENTER);
        b.setLineSpacing(0, 1.2f);
        c.addView(b, Ui.fullLp(this, 8, 0));
        filesBox.addView(c, Ui.fullLp(this, 0, 8));
    }

    private View fileRow(final File f, boolean dir, Runnable tap) {
        Ui.Card row = Ui.card(this, Ui.CARD_DARK, 16, 11);
        LinearLayout line = Ui.hbox(this);
        line.addView(Ui.iconBox(this, Icons.DOC, Ui.ICON_BG, Ui.TEXT, 36), Ui.wrapLp(this, 0, 0, 11, 0));
        LinearLayout mid = Ui.vbox(this);
        mid.addView(Ui.ellipsized(Ui.text(this, f.getName(), 15, Ui.TEXT, true), 1));
        mid.addView(Ui.text(this, new SimpleDateFormat("M/d/yyyy h:mm a", Locale.US).format(new Date(f.lastModified()))
                + "  ·  " + sizeText(f.length()), 12, Ui.MUTED, false));
        line.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // addView(view, null) crashes (ViewGroup.generateLayoutParams(null) -> NPE) - omit the params
        // argument entirely so addView() generates a default LayoutParams instead.
        line.addView(delButton(v -> confirm("Delete file?", f.getName(), "Delete", () -> { f.delete(); renderFiles(); })));
        row.addView(line);
        return row;
    }

    private View delButton(View.OnClickListener l) {
        return Ui.iconButton(this, Icons.TRASH, Ui.RED_TEXT, l);
    }

    private View dirRow(String title, String sub, boolean active, final Runnable tap, final Runnable delete) {
        Ui.Card row = Ui.card(this, Ui.CARD_DARK, 16, 11);
        row.setClickable(true);
        row.setOnClickListener(v -> tap.run());
        if (active) {
            row.setStrokeColor(Ui.ACCENT);
            row.setStrokeWidth(dp(2));
        }
        LinearLayout line = Ui.hbox(this);
        line.addView(Ui.iconBox(this, Icons.FOLDER, Ui.ICON_BG, Ui.TEXT, 36), Ui.wrapLp(this, 0, 0, 11, 0));
        LinearLayout mid = Ui.vbox(this);
        mid.addView(Ui.ellipsized(Ui.text(this, title, 15, Ui.TEXT, true), 1));
        mid.addView(Ui.ellipsized(Ui.text(this, (active ? "Active  ·  " : "") + sub, 12, Ui.MUTED, false), 1));
        line.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(delButton(v -> delete.run()));
        row.addView(line);
        return row;
    }

    private void pickImages() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(i, REQ_IMAGES);
        } catch (ActivityNotFoundException e) {
            toast("No file picker on this ROM - copy the files into the Input folder manually");
        } catch (RuntimeException e) {
            toast("Could not open the file picker: " + e.getMessage());
        }
    }

    private void pickFdl(int req) {
        if (!hasProfile()) { toast("Pick a chipset and brand in the Device tab first"); return; }
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, req);
        } catch (ActivityNotFoundException e) {
            toast("No file picker on this ROM - copy the FDL files into the Loaders folder manually");
        } catch (RuntimeException e) {
            toast("Could not open the file picker: " + e.getMessage());
        }
    }

    private void exportBackups() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_EXPORT);
        } catch (RuntimeException e) {
            toast("Could not open the folder picker: " + e.getMessage());
        }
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
            importImages(uris);
        } else if (data.getData() != null) {
            Uri uri = data.getData();
            if (req == REQ_FDL1) importFdl(uri, 1);
            else if (req == REQ_FDL2) importFdl(uri, 2);
            else if (req == REQ_UNLOCK_SPL) importUnlockFile(uri, true);
            else if (req == REQ_UNLOCK_UBOOT) importUnlockFile(uri, false);
            else if (req == REQ_EXPORT) doExport(uri);
            else if (req == REQ_XML) importPartitionXml(uri);
            else if (req == REQ_PAC) importPac(uri);
        }
    }

    private void importImages(final List<Uri> uris) {
        new Thread(() -> {
            for (Uri u : uris) {
                String name = displayName(u).replaceAll("[^A-Za-z0-9._\\-]", "_");
                long size = querySize(u);
                if (size > 0 && size > inputDir.getUsableSpace()) {
                    final String m = "Not enough free space for " + name;
                    main.post(() -> toast(m));
                    continue;
                }
                try {
                    copy(u, new File(inputDir, name), size);
                    log("Imported " + name + "\n");
                } catch (IOException e) {
                    final String m = "Import failed: " + e.getMessage();
                    main.post(() -> toast(m));
                }
            }
            main.post(this::renderAll);
        }, "import-img").start();
    }

    private void importFdl(final Uri uri, final int n) {
        final File dest = fdlFile(n);
        new Thread(() -> {
            try {
                dest.getParentFile().mkdirs();
                copy(uri, dest, -1);
                if (n == 2) autoDetectExec();
                log("Imported FDL" + n + " for " + chipLabel() + " / " + brandLabel() + "\n");
                main.post(this::renderAll);
            } catch (IOException | RuntimeException e) {
                final String m = "Import failed: " + e.getMessage();
                main.post(() -> toast(m));
            }
        }, "import-fdl").start();
    }

    private void doExport(final Uri tree) {
        new Thread(() -> {
            int n = 0;
            try {
                Uri docUri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
                for (File f : listFiles(backupDir)) {
                    Uri out = DocumentsContract.createDocument(getContentResolver(), docUri, "application/octet-stream", f.getName());
                    if (out == null) continue;
                    try (InputStream in = new FileInputStream(f); OutputStream os = getContentResolver().openOutputStream(out)) {
                        byte[] buf = new byte[1 << 16];
                        int r;
                        while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
                    }
                    n++;
                }
                log("Exported " + n + " backup file(s).\n");
            } catch (Exception e) {
                final String m = "Export failed: " + e.getMessage();
                main.post(() -> toast(m));
            }
        }, "export").start();
    }

    // ------------------------------------------------------------------ Console tab

    private View buildConsole() {
        LinearLayout box = Ui.vbox(this);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        LinearLayout bar = Ui.hbox(this);
        bar.addView(Ui.text(this, "Console", 18, Ui.ACCENT, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View stop = Ui.button(this, "Stop", Ui.RED, 0xFFFFFFFF, false, true, v -> { runner.cancel(); append("\n[stop requested]\n"); });
        bar.addView(stop, Ui.wrapLp(this, 0, 0, 8, 0));
        View copy = Ui.button(this, "Copy", Ui.CHIP_SEL, Ui.TEXT, false, true, v -> copyLog());
        bar.addView(copy, Ui.wrapLp(this, 0, 0, 8, 0));
        View clear = Ui.button(this, "Clear", Ui.CHIP_SEL, Ui.TEXT, false, true, v -> { logBuf.setLength(0); logView.setText(""); });
        bar.addView(clear, Ui.wrapLp(this, 0, 0, 4, 0));
        bar.addView(barButton(Icons.SAVE, v -> showLogMenu()));
        box.addView(bar, Ui.fullLp(this, 0, 8));

        logScroll = new ScrollView(this);
        logScroll.setBackground(Ui.panel(this, Ui.CARD_DARK, 22));
        logView = Ui.mono(this, "", 11, Ui.MUTED);
        logView.setPadding(dp(10), dp(8), dp(10), dp(8));
        logView.setTextIsSelectable(true);
        logScroll.addView(logView);
        box.addView(logScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout in = Ui.hbox(this);
        stdinInput = new EditText(this);
        stdinInput.setSingleLine(true);
        stdinInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        in.addView(Ui.wrapEdit(stdinInput, "Send a line to spd_dump (while running)"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View send = Ui.button(this, "Send", Ui.ACCENT, Ui.ON_ACCENT, false, true, v -> {
            final String line = stdinInput.getText().toString();
            stdinInput.setText("");
            append("> " + line + "\n");
            new Thread(() -> runner.sendLine(line), "spd-stdin").start();
        });
        in.addView(send, Ui.wrapLp(this, 8, 0, 0, 0));
        box.addView(in, Ui.fullLp(this, 8, 0));
        return box;
    }

    private void copyLog() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("spd log", logBuf.toString()));
        toast("Log copied");
    }

    private void showLogMenu() {
        Ui.dialog(this).setTitle("Console log")
                .setItems(new String[]{"Save to a file", "Share as text"}, (d, which) -> {
                    if (which == 0) {
                        File f = saveLog(logBuf.toString());
                        toast(f != null ? "Saved: " + f.getAbsolutePath() : "Could not save the log");
                    } else {
                        shareLog();
                    }
                }).show();
    }

    /** Writes text to Backup Files/logs/log-yyyyMMdd-HHmmss.txt and keeps the 20 newest. Returns null when it cannot write. */
    private File saveLog(String text) {
        if (text == null || text.trim().isEmpty() || backupDir == null) return null;
        try {
            File dir = new File(backupDir, "logs");
            if (!dir.isDirectory() && !dir.mkdirs()) return null;
            File f = new File(dir, "log-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt");
            try (FileWriter w = new FileWriter(f)) { w.write(text); }
            List<File> logs = new ArrayList<>();
            File[] all = dir.listFiles();
            if (all != null) for (File x : all) if (x.isFile() && x.getName().startsWith("log-")) logs.add(x);
            Collections.sort(logs, Comparator.comparing(File::getName));
            for (int i = 0; i < logs.size() - 20; i++) logs.get(i).delete();
            return f;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Hands the newest part of the console text to any app that accepts text (the last 100,000 characters). */
    private void shareLog() {
        String t = logBuf.toString();
        if (t.length() > 100_000) t = t.substring(t.length() - 100_000);
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "Unisoc Tool log").putExtra(Intent.EXTRA_TEXT, t);
        try {
            startActivity(Intent.createChooser(i, "Share log"));
        } catch (ActivityNotFoundException e) {
            toast("No app found to share text");
        }
    }

    // ------------------------------------------------------------------ dialogs

    private void showSettings() {
        final EditText wait = dialogField("Seconds to wait for the device", String.valueOf(prefs.getInt("wait", 60)));
        wait.setInputType(InputType.TYPE_CLASS_NUMBER);
        final CompoundButton keep = Ui.switchRow(this, "Keep the screen on while a session runs", prefs.getBoolean("keepOn", true));
        final CompoundButton anim = Ui.switchRow(this, "Animations", prefs.getBoolean("anim", true));
        final CompoundButton hap = Ui.switchRow(this, "Haptic feedback on taps", prefs.getBoolean("haptic", true));
        TextView themeLabel = Ui.text(this, "Theme", 15, Ui.TEXT, true);
        final int[] pick = {prefs.getInt("theme", 0)};
        ChipGroup themes = Ui.chipGroup(this);
        themes.setSelectionRequired(true);
        // "Dynamic" (wallpaper colours) is offered on Android 12+ only
        int themeCount = Ui.dynamicAvailable() ? Ui.THEME_NAMES.length : Ui.THEME_NAMES.length - 1;
        if (pick[0] >= themeCount) pick[0] = 0;
        for (int i = 0; i < themeCount; i++) {
            final int idx = i;
            themes.addView(Ui.chip(this, Ui.THEME_NAMES[i], i == pick[0], v -> pick[0] = idx));
        }
        TextView waitLabel = Ui.text(this, "Device wait time (seconds)", 15, Ui.TEXT, true);
        TextView waitHelp = Ui.text(this, "How long the app waits for the phone to appear on USB after you tap an operation. "
                + "Raise it if you need more time to get into download mode. Range 5 - 600.", 13, Ui.MUTED, false);
        TextView keepHelp = Ui.text(this, "Stops the screen from turning off during a flash or backup, which could interrupt it.", 13, Ui.MUTED, false);
        ScrollView sv = new ScrollView(this);
        sv.addView(dialogBox(themeLabel, themes, waitLabel, waitHelp, wait, keep, keepHelp, anim, hap));
        Ui.dialog(this).setTitle("Settings").setView(sv)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    int s = 60;
                    try { s = Integer.parseInt(wait.getText().toString().trim()); } catch (NumberFormatException ignored) { }
                    int oldTheme = prefs.getInt("theme", 0);
                    prefs.edit().putInt("wait", Math.max(5, Math.min(600, s))).putBoolean("keepOn", keep.isChecked())
                            .putBoolean("anim", anim.isChecked()).putBoolean("haptic", hap.isChecked())
                            .putInt("theme", pick[0]).apply();
                    if (pick[0] != oldTheme) recreate();
                }).show();
    }

    private void showAbout() {
        LinearLayout box = Ui.vbox(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(18), dp(18), dp(18), dp(8));
        ImageView logo = new ImageView(this);
        logo.setImageDrawable(new Logo());
        box.addView(logo, Ui.lp(this, dp(56), dp(56), 0, 0, 0, 10));
        TextView name = Ui.text(this, "Unisoc Tool", 20, Ui.TEXT, true);
        name.setGravity(Gravity.CENTER);
        box.addView(name);
        TextView by = Ui.text(this, "by Kryvexx  ·  v" + versionName(), 13, Ui.ACCENT, true);
        by.setGravity(Gravity.CENTER);
        box.addView(by, Ui.fullLp(this, 2, 12));
        TextView what = Ui.text(this, "A phone-side front end for TomKing's spd_dump (with libusb) for Unisoc / Spreadtrum devices. "
                + "Works with or without root.", 14, Ui.MUTED, false);
        what.setGravity(Gravity.CENTER);
        what.setLineSpacing(0, 1.15f);
        box.addView(what, Ui.fullLp(this, 0, 14));
        box.addView(Ui.banner(this, Icons.WARNING, "A wrong loader or partition can permanently brick a phone. Back up persist and the NV "
                + "partitions first, and keep this screen open while a session runs.", Ui.AMBER_BG, Ui.AMBER), Ui.fullLp(this, 0, 12));
        TextView paths = Ui.mono(this, "Backups  " + backupDir.getAbsolutePath() + "\nInput    " + inputDir.getAbsolutePath()
                + "\nLoaders  " + fdlRoot.getAbsolutePath(), 11, Ui.MUTED);
        box.addView(paths, Ui.fullLp(this, 0, 8));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        Ui.dialog(this).setView(sv).setPositiveButton("Close", null).show();
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    private void confirm(String title, String msg, String yes, final Runnable ok) {
        Ui.dialog(this).setTitle(title).setMessage(msg).setNegativeButton("Cancel", null)
                .setPositiveButton(yes, (d, w) -> ok.run()).show();
    }

    private void confirmTyped(String title, String msg, final String word, final Runnable ok) {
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

    private void gateOnWord(AlertDialog dlg, EditText input, final String word) {
        final android.widget.Button pos = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
        pos.setEnabled(false);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { pos.setEnabled(s.toString().trim().equalsIgnoreCase(word)); }
        });
    }

    private EditText dialogField(String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        return e;
    }

    /** Stacks dialog content with Material 3 text fields around every EditText. */
    private LinearLayout dialogBox(View... views) {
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

    private void updateStatusLine() {
        if (statusLine == null) return;
        boolean show = busy || !statusText.isEmpty();
        statusLine.setVisibility(show ? View.VISIBLE : View.GONE);
        statusLine.setText(busy && statusText.isEmpty() ? "Session running..." : statusText);
    }

    /** Colours console lines: errors red, warnings/reconnects amber, success green, commands blue. */
    private CharSequence colorize(CharSequence text) {
        if (text.length() > 60_000) return text;
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(text);
        String s = text.toString();
        int start = 0;
        while (start < s.length()) {
            int end = s.indexOf('\n', start);
            if (end < 0) end = s.length();
            String line = s.substring(start, end).toLowerCase(Locale.US);
            int color = 0;
            if (line.contains("error") || line.contains("fail") || line.contains("cannot") || line.contains("denied")
                    || line.contains("not granted") || line.contains("did not come back")) color = 0xFFFF7A90;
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

    private void append(String s) {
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
                logView.setText(colorize(logBuf));
                logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
            }, 120);
        }
    }

    // ------------------------------------------------------------------ helpers

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private static List<String> list(String... a) {
        return new ArrayList<>(Arrays.asList(a));
    }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) { if (sb.length() > 0) sb.append(", "); sb.append(s); }
        return sb.toString();
    }

    /** "boot.img" -> "boot"; null if the result is not a valid partition name. */
    private static String partFromName(String file) {
        int dot = file.lastIndexOf('.');
        String base = dot > 0 ? file.substring(0, dot) : file;
        return PART.matcher(base).matches() ? base : null;
    }

    static String sizeText(long b) {
        if (b >= 1L << 30) return String.format(Locale.US, "%.2f GB", b / (double) (1L << 30));
        if (b >= 1L << 20) return String.format(Locale.US, "%.1f MB", b / (double) (1L << 20));
        if (b >= 1L << 10) return String.format(Locale.US, "%.0f KB", b / (double) (1L << 10));
        return b + " B";
    }

    /** Splits on spaces, keeping "double quoted" or 'single quoted' parts together. */
    private static List<String> tokenize(String s) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        char quote = 0;
        boolean has = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (quote != 0) {
                if (ch == quote) quote = 0; else cur.append(ch);
            } else if (ch == '"' || ch == '\'') {
                quote = ch; has = true;
            } else if (Character.isWhitespace(ch)) {
                if (cur.length() > 0 || has) { out.add(cur.toString()); cur.setLength(0); has = false; }
            } else {
                cur.append(ch);
            }
        }
        if (cur.length() > 0 || has) out.add(cur.toString());
        return out;
    }

    private static void deleteRecursive(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        f.delete();
    }

    private static byte[] readAll(File f) throws IOException {
        byte[] b = new byte[(int) f.length()];
        try (InputStream in = new FileInputStream(f)) {
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
        }
        return b;
    }

    private static void writeAll(File f, byte[] b) throws IOException {
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(b);
        }
    }

    private void assetCopy(String asset, File dest) throws IOException {
        try (InputStream in = getAssets().open(asset); OutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[1 << 16];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        }
    }

    private void copy(Uri uri, File dest, long expected) throws IOException {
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

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0 && c.getString(i) != null) return c.getString(i);
            }
        } catch (Exception ignored) { }
        String s = uri.getLastPathSegment();
        return s != null ? s : "file.bin";
    }

    private long querySize(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.SIZE);
                if (i >= 0 && !c.isNull(i)) return c.getLong(i);
            }
        } catch (Exception ignored) { }
        return -1;
    }
}

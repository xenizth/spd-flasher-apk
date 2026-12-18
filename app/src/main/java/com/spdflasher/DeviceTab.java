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
final class DeviceTab {
    private final MainActivity host;

    DeviceTab(MainActivity host) { this.host = host; }

    List<UsbDevice> unisocDevices() {
        List<UsbDevice> out = new ArrayList<>();
        UsbManager um = (UsbManager) host.getSystemService(Context.USB_SERVICE);
        if (um == null) return out;
        for (UsbDevice d : um.getDeviceList().values()) {
            if (SpdRunner.isDownloadMode(d)) out.add(d);
        }
        return out;
    }

    void renderDevice() {
        if (host.deviceBox == null) return;
        host.deviceBox.removeAllViews();

        // hero
        Ui.Card hero = Ui.card(host, Ui.HERO, 30, 14);
        LinearLayout heroRow = Ui.hbox(host);
        ImageView hl = new ImageView(host);
        hl.setImageDrawable(new Logo());
        heroRow.addView(hl, Ui.lp(host, host.dp(42), host.dp(42), 0, 0, 12, 0));
        LinearLayout ht = Ui.vbox(host);
        ht.addView(Ui.text(host, "Unisoc Tool", 20, Ui.TEXT, true));
        ht.addView(Ui.text(host, "by Kryvexx", 12, Ui.ACCENT, true));
        ht.addView(Ui.text(host, "Unisoc / Spreadtrum toolkit  ·  Root / No Root", 12, Ui.MUTED, false), Ui.fullLp(host, 2, 0));
        LinearLayout pills = Ui.hbox(host);
        boolean linked = !unisocDevices().isEmpty();
        TextView linkBadge = Ui.badge(host, linked ? "CONNECTED" : "NO DEVICE", linked ? Ui.GREEN : Ui.RED_TEXT,
                linked ? Ui.GREEN_BG : Ui.RED_BG);
        pills.addView(linkBadge, Ui.wrapLp(host, 0, 0, 8, 0));
        if (host.pulse != null) host.pulse.cancel();
        if (linked && host.animOn()) {
            host.pulse = android.animation.ObjectAnimator.ofFloat(linkBadge, "alpha", 1f, 0.45f);
            host.pulse.setDuration(900);
            host.pulse.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            host.pulse.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            host.pulse.start();
        }
        pills.addView(Ui.badge(host, host.rootMode ? "ROOT" : "NO ROOT", Ui.ACCENT, 0x55000000));
        ht.addView(pills, Ui.fullLp(host, 10, 0));
        heroRow.addView(ht, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.addView(heroRow);
        host.deviceBox.addView(hero, Ui.fullLp(host, 8, 8));

        // connection card
        List<UsbDevice> devs = unisocDevices();
        Ui.Card c1 = Ui.card(host, Ui.CARD);
        LinearLayout head = Ui.hbox(host);
        boolean on = !devs.isEmpty();
        head.addView(Ui.iconBox(host, on ? Icons.PLUG : Icons.WARNING, on ? Ui.GREEN_BG : Ui.RED_BG,
                on ? Ui.GREEN : Ui.RED_TEXT, 40), Ui.wrapLp(host, 0, 0, 12, 0));
        head.addView(Ui.text(host, on ? "Unisoc Device Connected" : "No Device Connected", 17, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String idText = on ? String.format(Locale.US, "%04x:%04x", devs.get(0).getVendorId(),
                devs.get(0).getProductId()) : "NONE";
        head.addView(Ui.badge(host, idText.toUpperCase(Locale.US), on ? Ui.GREEN : 0xFFFFFFFF, on ? Ui.GREEN_BG : Ui.RED));
        c1.addView(head);
        String msg = on
                ? "Download-mode device detected on USB. Tap an operation and the app will connect."
                : "Nothing connected yet. Pick an operation first, then plug the phone in (OTG) while holding its download-mode key.";
        TextView m = Ui.text(host, msg, 13, Ui.MUTED, false);
        m.setLineSpacing(0, 1.15f);
        c1.addView(m, Ui.fullLp(host, 12, 0));
        host.deviceBox.addView(c1, Ui.fullLp(host, 8, 8));

        // connection mode card: Material 3 connected button group, exactly one mode selected
        Ui.Card cm = Ui.card(host, Ui.CARD);
        cm.addView(cardHeader(Icons.KEY, "Connection Mode"));
        com.google.android.material.button.MaterialButtonToggleGroup modes =
                new com.google.android.material.button.MaterialButtonToggleGroup(host);
        modes.setSingleSelection(true);
        modes.setSelectionRequired(true);
        int idNoRoot = View.generateViewId();
        int idRoot = View.generateViewId();
        modes.addView(Ui.segment(host, "No Root (Android USB)", idNoRoot));
        modes.addView(Ui.segment(host, "Root (su)", idRoot));
        modes.check(host.rootMode ? idRoot : idNoRoot);
        modes.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) setRootMode(checkedId == idRoot);
        });
        cm.addView(modes, Ui.fullLp(host, 10, 0));
        TextView mt = Ui.text(host, host.rootMode
                ? "Root: the app asks su to open the USB device directly. No Android USB permission pop-ups, and the phone can come back on a new "
                + "USB address without a prompt. Experimental - allow root for this app in Magisk / KernelSU."
                : "No Root: works on any phone. Android hands the app the USB device after you tap OK on the permission dialog.",
                13, Ui.MUTED, false);
        mt.setLineSpacing(0, 1.15f);
        cm.addView(mt, Ui.fullLp(host, 10, 0));
        host.deviceBox.addView(cm, Ui.fullLp(host, 8, 8));

        // toolchain card
        Ui.Card c2 = Ui.card(host, Ui.CARD);
        c2.addView(cardHeader(Icons.CHIP, "Platform Binaries & Toolchain"));
        c2.addView(Ui.text(host, "Everything is built into the app. No Termux or downloads, and root is optional.", 14, Ui.MUTED, false),
                Ui.fullLp(host, 6, 12));
        boolean fdlOk = hasProfile() && fdlFile(1).isFile() && fdlFile(2).isFile();
        LinearLayout r1 = Ui.hbox(host);
        r1.addView(miniStatus(Icons.BOLT, "spd_dump", "Spreadtrum BROM Engine", true), miniLp(true));
        r1.addView(miniStatus(Icons.PLUG, "libusb 1.0.27", "USB host driver", true), miniLp(false));
        c2.addView(r1, Ui.fullLp(host, 0, 0));
        LinearLayout r2 = Ui.hbox(host);
        r2.addView(miniStatus(Icons.SAVE, "FDL pair", hasProfile() ? chipLabel() + " / " + brandLabel() : "No profile", fdlOk),
                miniLp(true));
        r2.addView(miniStatus(Icons.REFRESH, "Reconnect", "Re-attaches after FDL1", true), miniLp(false));
        c2.addView(r2, Ui.fullLp(host, 8, 0));
        host.deviceBox.addView(c2, Ui.fullLp(host, 8, 8));

        // profile card
        Ui.Card c3 = Ui.card(host, Ui.CARD);
        LinearLayout h3 = Ui.hbox(host);
        h3.addView(cardHeader(Icons.PHONE, "Device Hardware Profile"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        h3.addView(Ui.button(host, "Auto-Detect", Ui.CHIP_SEL, Ui.TEXT, false, true, v -> autoDetect()));
        c3.addView(h3);

        String problem = profileProblem();
        if (!hasProfile()) {
            c3.addView(Ui.banner(host, Icons.WARNING, "Device setup required: pick a chipset and brand below before running operations.",
                    Ui.RED_BANNER, Ui.RED_TEXT), Ui.fullLp(host, 12, 0));
        } else {
            String ok = "Active profile: " + chipLabel() + " / " + brandLabel() + "\n"
                    + (problem == null ? "FDL pair ready" : problem);
            c3.addView(Ui.banner(host, problem == null ? Icons.CHECK : Icons.WARNING, ok,
                    problem == null ? Ui.BLUE_BANNER : Ui.AMBER_BG, problem == null ? Ui.TEXT : Ui.AMBER),
                    Ui.fullLp(host, 12, 0));
        }

        if (hasProfile()) {
            File sf = host.sizesFile();
            String sizeLine = sf != null && sf.isFile()
                    ? "Partition sizes: saved " + new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).format(new Date(sf.lastModified()))
                    + " (" + PartitionTable.load(sf).size() + " partitions)"
                    : "Partition sizes: not read for this profile yet. Run Operations > Partition Table to save them.";
            c3.addView(Ui.text(host, sizeLine, 13, Ui.MUTED, false), Ui.fullLp(host, 0, 8));
        }
        c3.addView(Ui.text(host, "Chipset Model", 14, Ui.MUTED, true), Ui.fullLp(host, 12, 6));
        ChipGroup chips = Ui.chipGroup(host);
        for (Profiles.Chip chip : Profiles.CHIPS) {
            final Profiles.Chip cc = chip;
            chips.addView(Ui.chip(host, chip.label, chip.id.equals(host.chipId), v -> selectChip(cc)));
        }
        c3.addView(chips);

        c3.addView(Ui.text(host, "Manufacturer / Brand", 14, Ui.MUTED, true), Ui.fullLp(host, 12, 6));
        Profiles.Chip cur = host.chipId == null ? null : Profiles.find(host.chipId);
        if (cur == null) {
            c3.addView(Ui.text(host, "Select a chipset first.", 13, Ui.MUTED, false));
        } else {
            ChipGroup brands = Ui.chipGroup(host);
            for (String b : cur.brands) {
                final String bid = b.toLowerCase(Locale.US);
                brands.addView(Ui.chip(host, b, bid.equals(host.brandId), v -> selectProfile(host.chipId, bid)));
            }
            c3.addView(brands);

            c3.addView(Ui.text(host, "Load addresses", 14, Ui.MUTED, true), Ui.fullLp(host, 12, 4));
            c3.addView(Ui.text(host, "Defaults for the chosen chipset. Change them only if your loader documents other values.",
                    13, Ui.MUTED, false), Ui.fullLp(host, 0, 4));
            c3.addView(addrBlock("FDL1 address",
                    "RAM address where the first loader (fdl1.bin) is copied.", "fdl1"), Ui.fullLp(host, 10, 0));
            c3.addView(addrBlock("FDL2 address",
                    "RAM address where the second loader (fdl2.bin) is copied.", "fdl2"), Ui.fullLp(host, 10, 0));
            c3.addView(addrBlock("exec_addr - Standard",
                    "Sent before FDL1 when Hex Mode is Standard (Operations tab). Leave empty if unused.", "exec"),
                    Ui.fullLp(host, 10, 0));
            c3.addView(addrBlock("exec_addr - Alternate",
                    "Sent before FDL1 when Hex Mode is Alternate (Operations tab). Leave empty if unused.", "alt"),
                    Ui.fullLp(host, 10, 0));
        }
        host.deviceBox.addView(c3, Ui.fullLp(host, 8, 8));
    }

    void setRootMode(final boolean want) {
        if (host.busy) { host.toast("A session is running"); return; }
        if (!want) {
            host.rootMode = false;
            host.prefs.edit().putBoolean("root", false).apply();
            renderDevice();
            return;
        }
        host.toast("Asking for root...");
        new Thread(() -> {
            final boolean ok = SpdRunner.checkRoot();
            host.main.post(() -> {
                if (ok) {
                    host.rootMode = true;
                    host.prefs.edit().putBoolean("root", true).apply();
                } else {
                    host.toast("Root was not granted. Install Magisk / KernelSU and allow Unisoc Tool, then try again.");
                }
                renderDevice();
            });
        }, "root-check").start();
    }

    LinearLayout cardHeader(int kind, String label) {
        LinearLayout h = Ui.hbox(host);
        h.addView(Ui.icon(host, kind, 16, Ui.ACCENT), Ui.wrapLp(host, 0, 2, 8, 0));
        h.addView(Ui.text(host, label, 15, Ui.ACCENT, true));
        return h;
    }

    LinearLayout.LayoutParams miniLp(boolean first) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p.leftMargin = host.dp(first ? 0 : 4);
        p.rightMargin = host.dp(first ? 4 : 0);
        return p;
    }

    View miniStatus(int kind, String name, String sub, boolean ready) {
        Ui.Card l = Ui.card(host, Ui.CARD_DARK, 16, 11);
        LinearLayout top = Ui.hbox(host);
        top.addView(Ui.iconBox(host, kind, ready ? Ui.GREEN_BG : Ui.RED_BG, ready ? Ui.GREEN : Ui.RED_TEXT, 34));
        View sp = new View(host);
        top.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));
        top.addView(Ui.badge(host, ready ? "READY" : "MISSING", ready ? Ui.GREEN : Ui.RED_TEXT,
                ready ? Ui.GREEN_BG : Ui.RED_BG));
        l.addView(top);
        l.addView(Ui.text(host, name, 14, Ui.TEXT, true), Ui.fullLp(host, 8, 0));
        TextView s = Ui.text(host, sub, 12, Ui.MUTED, false);
        l.addView(Ui.ellipsized(s, 1), Ui.fullLp(host, 2, 0));
        return l;
    }

    /** A visible label and description above an address field, so the name stays readable after typing. */
    View addrBlock(String title, String description, String key) {
        LinearLayout box = Ui.vbox(host);
        box.addView(Ui.text(host, title, 14, Ui.TEXT, true));
        box.addView(Ui.text(host, description, 12, Ui.MUTED, false), Ui.fullLp(host, 2, 0));
        box.addView(addrField(title, key), Ui.fullLp(host, 6, 0));
        return box;
    }

    /** Address text field (Material 3 outlined). The name stays visible above it, so it is never lost after typing. */
    View addrField(String hint, final String key) {
        TextInputLayout til = Ui.field(host, "Address (hex or decimal)", true);
        final EditText e = til.getEditText();
        e.setText(addr(key));
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                host.prefs.edit().putString(host.chipId + "." + key, s.toString().trim()).apply();
            }
        });
        return til;
    }

    boolean hasProfile() { return host.chipId != null && host.brandId != null; }

    String chipLabel() {
        Profiles.Chip c = host.chipId == null ? null : Profiles.find(host.chipId);
        return c == null ? "-" : c.label;
    }

    String brandLabel() {
        if (host.brandId == null) return "-";
        Profiles.Chip c = host.chipId == null ? null : Profiles.find(host.chipId);
        if (c != null) for (String b : c.brands) if (b.toLowerCase(Locale.US).equals(host.brandId)) return b;
        return host.brandId;
    }

    File profileDir(String chip, String brand) { return new File(host.fdlRoot, chip + "/" + brand); }

    File fdlFile(int n) { return new File(profileDir(host.chipId, host.brandId), "fdl" + n + ".bin"); }

    String addr(String key) {
        Profiles.Chip c = Profiles.find(host.chipId);
        String def = "";
        if (c != null) def = key.equals("fdl1") ? c.fdl1 : key.equals("fdl2") ? c.fdl2
                : key.equals("exec") ? c.exec : c.execAlt;
        return host.prefs.getString(host.chipId + "." + key, def);
    }

    void selectChip(Profiles.Chip chip) {
        host.chipId = chip.id;
        host.brandId = chip.brands.length == 1 ? chip.brands[0].toLowerCase(Locale.US) : null;
        host.savePrefs();
        ensurePreset();
        host.autoDetectExec();
        host.renderAll();
    }

    void selectProfile(String chip, String brand) {
        host.chipId = chip;
        host.brandId = brand;
        host.savePrefs();
        ensurePreset();
        host.autoDetectExec();
        host.renderAll();
    }

    /** The one loader pair bundled with the app: Infinix UMS9230. */
    void ensurePreset() {
        if (!"ums9230".equals(host.chipId) || !"infinix".equals(host.brandId)) return;
        File dir = profileDir("ums9230", "infinix");
        File f1 = new File(dir, "fdl1.bin"), f2 = new File(dir, "fdl2.bin");
        if (f1.isFile() && f2.isFile()) return;
        dir.mkdirs();
        try {
            host.assetCopy("fdl/ums9230_infinix/fdl1-dl.bin", f1);
            host.assetCopy("fdl/ums9230_infinix/fdl2-dl.bin", f2);
        } catch (IOException e) {
            host.toast("Could not unpack the built-in loaders: " + e.getMessage());
        }
    }

    List<String[]> listProfiles() { return listProfilesIn(host.fdlRoot); }

    static List<String[]> listProfilesIn(File root) {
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

    void autoDetect() {
        if (listProfiles().isEmpty()) {
            host.chipId = "ums9230";
            host.brandId = "infinix";
            ensurePreset();
        }
        final List<String[]> found = listProfiles();
        if (found.isEmpty()) { host.toast("No loader files found. Import them in Files > FDLs."); return; }
        if (found.size() == 1) {
            selectProfile(found.get(0)[0], found.get(0)[1]);
            host.toast("Profile: " + found.get(0)[0] + " / " + found.get(0)[1]);
            return;
        }
        String[] names = new String[found.size()];
        for (int i = 0; i < names.length; i++) names[i] = found.get(i)[0] + " / " + found.get(i)[1];
        Ui.dialog(host).setTitle("Choose profile").setItems(names,
                (d, w) -> selectProfile(found.get(w)[0], found.get(w)[1])).show();
    }

    /**
     * A download-mode phone was plugged in. If no profile is chosen and exactly one is saved, that profile is selected.
     * The phone's model cannot be read over USB, so this is the only automatic match. Then says whether sizes are saved.
     */
    void onDeviceAttached() {
        if (host.busy) return;
        if (!hasProfile()) {
            List<String[]> found = listProfiles();
            if (found.size() != 1) {
                host.toast("Phone detected. Pick a device profile in the Device tab.");
                return;
            }
            selectProfile(found.get(0)[0], found.get(0)[1]);
        }
        File sf = host.sizesFile();
        host.toast(sf != null && sf.isFile()
                ? "Phone detected. Using " + chipLabel() + " / " + brandLabel() + ", partition sizes are saved."
                : "Phone detected. Run Operations > Partition Table once to save the sizes for " + chipLabel() + " / " + brandLabel() + ".");
    }

    /** null if the profile can run operations, otherwise a short reason. */
    String profileProblem() {
        if (!hasProfile()) return "Select a chipset and brand in the Device tab first.";
        if (!fdlFile(1).isFile() || !fdlFile(2).isFile())
            return "FDL1/FDL2 missing for " + chipLabel() + " / " + brandLabel() + ". Import them in Files > FDLs.";
        if (!MainActivity.ADDR.matcher(addr("fdl1")).matches() || !MainActivity.ADDR.matcher(addr("fdl2")).matches())
            return "Enter valid FDL1 and FDL2 addresses (like 0x65000800) in the Device tab.";
        return null;
    }
}

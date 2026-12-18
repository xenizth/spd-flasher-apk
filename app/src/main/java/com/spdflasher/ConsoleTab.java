package com.spdflasher;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The Console tab: the output, find and error jumps, the save and share menu, and the operation history.
 * Calls back into MainActivity through host.
 */
final class ConsoleTab {
    private static final int HIT = 0x66FFD54F;        // every match
    private static final int HIT_NOW = 0xCCFF9800;    // the match the user is on

    private final MainActivity host;

    private LinearLayout searchRow;                   // hidden until Find is tapped
    private EditText searchInput;
    private TextView searchCount;
    private String term = "";
    private int current = -1;                         // index into the matches of term, -1 for none
    private int hitCount;                             // matches found at the last redraw
    private int errCursor = -1;                       // index into the error lines
    private String note;                              // shown instead of the match count, for example "Error 2 of 5"
    private boolean held;                             // stay where the user navigated instead of following new output

    ConsoleTab(MainActivity host) { this.host = host; }

    View buildConsole() {
        LinearLayout box = Ui.vbox(host);
        box.setPadding(host.dp(16), host.dp(8), host.dp(16), host.dp(8));
        LinearLayout bar = Ui.hbox(host);
        bar.addView(Ui.text(host, "Console", 18, Ui.ACCENT, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View find = Ui.button(host, "Find", Ui.CHIP_SEL, Ui.TEXT, false, true, v -> toggleSearch());
        bar.addView(find, Ui.wrapLp(host, 0, 0, 8, 0));
        View stop = Ui.button(host, "Stop", Ui.RED, 0xFFFFFFFF, false, true, v -> { host.runner.cancel(); host.append("\n[stop requested]\n"); });
        bar.addView(stop, Ui.wrapLp(host, 0, 0, 8, 0));
        View copy = Ui.button(host, "Copy", Ui.CHIP_SEL, Ui.TEXT, false, true, v -> copyLog());
        bar.addView(copy, Ui.wrapLp(host, 0, 0, 8, 0));
        View clear = Ui.button(host, "Clear", Ui.CHIP_SEL, Ui.TEXT, false, true, v -> {
            host.logBuf.setLength(0);
            host.logView.setText("");
            held = false;
            current = -1;
            errCursor = -1;
            note = null;
            hitCount = 0;
            updateCount();
        });
        bar.addView(clear, Ui.wrapLp(host, 0, 0, 4, 0));
        bar.addView(host.barButton(Icons.SAVE, v -> showLogMenu()));
        box.addView(bar, Ui.fullLp(host, 0, 8));

        searchRow = Ui.hbox(host);
        searchRow.setVisibility(View.GONE);
        searchInput = new EditText(host);
        searchInput.setSingleLine(true);
        searchInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { setTerm(s.toString()); }
            @Override public void afterTextChanged(Editable s) { }
        });
        searchRow.addView(Ui.wrapEdit(searchInput, "Find in console"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        searchCount = Ui.text(host, "", 12, Ui.MUTED, false);
        searchRow.addView(searchCount, Ui.wrapLp(host, 8, 0, 4, 0));
        searchRow.addView(Ui.button(host, "Prev", Ui.CHIP_SEL, Ui.TEXT, false, true, v -> jump(-1)), Ui.wrapLp(host, 0, 0, 4, 0));
        searchRow.addView(Ui.button(host, "Next", Ui.CHIP_SEL, Ui.TEXT, false, true, v -> jump(1)), Ui.wrapLp(host, 0, 0, 4, 0));
        searchRow.addView(Ui.button(host, "Errors", Ui.CHIP_SEL, Ui.TEXT, false, true, v -> jumpError()), Ui.wrapLp(host, 0, 0, 4, 0));
        searchRow.addView(Ui.button(host, "Close", Ui.CHIP_SEL, Ui.TEXT, false, true, v -> closeSearch()));
        box.addView(searchRow, Ui.fullLp(host, 0, 8));

        host.logScroll = new ScrollView(host);
        host.logScroll.setBackground(Ui.panel(host, Ui.CARD_DARK, 22));
        host.logView = Ui.mono(host, "", 11, Ui.MUTED);
        host.logView.setPadding(host.dp(10), host.dp(8), host.dp(10), host.dp(8));
        host.logView.setTextIsSelectable(true);
        host.logScroll.addView(host.logView);
        box.addView(host.logScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout in = Ui.hbox(host);
        host.stdinInput = new EditText(host);
        host.stdinInput.setSingleLine(true);
        host.stdinInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        in.addView(Ui.wrapEdit(host.stdinInput, "Send a line to spd_dump (while running)"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View send = Ui.button(host, "Send", Ui.ACCENT, Ui.ON_ACCENT, false, true, v -> {
            final String line = host.stdinInput.getText().toString();
            host.stdinInput.setText("");
            host.append("> " + line + "\n");
            new Thread(() -> host.runner.sendLine(line), "spd-stdin").start();
        });
        in.addView(send, Ui.wrapLp(host, 8, 0, 0, 0));
        box.addView(in, Ui.fullLp(host, 8, 0));
        return box;
    }

    // ------------------------------------------------------------------ find

    private void toggleSearch() {
        if (searchRow.getVisibility() == View.VISIBLE) { closeSearch(); return; }
        searchRow.setVisibility(View.VISIBLE);
        searchInput.requestFocus();
        updateCount();
    }

    private void closeSearch() {
        searchRow.setVisibility(View.GONE);
        searchInput.setText("");
        setTerm("");
    }

    /** A new search text: the first match is shown at once. An empty text clears the highlights. */
    private void setTerm(String t) {
        term = t == null ? "" : t;
        current = -1;
        errCursor = -1;
        note = null;
        List<Integer> hits = ConsoleSearch.matches(host.logBuf, term);
        held = !hits.isEmpty();
        if (!hits.isEmpty()) current = 0;
        redraw();
        if (current >= 0) scrollTo(hits.get(current));
    }

    /** Next or previous match, wrapping at the ends. */
    private void jump(int dir) {
        List<Integer> hits = ConsoleSearch.matches(host.logBuf, term);
        if (hits.isEmpty()) { hitCount = 0; updateCount(); return; }
        note = null;
        current = ConsoleSearch.step(hits.size(), current, dir > 0);
        held = true;
        redraw();
        scrollTo(hits.get(current));
    }

    /** Next line that looks like an error (the same test the colors use). */
    private void jumpError() {
        List<Integer> errs = ConsoleSearch.errorLines(host.logBuf);
        if (errs.isEmpty()) { host.toast("No error lines in the console"); return; }
        errCursor = ConsoleSearch.step(errs.size(), errCursor >= errs.size() ? -1 : errCursor, true);
        note = "Error " + (errCursor + 1) + " of " + errs.size();
        held = true;
        updateCount();
        scrollTo(errs.get(errCursor));
    }

    /** Called on the main thread after each console update: highlights every match and returns the text to show. */
    CharSequence decorate(CharSequence text) {
        List<Integer> hits = term.isEmpty() ? new ArrayList<Integer>() : ConsoleSearch.matches(text, term);
        hitCount = hits.size();
        updateCount();
        if (hits.isEmpty()) return text;
        SpannableStringBuilder sb = text instanceof SpannableStringBuilder
                ? (SpannableStringBuilder) text : new SpannableStringBuilder(text);
        int len = term.length();
        for (int i = 0; i < hits.size(); i++) {
            int s = hits.get(i);
            sb.setSpan(new BackgroundColorSpan(i == current ? HIT_NOW : HIT), s, s + len, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    /** Redraws the console with the current highlights. */
    private void redraw() {
        host.logView.setText(decorate(host.colorize(host.logBuf)));
    }

    private void updateCount() {
        if (searchCount == null) return;
        if (note != null) searchCount.setText(note);
        else if (term.isEmpty()) searchCount.setText("");
        else if (hitCount == 0) searchCount.setText("No matches");
        else if (current < 0) searchCount.setText(hitCount + (hitCount == 1 ? " match" : " matches"));
        else searchCount.setText((current + 1) + " of " + hitCount);
    }

    /** Puts the given character offset of the console on screen, once the layout is up to date. */
    private void scrollTo(final int offset) {
        host.logView.post(() -> {
            try {
                Layout l = host.logView.getLayout();
                if (l == null) return;
                int at = Math.max(0, Math.min(offset, host.logView.length()));
                int y = l.getLineTop(l.getLineForOffset(at));
                host.logScroll.smoothScrollTo(0, Math.max(0, y - host.dp(48)));
            } catch (RuntimeException ignored) {
                // the text changed while scrolling; the next navigation fixes it
            }
        });
    }

    /** True while the user is looking at a match, so new output does not pull the view to the bottom. */
    boolean holdScroll() { return held; }

    /** A new session starts: the console follows its output again. */
    void releaseScroll() { held = false; }

    // ------------------------------------------------------------------ save, share, history

    void copyLog() {
        ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("spd log", host.logBuf.toString()));
        host.toast("Log copied");
    }

    void showLogMenu() {
        Ui.dialog(host).setTitle("Console log")
                .setItems(new String[]{"Save to a file", "Share as text", "Operation history"}, (d, which) -> {
                    if (which == 0) {
                        File f = saveLog(host.logBuf.toString());
                        host.toast(f != null ? "Saved: " + f.getAbsolutePath() : "Could not save the log");
                    } else if (which == 1) {
                        shareLog();
                    } else {
                        showHistory();
                    }
                }).show();
    }

    /** Writes text to Backup Files/logs/log-yyyyMMdd-HHmmss.txt and keeps the newest ones (Settings: logs to keep). Returns null when it cannot write. */
    File saveLog(String text) {
        return saveText("log-", text);
    }

    private File saveText(String prefix, String text) {
        if (text == null || text.trim().isEmpty() || host.backupDir == null) return null;
        try {
            File dir = new File(host.backupDir, "logs");
            if (!dir.isDirectory() && !dir.mkdirs()) return null;
            File f = new File(dir, prefix + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt");
            try (FileWriter w = new FileWriter(f)) { w.write(text); }
            keepNewest(dir, prefix, host.logKeep());
            return f;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static void keepNewest(File dir, String prefix, int keep) {
        List<File> files = new ArrayList<>();
        File[] all = dir.listFiles();
        if (all != null) for (File x : all) if (x.isFile() && x.getName().startsWith(prefix)) files.add(x);
        Collections.sort(files, Comparator.comparing(File::getName));
        for (int i = 0; i < files.size() - keep; i++) files.get(i).delete();
    }

    /** Hands the newest part of the console text to any app that accepts text (the last 100,000 characters). */
    void shareLog() {
        String t = host.logBuf.toString();
        if (t.length() > 100_000) t = t.substring(t.length() - 100_000);
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "Unisoc Tool log").putExtra(Intent.EXTRA_TEXT, t);
        try {
            host.startActivity(Intent.createChooser(i, "Share log"));
        } catch (ActivityNotFoundException e) {
            host.toast("No app found to share text");
        }
    }

    /** The operations recorded for finished sessions, newest first, with share, save and clear. */
    void showHistory() {
        String text;
        try {
            text = History.newestFirst(History.read(host.historyFile()));
        } catch (IOException | RuntimeException e) {
            text = "";
        }
        final String shown = text.trim().isEmpty() ? "" : text;
        TextView body = Ui.mono(host, shown.isEmpty() ? "No operations recorded yet." : shown, 12, Ui.TEXT);
        body.setPadding(host.dp(16), host.dp(8), host.dp(16), host.dp(8));
        body.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(host);
        sv.addView(body);
        Ui.dialog(host).setTitle("Operation history")
                .setView(sv)
                .setPositiveButton("Save to a file", (d, w) -> {
                    File f = saveText("history-", shown);
                    host.toast(f != null ? "Saved: " + f.getAbsolutePath() : "Nothing to save, or it could not be written");
                })
                .setNeutralButton("Share", (d, w) -> {
                    if (shown.isEmpty()) host.toast("Nothing to share yet");
                    else host.tabSettings.shareText("Unisoc Tool operation history", shown);
                })
                .setNegativeButton("Clear", (d, w) -> host.confirm("Clear the operation history?",
                        "This removes every recorded operation. Backup files and saved logs are not affected.",
                        "Clear", this::clearHistory))
                .show();
    }

    private void clearHistory() {
        try {
            History.write(host.historyFile(), "");
            host.toast("Operation history cleared");
        } catch (IOException | RuntimeException e) {
            host.toast("Could not clear the history");
        }
    }
}

package com.nexora.app.ui.faculty;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonObject;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.nexora.app.R;
import com.nexora.app.ble.BleBeacon;
import com.nexora.app.ble.BleSupport;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.BaseActivity;

import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.Map;

/** Shows the server-issued QR, rotates it on the server's clock, and refreshes the class list.
 *  Also used to view and correct closed sessions. */
public class LiveSessionActivity extends BaseActivity {
    public static final String EXTRA_ID = "session_id";

    private String id;
    private JsonObject session;
    private String payload;
    private long expiresAtServerMs;
    private long serverOffsetMs;
    private int intervalSec = 30;
    private boolean fetching;
    private int filter = 0;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ImageView qr;
    private ProgressBar bar;
    private TextView countdown, intervalText;
    private LinearLayout students;
    private int pollTick = 0;
    private final BleBeacon beacon = new BleBeacon();
    private TextView bleStatus;
    private final androidx.activity.result.ActivityResultLauncher<String[]> blePerms = registerForActivityResult(
            new androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(), r -> fetchQr(false));

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (isOpen()) {
                long left = (expiresAtServerMs - (System.currentTimeMillis() + serverOffsetMs)) / 1000;
                if (payload != null) {
                    long l = Math.max(0, left);
                    countdown.setText("New code in " + l + " s");
                    bar.setMax(intervalSec);
                    bar.setProgress((int) l);
                    // Bar turns red in the last 5 seconds
                    bar.setProgressTintList(android.content.res.ColorStateList.valueOf(
                            Ui.attr(LiveSessionActivity.this, l <= 5 ? R.attr.nxDanger : R.attr.nxTileBlue)));
                }
                if (left <= 0) fetchQr(false);
                if (++pollTick % 4 == 0) loadSession();
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_live_session);
        id = getIntent().getStringExtra(EXTRA_ID);
        qr = findViewById(R.id.qr);
        bar = findViewById(R.id.countdownBar);
        countdown = findViewById(R.id.countdown);
        intervalText = findViewById(R.id.interval);
        students = findViewById(R.id.students);
        bleStatus = findViewById(R.id.bleStatus);
        fitQrToScreen();
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.rotate).setOnClickListener(v -> fetchQr(true));
        findViewById(R.id.close).setOnClickListener(v -> Ui.confirm(this, "Close attendance?",
                "Every QR code for this lecture stops working immediately. You can still correct records afterwards.", "Close session", this::close));
        MaterialButtonToggleGroup group = findViewById(R.id.filter);
        group.addOnButtonCheckedListener((g, checkedId, isChecked) -> {
            if (!isChecked) return;
            filter = checkedId == R.id.fPresent ? 1 : checkedId == R.id.fAbsent ? 2 : 0;
            renderStudents();
        });
        if (!BleSupport.hasPermissions(this)) blePerms.launch(BleSupport.permissions());
        loadSession();

        // Blinking LIVE dot
        android.animation.ObjectAnimator blink = android.animation.ObjectAnimator.ofFloat(findViewById(R.id.liveDot), View.ALPHA, 1f, 0.15f);
        blink.setDuration(800);
        blink.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        blink.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        blink.start();
    }

    @Override
    protected void onDestroy() {
        beacon.stop();
        super.onDestroy();
    }

    @Override protected void onResume() { super.onResume(); if (session != null) loadSession(); handler.post(tick); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(tick); }

    private boolean isOpen() { return session != null && "open".equals(J.str(session, "status")); }

    private void loadSession() {
        Api.get("faculty/sessions/" + id, d -> {
            boolean first = session == null;
            session = d.getAsJsonObject();
            render();
            if (first && isOpen()) fetchQr(false);
        }, e -> { if (session == null) Ui.toast(this, e.message); });
    }

    private void fetchQr(boolean force) {
        if (fetching || !isOpen()) return;
        fetching = true;
        Api.Ok ok = d -> {
            fetching = false;
            JsonObject o = d.getAsJsonObject();
            long server = OffsetDateTime.parse(J.str(o, "server_time")).toInstant().toEpochMilli();
            serverOffsetMs = server - System.currentTimeMillis();
            expiresAtServerMs = OffsetDateTime.parse(J.str(o, "expires_at")).toInstant().toEpochMilli();
            intervalSec = J.i(o, "interval_seconds");
            String p = J.str(o, "payload");
            if (!p.equals(payload)) {
                payload = p;
                qr.setImageBitmap(makeQr(p));
            }
            intervalText.setText("Refresh interval: " + intervalSec + " seconds");
            long range = J.has(o, "range_meters") ? o.get("range_meters").getAsLong() : 0;
            if (range > 0) {
                beacon.update(this, o.get("ble_window").getAsLong(), J.str(o, "ble_mac"), (msg, good) -> {
                    bleStatus.setText((good ? "📶  " : "⚠  ") + msg + (good ? " (about " + range + " m)" : ""));
                    bleStatus.setTextColor(Ui.attr(this, good ? R.attr.nxSuccess : R.attr.nxDanger));
                });
            } else {
                bleStatus.setText("Distance check is off for this lecture.");
                bleStatus.setTextColor(Ui.attr(this, R.attr.nxMuted));
            }
            ((TextView) findViewById(R.id.shortCode)).setText(J.str(o, "short_code"));
        };
        Api.Fail fail = e -> {
            fetching = false;
            countdown.setText(e.message);
            if ("SESSION_CLOSED".equals(e.code)) loadSession();
        };
        if (force) Api.post("faculty/sessions/" + id + "/rotate", null, ok, fail);
        else Api.get("faculty/sessions/" + id + "/qr", ok, fail);
    }

    private Bitmap makeQr(String text) {
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, 1);
            int size = 720;
            BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints);
            int[] px = new int[size * size];
            for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) px[y * size + x] = m.get(x, y) ? 0xFF1D1B18 : 0xFFFFFFFF;
            return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888);
        } catch (Exception e) {
            Ui.toast(this, "Could not draw the QR code.");
            return null;
        }
    }

    private void close() {
        Api.post("faculty/sessions/" + id + "/close", null, d -> {
            Ui.toast(this, "Session closed. All QR codes are now invalid.");
            beacon.stop();
            payload = null;
            loadSession();
        }, e -> Ui.toast(this, e.message));
    }

    /** Keeps the QR panel fully visible on small phones, in landscape and on tablets. */
    private void fitQrToScreen() {
        android.content.res.Configuration cfg = getResources().getConfiguration();
        int full = Math.min(cfg.screenWidthDp, Ui.CONTENT_MAX_DP) - 40;
        int cap = Math.min(Math.min(full, 460), Math.max(260, cfg.screenHeightDp - 120));
        if (cap < full) {
            View panel = findViewById(R.id.qrPanel);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) panel.getLayoutParams();
            lp.width = Ui.dp(this, cap);
            lp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
            panel.setLayoutParams(lp);
        }
    }

    private void render() {
        boolean open = isOpen();
        ((TextView) findViewById(R.id.heading)).setText(open ? "LIVE ATTENDANCE" : "SESSION RECORD");
        findViewById(R.id.liveDot).setVisibility(open ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.subject)).setText(J.str(session, "subject_name"));
        ((TextView) findViewById(R.id.meta)).setText(J.str(session, "subject_code") + " · " + J.str(session, "class")
                + (J.has(session, "room") ? " · " + J.str(session, "room") : ""));
        findViewById(R.id.qrPanel).setVisibility(open ? View.VISIBLE : View.GONE);
        findViewById(R.id.controls).setVisibility(open ? View.VISIBLE : View.GONE);
        TextView closed = findViewById(R.id.closedNote);
        closed.setVisibility(open ? View.GONE : View.VISIBLE);
        closed.setText("Closed " + Ui.fmt(J.str(session, "closed_at")) + ". Tap a student to correct their record.");

        int present = J.i(session, "present"), total = J.i(session, "total");
        count(R.id.present, present, "Present", com.nexora.app.core.Bento.PLAIN, Ui.attr(this, R.attr.nxSuccess));
        count(R.id.absent, total - present, "Absent", com.nexora.app.core.Bento.PLAIN, Ui.attr(this, R.attr.nxDanger));
        count(R.id.total, total, "Class", com.nexora.app.core.Bento.INK, 0);
        renderStudents();
    }

    /** Minimal bento tile: large light number, small spaced label. valueColor 0 = tile's text colour. */
    private void count(int viewId, int value, String label, int kind, int valueColor) {
        int fg = valueColor != 0 ? valueColor : com.nexora.app.core.Bento.fg(this, kind);
        SpannableStringBuilder s = new SpannableStringBuilder(String.valueOf(value));
        s.setSpan(new ForegroundColorSpan(fg), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int start = s.length();
        s.append("\n").append(label.toUpperCase());
        s.setSpan(new AbsoluteSizeSpan(11, true), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new ForegroundColorSpan(com.nexora.app.core.Bento.sub(this, kind)), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView t = findViewById(viewId);
        t.setTypeface(com.nexora.app.core.Ui.font(this, true));
        t.setLetterSpacing(0.04f);
        t.setText(s);
        t.setBackground(com.nexora.app.core.Bento.background(this, kind));
        t.setElevation(0f);
        Ui.roundClip(t, Ui.dp(this, 28));
    }

    private void renderStudents() {
        if (session == null) return;
        students.removeAllViews();
        for (JsonObject st : J.list(session, "students")) {
            String status = J.str(st, "status");
            boolean present = status.equals("present") || status.equals("late");
            if (filter == 1 && !present || filter == 2 && present) continue;
            String sub = J.str(st, "enrollment_no")
                    + (J.has(st, "marked_at") ? " · " + Ui.fmt(J.str(st, "marked_at"), "h:mm:ss a") : "")
                    + ("manual".equals(J.str(st, "method")) ? " · manual" : "")
                    + (J.b(st, "flagged") ? " · ⚑ flagged" : "");
            String roll = J.has(st, "roll_no") ? J.str(st, "roll_no") + ".  " : "";
            students.addView(Ui.row(students, roll + J.str(st, "name"), sub, Ui.statusChip(this, status), v -> edit(st)));
        }
    }

    private void edit(JsonObject st) {
        String[] options = {"present", "late", "absent"};
        String[] labels = {"Mark Present", "Mark Late", "Mark Absent"};
        new MaterialAlertDialogBuilder(this).setTitle(J.str(st, "name")).setItems(labels, (d, which) -> {
            String status = options[which];
            if (status.equals(J.str(st, "status"))) return;
            Ui.askText(this, "Reason for correction", "Required for the audit log", 5, reason ->
                    Api.post("faculty/sessions/" + id + "/manual",
                            J.obj("student_id", J.str(st, "student_id"), "status", status, "reason", reason),
                            ok -> { Ui.toast(this, "Attendance updated."); loadSession(); },
                            e -> Ui.toast(this, e.message)));
        }).show();
    }
}

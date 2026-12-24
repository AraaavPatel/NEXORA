package com.nexora.app.ui;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.CrashLog;
import com.nexora.app.core.J;
import com.nexora.app.core.Prefs;

public class LoginActivity extends BaseActivity {
    private EditText email, password;
    private TextView error;
    private View button, progress;
    private com.nexora.app.ui.views.MascotView mascot;
    private View stage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean signedIn = Prefs.token() != null && !Prefs.role().isEmpty();
        setContentView(R.layout.activity_login);
        if (CrashLog.showIfAny(this, () -> { if (signedIn) openHome(); })) {
            bind();
            return;
        }
        if (signedIn) {
            openHome();
            return;
        }
        bind();
    }

    private void bind() {
        // Nexo pops in, then the form slides up
        mascot = findViewById(R.id.mascot);
        stage = findViewById(R.id.stage);
        com.nexora.app.core.Ui.roundClip(stage, com.nexora.app.core.Ui.dp(this, 32)); // keeps the water inside the glass
        com.nexora.app.ui.views.LiquidView water = findViewById(R.id.water);
        stage.setScaleX(0.5f);
        stage.setScaleY(0.5f);
        stage.setAlpha(0f);
        stage.forceHasOverlappingRendering(false); // cheaper fade on slow phones
        stage.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(700)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.6f)).start();
        // The logo rolls in next to the app name
        View logo = findViewById(R.id.logo);
        logo.setRotation(-120f);
        logo.setScaleX(0.4f);
        logo.setScaleY(0.4f);
        logo.animate().rotation(0f).scaleX(1f).scaleY(1f).setStartDelay(250).setDuration(650)
                .setInterpolator(new android.view.animation.OvershootInterpolator(2f)).start();
        // Short phones (or landscape): smaller stage so the form still fits
        android.content.res.Configuration cfg = getResources().getConfiguration();
        if (cfg.screenHeightDp < 640) {
            stage.getLayoutParams().height = com.nexora.app.core.Ui.dp(this, Math.max(170, cfg.screenHeightDp * 0.38f));
            stage.requestLayout();
        }

        View hint = findViewById(R.id.tapHint);
        com.nexora.app.core.Ui.wiggle(hint);
        mascot.setOnClickListener(v -> { water.splash(); hint.animate().cancel(); hint.animate().alpha(0f).setDuration(300).start(); });
        com.nexora.app.core.Ui.floaty(findViewById(R.id.chipQr), 7, 2600, 0);
        com.nexora.app.core.Ui.floaty(findViewById(R.id.chipBt), 7, 3100, 600);
        buildSwatches();

        View card = findViewById(R.id.card);
        card.setAlpha(0f);
        card.forceHasOverlappingRendering(false);
        card.setTranslationY(com.nexora.app.core.Ui.dp(this, 60));
        card.animate().alpha(1f).translationY(0f).setStartDelay(180).setDuration(620)
                .setInterpolator(com.nexora.app.core.Ui.smooth()).start();

        email = findViewById(R.id.email);
        password = findViewById(R.id.password);
        error = findViewById(R.id.error);
        button = findViewById(R.id.signIn);
        progress = findViewById(R.id.progress);
        button.setOnClickListener(v -> submit());
        findViewById(R.id.register).setOnClickListener(v -> startActivity(new Intent(this, RegisterActivity.class)));
        View setup = findViewById(R.id.setup);
        Api.get("auth/setup-status", d -> {
            if (!J.b(d.getAsJsonObject(), "done")) setup.setVisibility(View.VISIBLE);
        }, e -> {});
        setup.setOnClickListener(v -> new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("First-time setup")
                .setMessage("This creates the admin, demo faculty and students, BCA classes, subjects and timetable in your Firebase project. "
                        + "It needs internet and takes about a minute. Run it once only.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Set up", (d, w) -> runSetup(setup))
                .show());
        // Nexo follows the email as you type, and covers its eyes for the password
        email.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                mascot.lookAt(Math.min(1f, s.length() / 26f) * 2f - 1f);
            }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });
        email.setOnFocusChangeListener((v, focus) -> {
            if (focus) mascot.lookAt(Math.min(1f, email.length() / 26f) * 2f - 1f); else mascot.lookAway();
            shrinkStage();
        });
        password.setOnFocusChangeListener((v, focus) -> {
            mascot.setShy(focus);
            shrinkStage();
        });

        password.setOnEditorActionListener((v, id, e) -> {
            if (id == EditorInfo.IME_ACTION_DONE) { submit(); return true; }
            return false;
        });
    }

    /** Five jelly colours under Nexo. Tapping one recolours it with a happy wiggle and remembers the choice. */
    private void buildSwatches() {
        android.widget.LinearLayout row = findViewById(R.id.swatches);
        row.removeAllViews();
        int size = com.nexora.app.core.Ui.dp(this, 24), gap = com.nexora.app.core.Ui.dp(this, 5);
        int ink = com.nexora.app.core.Ui.attr(this, R.attr.nxText);
        for (int i = 0; i < com.nexora.app.ui.views.MascotView.COLORS.length; i++) {
            final int index = i;
            View dot = new View(this);
            boolean on = i == mascot.getColor();
            android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
            d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            d.setColor(com.nexora.app.ui.views.MascotView.COLORS[i][1]);
            d.setStroke(com.nexora.app.core.Ui.dp(this, on ? 3 : 2), on ? ink : 0xFFFFFFFF);
            dot.setBackground(d);
            dot.setContentDescription("Make Nexo " + com.nexora.app.ui.views.MascotView.COLOR_KEYS[i]);
            dot.setOnClickListener(v -> {
                mascot.setColor(index);
                com.nexora.app.core.Prefs.setMascotColor(index);
                buildSwatches();
                v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            });
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(size, size);
            lp.setMargins(gap, 0, gap, 0);
            row.addView(dot, lp);
            if (on) dot.animate().scaleX(1.2f).scaleY(1.2f).setDuration(420)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(4f)).start();
        }
    }

    /** While typing, the mascot steps back a little so the form has room (smooth, dynamic layout). */
    private void shrinkStage() {
        stage.post(() -> {
            boolean typing = email.hasFocus() || password.hasFocus();
            stage.animate().scaleX(typing ? 0.78f : 1f).scaleY(typing ? 0.78f : 1f)
                    .translationY(typing ? -com.nexora.app.core.Ui.dp(this, 24) : 0f)
                    .setDuration(380).setInterpolator(com.nexora.app.core.Ui.smooth()).start();
        });
    }

    private void runSetup(View setup) {
        busy(true);
        setup.setEnabled(false);
        Api.post("auth/setup", null, d -> {
            busy(false);
            setup.setVisibility(View.GONE);
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Setup complete")
                    .setMessage(J.str(d.getAsJsonObject(), "message")).setPositiveButton("OK", null).show();
        }, e -> {
            busy(false);
            setup.setEnabled(true);
            showError(e.message);
        });
    }

    private void submit() {
        String e = email.getText().toString().trim();
        String p = password.getText().toString();
        if (!e.contains("@") || p.isEmpty()) {
            showError("Enter your college email and password.");
            mascot.sad();
            return;
        }
        busy(true);
        Api.post("auth/login", J.obj("email", e, "password", p, "device_name", "nexora-android-" + Build.MODEL), data -> {
            JsonObject o = data.getAsJsonObject();
            Prefs.saveSession(J.str(o, "token"), J.o(o, "user"));
            mascot.setShy(false);
            mascot.celebrate();
            stage.postDelayed(this::openHome, 650);
        }, err -> {
            busy(false);
            showError(err.message);
            mascot.sad();
        });
    }

    private void busy(boolean b) {
        button.setEnabled(!b);
        progress.setVisibility(b ? View.VISIBLE : View.GONE);
        if (b) error.setVisibility(View.GONE);
    }

    private void showError(String m) {
        error.setText(m);
        error.setVisibility(View.VISIBLE);
    }

    private void openHome() {
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }
}

package com.nexora.app.ui;

import android.content.Intent;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Prefs;
import com.nexora.app.core.ThemeManager;
import com.nexora.app.core.Ui;

import java.util.Map;

/** Profile, appearance (3 styles), password, sign out. Shared by all roles. */
public class ProfileFragment extends PageFragment {
    @Override protected String overline() { return "NEXORA"; }
    @Override protected String title() { return "Profile"; }

    @Override
    protected void load() {
        Api.get("auth/me", data -> {
            if (!alive()) return;
            JsonObject u = J.o(data.getAsJsonObject(), "user");
            if (u != null) Prefs.saveUser(u);
            render(u);
            done();
        }, err -> {
            if (!alive()) return;
            render(Prefs.user());
            done();
        });
    }

    private void render(JsonObject u) {
        body.removeAllViews();
        if (u == null) return;
        var c = requireContext();

        // Identity tile: wide ink bento tile with initials, name, email and role
        LinearLayout id = com.nexora.app.core.Bento.box(c, com.nexora.app.core.Bento.INK);
        id.setPadding(Ui.dp(c, 20), Ui.dp(c, 20), Ui.dp(c, 20), Ui.dp(c, 22));
        TextView ini = new TextView(c);
        ini.setText(Ui.initials(J.str(u, "name")));
        ini.setGravity(android.view.Gravity.CENTER);
        ini.setTextSize(16);
        ini.setTypeface(com.nexora.app.core.Ui.font(ini.getContext(), true));
        ini.setTextColor(Ui.attr(c, R.attr.nxBentoOnInk));
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        ring.setStroke(Ui.dp(c, 1.5f), Ui.attr(c, R.attr.nxBentoInkMuted));
        ini.setBackground(ring);
        id.addView(ini, new LinearLayout.LayoutParams(Ui.dp(c, 48), Ui.dp(c, 48)));
        TextView nm = new TextView(c);
        nm.setText(J.str(u, "name"));
        nm.setTextSize(26);
        nm.setTypeface(com.nexora.app.core.Ui.font(nm.getContext(), false));
        nm.setTextColor(Ui.attr(c, R.attr.nxBentoOnInk));
        nm.setPadding(0, Ui.dp(c, 22), 0, 0);
        id.addView(nm);
        TextView em = new TextView(c);
        em.setText(J.str(u, "email"));
        em.setTextSize(13.5f);
        em.setTextColor(Ui.attr(c, R.attr.nxBentoInkMuted));
        id.addView(em);
        TextView rl = new TextView(c);
        rl.setText(J.str(u, "role").toUpperCase());
        rl.setTextSize(11);
        rl.setLetterSpacing(0.12f);
        rl.setTypeface(com.nexora.app.core.Ui.font(rl.getContext(), true));
        rl.setTextColor(Ui.attr(c, R.attr.nxBentoInkMuted));
        rl.setPadding(0, Ui.dp(c, 14), 0, 0);
        id.addView(rl);
        body.addView(com.nexora.app.core.Bento.row(c, id));

        JsonObject extra = J.has(u, "student") ? J.o(u, "student") : J.o(u, "faculty");
        if (extra != null) {
            body.addView(Ui.section(c, "Details"));
            LinearLayout card = Ui.card(c);
            for (Map.Entry<String, com.google.gson.JsonElement> e : extra.entrySet()) {
                if (e.getValue().isJsonNull()) continue;
                LinearLayout line = new LinearLayout(c);
                line.setPadding(0, Ui.dp(c, 5), 0, Ui.dp(c, 5));
                TextView k = Ui.text(c, Ui.cap(e.getKey().replace('_', ' ')), 14, R.attr.nxMuted, false);
                k.setMaxLines(1);
                line.addView(k, new LinearLayout.LayoutParams(-2, -2));
                TextView val = Ui.text(c, e.getValue().getAsString(), 14, R.attr.nxText, true);
                val.setGravity(android.view.Gravity.END);
                LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(0, -2, 1);
                vp.setMarginStart(Ui.dp(c, 16));
                line.addView(val, vp);
                card.addView(line);
            }
            body.addView(card);
        }

        body.addView(Ui.section(c, "Appearance"));
        body.addView(nexoCard(c));
        for (int i = 0; i < ThemeManager.KEYS.length; i++) {
            String key = ThemeManager.KEYS[i];
            boolean on = key.equals(Prefs.theme());
            View row = Ui.row(body, ThemeManager.LABELS[i], ThemeManager.NOTES[i],
                    on ? Ui.chip(c, "Active", Ui.attr(c, R.attr.nxSuccess)) : null, v -> {
                        Prefs.setTheme(key);
                        requireActivity().recreate();
                    });
            // Colour swatch instead of initials
            TextView sw = row.findViewById(R.id.avatar);
            sw.setText("");
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR, ThemeManager.SWATCH[i]);
            g.setCornerRadius(Ui.dp(c, 14));
            g.setStroke(Ui.dp(c, 1), Ui.attr(c, R.attr.nxLine));
            sw.setBackground(g);
            body.addView(row);
        }

        body.addView(Ui.section(c, "Account"));
        body.addView(Ui.button(c, "Change password", 0, v -> changePassword()));
        body.addView(Ui.button(c, "Sign out", 2, v -> Ui.confirm(c, "Sign out?", "You'll need your password to sign in again.", "Sign out", this::signOut)));
        // Footer: logo, app name and version
        LinearLayout foot = new LinearLayout(c);
        foot.setGravity(android.view.Gravity.CENTER);
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setPadding(0, Ui.dp(c, 26), 0, Ui.dp(c, 6));
        android.widget.ImageView logo = new android.widget.ImageView(c);
        logo.setImageResource(R.drawable.ic_logo);
        logo.setContentDescription(null);
        foot.addView(logo, new LinearLayout.LayoutParams(Ui.dp(c, 52), Ui.dp(c, 52)));
        TextView name = Ui.text(c, "NEXORA", 15, R.attr.nxText, true);
        name.setGravity(android.view.Gravity.CENTER);
        name.setPadding(0, Ui.dp(c, 8), 0, 0);
        foot.addView(name);
        String version = "";
        try { version = " · v" + c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception ignored) { }
        TextView server = Ui.text(c, "Smart attendance" + version + " · " + Api.baseUrl(), 11, R.attr.nxMuted, false);
        server.setGravity(android.view.Gravity.CENTER);
        foot.addView(server);
        body.addView(foot);
    }

    private void signOut() {
        Api.post("auth/logout", null, d -> finishSignOut(), e -> finishSignOut());
    }

    private void finishSignOut() {
        Prefs.clearSession();
        if (getActivity() == null) return;
        Intent i = new Intent(getActivity(), LoginActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
    }

    private void changePassword() {
        var c = requireContext();
        LinearLayout form = new LinearLayout(c);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(Ui.dp(c, 22), Ui.dp(c, 8), Ui.dp(c, 22), 0);
        EditText cur = pw(form, "Current password");
        EditText next = pw(form, "New password (8+ characters)");
        EditText confirm = pw(form, "Confirm new password");
        AlertDialog d = new MaterialAlertDialogBuilder(c).setTitle("Change password").setView(form)
                .setNegativeButton("Cancel", null).setPositiveButton("Update", null).create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (next.getText().length() < 8) { next.setError("Use at least 8 characters"); return; }
            if (!next.getText().toString().equals(confirm.getText().toString())) { confirm.setError("Passwords do not match"); return; }
            Api.post("auth/password", J.obj("current_password", cur.getText().toString(), "new_password", next.getText().toString(),
                    "new_password_confirmation", confirm.getText().toString()), ok -> {
                d.dismiss();
                Ui.toast(c, "Password updated.");
            }, err -> cur.setError(err.message));
        }));
        d.show();
    }

    private EditText pw(LinearLayout parent, String hint) {
        EditText e = new EditText(parent.getContext());
        e.setHint(hint);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        parent.addView(e);
        return e;
    }

    /** Card with a big Nexo and five fur colours to pick from. */
    private View nexoCard(android.content.Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(android.view.Gravity.CENTER_VERTICAL);
        card.setBackgroundResource(R.drawable.neu_card);
        int p = Ui.dp(c, 14);
        card.setPadding(p, p / 2, p, p / 2);
        com.nexora.app.ui.views.MascotView nexo = new com.nexora.app.ui.views.MascotView(c);
        nexo.setInteractive(false);
        card.addView(nexo, new LinearLayout.LayoutParams(Ui.dp(c, 96), Ui.dp(c, 92)));

        LinearLayout right = new LinearLayout(c);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(Ui.dp(c, 8), 0, 0, 0);
        right.addView(Ui.text(c, "Nexo's colour", 16, R.attr.nxText, true));
        right.addView(Ui.text(c, "Your attendance buddy. Tap a colour!", 12.5f, R.attr.nxMuted, false));
        LinearLayout dots = new LinearLayout(c);
        dots.setPadding(Ui.dp(c, 2), Ui.dp(c, 10), 0, Ui.dp(c, 6));
        dots.setClipChildren(false);
        dots.setClipToPadding(false);
        right.setClipChildren(false);
        card.setClipChildren(false);
        right.addView(dots);
        // On/off for the roaming pet
        TextView roam = Ui.text(c, "", 12.5f, R.attr.nxText, true);
        roam.setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 2));
        Runnable showRoam = () -> roam.setText(Prefs.petRoams() ? "🐾  Wanders when you're idle · On" : "🐾  Wanders when you're idle · Off");
        showRoam.run();
        roam.setOnClickListener(v -> {
            Prefs.setPetRoams(!Prefs.petRoams());
            showRoam.run();
            Ui.jelly(v);
        });
        right.addView(roam);
        card.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        fillDots(c, dots, nexo);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(c, 10);
        card.setLayoutParams(lp);
        return card;
    }

    private void fillDots(android.content.Context c, LinearLayout dots, com.nexora.app.ui.views.MascotView nexo) {
        dots.removeAllViews();
        int size = Ui.dp(c, 24), gap = Ui.dp(c, 3);
        for (int i = 0; i < com.nexora.app.ui.views.MascotView.COLORS.length; i++) {
            final int index = i;
            boolean on = i == nexo.getColor();
            View dot = new View(c);
            android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
            d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            d.setColor(com.nexora.app.ui.views.MascotView.COLORS[i][1]);
            d.setStroke(Ui.dp(c, on ? 3 : 1), on ? Ui.attr(c, R.attr.nxText) : Ui.attr(c, R.attr.nxLine));
            dot.setBackground(d);
            dot.setContentDescription("Make Nexo " + com.nexora.app.ui.views.MascotView.COLOR_KEYS[i]);
            dot.setOnClickListener(v -> {
                nexo.setColor(index);
                Prefs.setMascotColor(index);
                fillDots(c, dots, nexo);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMargins(gap, 0, gap, 0);
            dots.addView(dot, lp);
            if (on) dot.animate().scaleX(1.18f).scaleY(1.18f).setDuration(400)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(4f)).start();
        }
    }
}

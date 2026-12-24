package com.nexora.app.ui.student;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.Bento;
import com.nexora.app.core.J;
import com.nexora.app.core.Prefs;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.PageFragment;
import com.nexora.app.ui.views.DialView;

public class StudentHomeFragment extends PageFragment {
    private boolean opened;

    /** Coming back to the app shows the latest names and percentages without pulling to refresh. */
    @Override
    public void onResume() {
        super.onResume();
        if (opened) load();
        opened = true;
    }

    @Override protected String overline() { return Ui.greeting(); }

    @Override protected String title() {
        String n = J.str(Prefs.user(), "name");
        return n.contains(" ") ? n.substring(0, n.indexOf(' ')) : n;
    }

    @Override
    protected void load() {
        Api.get("student/dashboard", d -> {
            if (!alive()) return;
            render(d.getAsJsonObject());
            done();
        }, this::showError);
    }

    private void render(JsonObject d) {
        Context c = requireContext();
        body.removeAllViews();
        JsonObject s = J.o(d, "summary");
        double threshold = J.d(s, "threshold") == null ? 75 : J.d(s, "threshold");

        // Bento grid: dial (big square) + attended / held stacked beside it
        LinearLayout dialBox = Bento.box(c, Bento.PLAIN);
        dialBox.setGravity(Gravity.CENTER);
        DialView dial = new DialView(c);
        dial.set(J.d(s, "overall"), threshold, "OVERALL");
        int ds = Bento.unit(c) - Ui.dp(c, 36);
        dialBox.addView(dial, new LinearLayout.LayoutParams(ds, ds));
        body.addView(Bento.feature(c, dialBox,
                Bento.tile(c, Bento.INK, R.drawable.ic_check, J.str(s, "attended"), "Attended", null),
                Bento.tile(c, Bento.SKY, R.drawable.ic_history, J.str(s, "held"), "Lectures held", null)));
        body.addView(Bento.row(c,
                Bento.tile(c, Bento.BRAND, R.drawable.ic_scan, "Scan", "Mark attendance · keep " + Math.round(threshold) + "%", v -> goTab(R.id.nav_2))));

        body.addView(Ui.section(c, "Subjects"));
        var subjects = J.list(s, "subjects");
        if (subjects.isEmpty()) body.addView(Ui.empty(c, "No subjects are assigned to your class yet."));
        for (JsonObject sub : subjects) {
            Double pct = J.d(sub, "percentage");
            boolean low = J.b(sub, "shortage");
            String pctText = pct == null ? "—" : String.format("%.1f%%", pct);
            // Green when safe, amber when close to the limit, red when short
            int pillColor = low ? Ui.attr(c, R.attr.nxDanger)
                    : pct != null && pct < threshold + 5 ? Ui.attr(c, R.attr.nxWarning) : Ui.attr(c, R.attr.nxSuccess);
            View row = Ui.row(body, J.str(sub, "subject_name"), J.str(sub, "subject_code") + " · " + J.str(sub, "faculty"),
                    Ui.chip(c, pctText, pillColor), null);
            LinearLayout extra = Ui.extra(row);
            extra.addView(bar(c, pct == null ? 0 : pct, threshold, low));
            String note = J.str(sub, "attended") + " of " + J.str(sub, "held") + " lectures"
                    + (low ? " · attend the next " + J.str(sub, "classes_needed") + " to recover" : "");
            extra.addView(Ui.text(c, note, 12.5f, low ? R.attr.nxDanger : R.attr.nxMuted, false));
            body.addView(row);
        }
    }

    /** Sunken progress track with the required-% marker. */
    private View bar(Context c, double pct, double threshold, boolean low) {
        FrameLayout track = new FrameLayout(c);
        track.setBackgroundResource(R.drawable.neu_inset);
        track.setPadding(Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3));
        LinearLayout.LayoutParams tl = Ui.lp(c, 0, 12, 0, 8);
        tl.height = Ui.dp(c, 12);
        track.setLayoutParams(tl);
        track.post(() -> {
            int w = track.getWidth() - Ui.dp(c, 6);
            View fill = new View(c);
            GradientDrawable g = low
                    ? new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                            new int[]{Ui.attr(c, R.attr.nxDanger), Ui.attr(c, R.attr.nxDanger)})
                    : new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                            new int[]{Ui.attr(c, R.attr.nxBrand), Ui.attr(c, R.attr.nxBrand)});
            g.setCornerRadius(Ui.dp(c, 6));
            fill.setBackground(g);
            track.addView(fill, new FrameLayout.LayoutParams((int) (w * Math.min(1, pct / 100)), -1));
            // Bar grows from the left
            fill.setPivotX(0f);
            fill.setScaleX(0f);
            fill.animate().scaleX(1f).setStartDelay(250).setDuration(900).setInterpolator(new android.view.animation.OvershootInterpolator(1.5f)).start();
            View mark = new View(c);
            mark.setBackgroundColor(Ui.attr(c, R.attr.nxMuted));
            FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(Ui.dp(c, 2), -1);
            ml.leftMargin = (int) (w * threshold / 100);
            track.addView(mark, ml);
        });
        return track;
    }
}

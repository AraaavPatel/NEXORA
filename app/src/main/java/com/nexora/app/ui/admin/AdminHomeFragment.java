package com.nexora.app.ui.admin;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.Bento;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.PageFragment;
import com.nexora.app.ui.views.BarChartView;
import com.nexora.app.ui.views.DialView;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;

public class AdminHomeFragment extends PageFragment {
    @Override protected String overline() { return Ui.greeting(); }
    @Override protected String title() { return "Campus overview"; }

    @Override
    protected void load() {
        Api.get("admin/dashboard", d -> {
            if (!alive()) return;
            render(d.getAsJsonObject());
            done();
        }, this::showError);
    }

    private void render(JsonObject d) {
        Context c = requireContext();
        body.removeAllViews();
        JsonObject counts = J.o(d, "counts");
        JsonObject net = J.o(d, "network");
        double threshold = 75;
        try { threshold = Double.parseDouble(J.str(J.o(d, "settings"), "attendance_shortage_threshold")); } catch (Exception ignored) {}

        int pendingRegs = J.i(counts, "pending_registrations");
        if (pendingRegs > 0) {
            body.addView(Ui.row(body, pendingRegs + " registration" + (pendingRegs == 1 ? "" : "s") + " waiting", "Tap to approve or reject",
                    Ui.chip(c, String.valueOf(pendingRegs), Ui.attr(c, R.attr.nxDanger)),
                    v -> startActivity(new android.content.Intent(c, RegistrationsActivity.class))));
        }
        if (net != null && "offline".equals(J.str(net, "driver"))) {
            body.addView(Ui.row(body, "Offline mode", "All data is stored on this phone. College Wi-Fi checks need the server version.",
                    Ui.chip(c, "i", Ui.attr(c, R.attr.nxMuted)), null));
        }

        // Bento grid: average dial (big square) + sessions today / live now
        LinearLayout dialBox = Bento.box(c, Bento.PLAIN);
        dialBox.setGravity(Gravity.CENTER);
        DialView dial = new DialView(c);
        dial.set(J.d(d, "average_attendance"), threshold, "AVERAGE");
        int ds = Bento.unit(c) - Ui.dp(c, 36);
        dialBox.addView(dial, new LinearLayout.LayoutParams(ds, ds));
        body.addView(Bento.feature(c, dialBox,
                Bento.tile(c, Bento.INK, R.drawable.ic_play, String.valueOf(J.i(counts, "sessions_today")), "Sessions today", null),
                Bento.tile(c, Bento.SKY, R.drawable.ic_refresh, String.valueOf(J.i(counts, "open_sessions")), "Live now", null)));
        body.addView(Bento.row(c,
                Bento.tile(c, Bento.PLAIN, R.drawable.ic_group, String.valueOf(J.i(counts, "students")), "Students", v -> goTab(R.id.nav_2)),
                Bento.tile(c, Bento.PLAIN, R.drawable.ic_person, String.valueOf(J.i(counts, "faculty")), "Faculty", v -> goTab(R.id.nav_2))));
        int flags = J.i(counts, "pending_flags");
        if (flags > 0) {
            body.addView(Bento.row(c, Bento.tile(c, Bento.ACCENT, R.drawable.ic_flag, String.valueOf(flags), "Flags pending review", null)));
        }

        body.addView(Ui.section(c, "Attendance, last 7 days"));
        List<JsonObject> trend = J.list(d, "trend");
        Double[] values = new Double[trend.size()];
        String[] labels = new String[trend.size()];
        for (int n = 0; n < trend.size(); n++) {
            values[n] = J.d(trend.get(n), "percentage");
            labels[n] = LocalDate.parse(J.str(trend.get(n), "date")).getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.getDefault());
        }
        LinearLayout chartCard = Ui.card(c);
        BarChartView chart = new BarChartView(c);
        chart.set(values, labels, threshold);
        chartCard.addView(chart, new LinearLayout.LayoutParams(-1, Ui.dp(c, 170)));
        body.addView(chartCard);
    }

    private void line(LinearLayout parent, String label, int value, boolean warn) {
        Context c = parent.getContext();
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(0, Ui.dp(c, 5), 0, Ui.dp(c, 5));
        l.addView(Ui.text(c, label, 13, R.attr.nxMuted, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView v = Ui.text(c, String.valueOf(value), 17, warn ? R.attr.nxDanger : R.attr.nxText, true);
        l.addView(v);
        parent.addView(l);
    }
}

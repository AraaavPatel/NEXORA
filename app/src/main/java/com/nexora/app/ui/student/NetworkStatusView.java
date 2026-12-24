package com.nexora.app.ui.student;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;

/** Shows whether the server sees this phone on the approved college network.
 *  The server makes the decision; the app only displays it. */
public class NetworkStatusView extends LinearLayout {
    private final View dot;
    private final TextView title, message;

    public NetworkStatusView(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundResource(R.drawable.neu_card);
        setPadding(Ui.dp(c, 18), Ui.dp(c, 14), Ui.dp(c, 16), Ui.dp(c, 16));
        setLayoutParams(Ui.lp(c, 0, 0, 0, 12));

        dot = new View(c);
        addView(dot, new LayoutParams(Ui.dp(c, 14), Ui.dp(c, 14)));
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(VERTICAL);
        texts.setPadding(Ui.dp(c, 14), 0, Ui.dp(c, 8), 0);
        title = Ui.text(c, "Checking college network…", 15, R.attr.nxText, true);
        message = Ui.text(c, "", 12.5f, R.attr.nxMuted, false);
        texts.addView(title);
        texts.addView(message);
        addView(texts, new LayoutParams(0, -2, 1));
        ImageButton refresh = new ImageButton(c);
        refresh.setImageResource(R.drawable.ic_refresh);
        refresh.setBackgroundResource(R.drawable.neu_knob);
        refresh.setContentDescription("Check again");
        refresh.setOnClickListener(v -> check());
        addView(refresh, new LayoutParams(Ui.dp(c, 42), Ui.dp(c, 42)));
        setDot(Ui.attr(c, R.attr.nxMuted));
        check();
    }

    private void setDot(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        dot.setBackground(g);
    }

    public void check() {
        Context c = getContext();
        String ble = com.nexora.app.ble.BleSupport.problem(c);
        if (ble != null) {
            title.setText("Bluetooth not ready");
            message.setText(ble);
            setDot(Ui.attr(c, R.attr.nxDanger));
            return;
        }
        if (true) {
            title.setText("Ready to scan");
            message.setText("Bluetooth and Location are on. Stand near your faculty when you scan.");
            setDot(Ui.attr(c, R.attr.nxSuccess));
            return;
        }
        title.setText("Checking college network…");
        Api.get("student/network-status", d -> {
            JsonObject o = d.getAsJsonObject();
            boolean ok = J.b(o, "verified"), sim = J.b(o, "simulated");
            title.setText("offline".equals(J.str(o, "driver")) ? "Offline mode"
                    : ok ? (sim ? "Network check simulated" : "College network verified") : "Not on college network");
            message.setText(J.str(o, "message"));
            setDot(Ui.attr(c, ok ? (sim ? R.attr.nxWarning : R.attr.nxSuccess) : R.attr.nxDanger));
        }, e -> {
            title.setText("Network status unavailable");
            message.setText(e.message);
            setDot(Ui.attr(c, R.attr.nxDanger));
        });
    }
}

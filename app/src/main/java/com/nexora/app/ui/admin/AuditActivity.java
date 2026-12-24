package com.nexora.app.ui.admin;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.BaseActivity;

public class AuditActivity extends BaseActivity {
    private int page = 1, lastPage = 1;
    private LinearLayout items;
    private SwipeRefreshLayout swipe;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_list);
        ((TextView) findViewById(R.id.listTitle)).setText("Audit log");
        findViewById(R.id.add).setVisibility(View.GONE);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        items = findViewById(R.id.items);
        Ui.animateChildren(items);
        swipe = findViewById(R.id.swipe);
        swipe.setOnRefreshListener(() -> { page = 1; items.removeAllViews(); fetch(); });
        swipe.setRefreshing(true);
        fetch();
    }

    private void fetch() {
        Api.get("admin/audit-logs", Api.q("page", String.valueOf(page)), d -> {
            JsonObject o = d.getAsJsonObject();
            lastPage = J.i(J.o(o, "meta"), "last_page");
            View more = items.findViewWithTag("more");
            if (more != null) items.removeView(more);
            for (JsonObject l : J.list(o, "data")) {
                String who = J.strOr(l, "user", "System") + (J.has(l, "role") ? " (" + J.str(l, "role") + ")" : "");
                String sub = who + (J.has(l, "entity") ? " · " + J.str(l, "entity") : "") + " · " + J.str(l, "ip")
                        + "\n" + Ui.fmt(J.str(l, "created_at"));
                View row = Ui.row(items, J.str(l, "action"), sub, null, null);
                if (J.has(l, "meta")) {
                    TextView meta = Ui.text(this, l.get("meta").toString(), 11.5f, R.attr.nxText, false);
                    meta.setTypeface(android.graphics.Typeface.MONOSPACE);
                    meta.setMaxLines(4);
                    meta.setPadding(0, Ui.dp(this, 8), 0, 0);
                    Ui.extra(row).addView(meta);
                }
                items.addView(row);
            }
            if (page < lastPage) {
                View btn = Ui.button(this, "Load more", 0, v -> { page++; swipe.setRefreshing(true); fetch(); });
                btn.setTag("more");
                items.addView(btn);
            }
            swipe.setRefreshing(false);
        }, e -> {
            swipe.setRefreshing(false);
            Ui.toast(this, e.message);
        });
    }
}

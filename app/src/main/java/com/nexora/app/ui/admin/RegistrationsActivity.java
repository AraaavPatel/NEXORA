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
import com.nexora.app.ui.faculty.ReviewFragment;

/** Admin approves or rejects self-registered students and faculty. */
public class RegistrationsActivity extends BaseActivity {
    private LinearLayout items;
    private SwipeRefreshLayout swipe;
    private boolean pendingOnly = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_list);
        ((TextView) findViewById(R.id.listTitle)).setText("Registration requests");
        findViewById(R.id.add).setVisibility(View.GONE);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        swipe = findViewById(R.id.swipe);
        swipe.setOnRefreshListener(this::load);
        LinearLayout outer = findViewById(R.id.items);
        Ui.animateChildren(outer);
        outer.addView(ReviewFragment.toggle(this, new String[]{"Pending", "All"}, 0, i -> { pendingOnly = i == 0; reload(); }));
        items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        items.setPadding(0, Ui.dp(this, 10), 0, 0);
        outer.addView(items);
        reload();
    }

    private void reload() {
        swipe.setRefreshing(true);
        load();
    }

    private void load() {
        Api.get("admin/registrations", Api.q("status", pendingOnly ? "pending" : "all"), d -> {
            items.removeAllViews();
            var list = J.list(d);
            if (list.isEmpty()) items.addView(Ui.empty(this, pendingOnly ? "No registrations waiting for approval." : "No registrations yet."));
            for (JsonObject u : list) items.addView(card(u));
            swipe.setRefreshing(false);
        }, e -> {
            swipe.setRefreshing(false);
            Ui.toast(this, e.message);
        });
    }

    private View card(JsonObject u) {
        String approval = J.str(u, "approval");
        JsonObject s = J.o(u, "student"), f = J.o(u, "faculty");
        String details = Ui.cap(J.str(u, "role")) + " · " + J.str(u, "email")
                + (s != null ? "\n" + J.str(s, "enrollment_no") + " · " + J.str(s, "class") + (J.has(s, "roll_no") ? " · Roll " + J.str(s, "roll_no") : "") : "")
                + (f != null ? "\n" + J.str(f, "employee_code") + " · " + J.str(f, "department") + (J.has(f, "designation") ? " · " + J.str(f, "designation") : "") : "")
                + (J.has(u, "phone") ? "\n" + J.str(u, "phone") : "")
                + (J.has(u, "registered_at") ? "\nRegistered " + Ui.fmt(J.str(u, "registered_at")) : "");
        View row = Ui.row(items, J.str(u, "name"), details, Ui.statusChip(this, "pending".equals(approval) ? "pending" : approval), null);
        LinearLayout extra = Ui.extra(row);
        if (J.has(u, "approval_note")) {
            extra.addView(Ui.text(this, "Note: " + J.str(u, "approval_note"), 13, R.attr.nxMuted, false));
        }
        if ("pending".equals(approval)) {
            String id = J.str(u, "id");
            extra.addView(Ui.button(this, "Approve", 1, v ->
                    Api.post("admin/registrations/" + id + "/approve", null, ok -> {
                        Ui.toast(this, J.str(ok.getAsJsonObject(), "message"));
                        reload();
                    }, e -> Ui.toast(this, e.message))));
            extra.addView(Ui.button(this, "Reject", 2, v ->
                    Ui.askText(this, "Reject registration", "Reason (the person sees this when signing in)", 3, note ->
                            Api.post("admin/registrations/" + id + "/reject", J.obj("note", note), ok -> {
                                Ui.toast(this, J.str(ok.getAsJsonObject(), "message"));
                                reload();
                            }, e -> Ui.toast(this, e.message)))));
        }
        return row;
    }
}

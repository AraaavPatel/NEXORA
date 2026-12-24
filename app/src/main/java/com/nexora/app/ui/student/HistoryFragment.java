package com.nexora.app.ui.student;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.PageFragment;

public class HistoryFragment extends PageFragment {
    private int page = 1, lastPage = 1;

    @Override protected String overline() { return "Attendance"; }
    @Override protected String title() { return "History"; }

    @Override
    protected void load() {
        page = 1;
        body.removeAllViews();
        fetch();
    }

    private void fetch() {
        Api.get("student/history", Api.q("page", String.valueOf(page)), d -> {
            if (!alive()) return;
            JsonObject o = d.getAsJsonObject();
            lastPage = J.i(J.o(o, "meta"), "last_page");
            render(o);
            done();
        }, this::showError);
    }

    private void render(JsonObject o) {
        Context c = requireContext();
        View oldMore = body.findViewWithTag("more");
        if (oldMore != null) body.removeView(oldMore);
        var items = J.list(o, "data");
        if (items.isEmpty() && page == 1) body.addView(Ui.empty(c, "No lectures yet."));
        for (JsonObject s : items) {
            String status = J.str(s, "status");
            View row = Ui.row(body, J.str(s, "subject"),
                    J.str(s, "subject_code") + " · " + Ui.fmt(J.str(s, "date"), "EEE, d MMM · h:mm a"), Ui.statusChip(c, status), null);
            LinearLayout extra = Ui.extra(row);
            JsonObject corr = J.o(s, "correction");
            if (corr != null) {
                LinearLayout line = new LinearLayout(c);
                line.setPadding(0, Ui.dp(c, 10), 0, 0);
                line.addView(Ui.text(c, "Correction: ", 12.5f, R.attr.nxMuted, false));
                line.addView(Ui.statusChip(c, J.str(corr, "status")));
                extra.addView(line);
            } else if ("absent".equals(status) && "closed".equals(J.str(s, "session_status"))) {
                extra.addView(Ui.button(c, "Request correction", 0, v -> request(J.str(s, "session_id"))));
            }
            body.addView(row);
        }
        if (page < lastPage) {
            View more = Ui.button(c, "Load more", 0, v -> {
                page++;
                swipe.setRefreshing(true);
                fetch();
            });
            more.setTag("more");
            body.addView(more);
        }
    }

    private void request(String sessionId) {
        Ui.askText(requireActivity(), "Request correction", "Why should this be corrected?", 10, reason ->
                Api.post("student/corrections", J.obj("session_id", sessionId, "reason", reason), d -> {
                    if (!alive()) return;
                    Ui.toast(requireContext(), "Request sent to your faculty.");
                    swipe.setRefreshing(true);
                    load();
                }, e -> { if (alive()) Ui.toast(requireContext(), e.message); }));
    }
}

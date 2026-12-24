package com.nexora.app.ui.student;

import android.content.Context;
import android.view.View;
import android.widget.TextView;

import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.PageFragment;

public class CorrectionsFragment extends PageFragment {
    @Override protected String overline() { return "Attendance"; }
    @Override protected String title() { return "Correction requests"; }

    @Override
    protected void load() {
        Api.get("student/corrections", d -> {
            if (!alive()) return;
            Context c = requireContext();
            body.removeAllViews();
            TextView hint = Ui.text(c, "To request a correction, open History and tap \"Request correction\" on a lecture marked absent.", 13.5f, R.attr.nxMuted, false);
            hint.setPadding(0, 0, 0, Ui.dp(c, 14));
            body.addView(hint);
            var items = J.list(d);
            if (items.isEmpty()) body.addView(Ui.empty(c, "No requests yet."));
            for (JsonObject r : items) {
                View row = Ui.row(body, J.str(r, "subject"), Ui.fmt(J.str(r, "date"), "EEE, d MMM yyyy"), Ui.statusChip(c, J.str(r, "status")), null);
                TextView reason = Ui.text(c, J.str(r, "reason"), 14, R.attr.nxText, false);
                reason.setPadding(0, Ui.dp(c, 10), 0, 0);
                Ui.extra(row).addView(reason);
                if (J.has(r, "decision_note")) {
                    TextView note = Ui.text(c, "Faculty: " + J.str(r, "decision_note"), 13, R.attr.nxText, false);
                    note.setBackgroundResource(R.drawable.neu_inset);
                    int p = Ui.dp(c, 12);
                    note.setPadding(p, p, p, p);
                    note.setLayoutParams(Ui.lp(c, 0, 10, 0, 0));
                    Ui.extra(row).addView(note);
                }
                body.addView(row);
            }
            done();
        }, this::showError);
    }
}

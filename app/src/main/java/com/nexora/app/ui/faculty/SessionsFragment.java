package com.nexora.app.ui.faculty;

import android.content.Context;
import android.content.Intent;

import com.google.gson.JsonObject;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.PageFragment;

public class SessionsFragment extends PageFragment {
    @Override protected String overline() { return "Attendance"; }
    @Override protected String title() { return "Sessions"; }

    @Override
    public void onResume() {
        super.onResume();
        if (body != null && body.getChildCount() > 0) load();
    }

    @Override
    protected void load() {
        Api.get("faculty/sessions", d -> {
            if (!alive()) return;
            Context c = requireContext();
            body.removeAllViews();
            var items = J.list(d.getAsJsonObject(), "data");
            if (items.isEmpty()) body.addView(Ui.empty(c, "No sessions yet. Start one from Today."));
            for (JsonObject s : items) {
                body.addView(Ui.row(body, J.str(s, "subject_name"),
                        J.str(s, "class") + " · " + Ui.fmt(J.str(s, "started_at"), "EEE, d MMM · h:mm a")
                                + "\n" + J.str(s, "records_count") + " marked · QR every " + J.str(s, "interval_seconds") + "s",
                        Ui.statusChip(c, J.str(s, "status")), v -> {
                            Intent i = new Intent(c, LiveSessionActivity.class);
                            i.putExtra(LiveSessionActivity.EXTRA_ID, J.str(s, "id"));
                            startActivity(i);
                        }));
            }
            done();
        }, this::showError);
    }
}

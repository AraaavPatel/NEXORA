package com.nexora.app.ui.faculty;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.LinearLayout;

import androidx.core.content.FileProvider;

import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.Bento;
import com.nexora.app.core.J;
import com.nexora.app.core.Prefs;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.PageFragment;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class FacultyHomeFragment extends PageFragment {
    @Override protected String overline() { return Ui.greeting(); }
    @Override protected String title() { return J.str(Prefs.user(), "name"); }

    @Override
    public void onResume() {
        super.onResume();
        if (body != null && body.getChildCount() > 0) load();
    }

    @Override
    protected void load() {
        Api.get("faculty/dashboard", d -> {
            if (!alive()) return;
            render(d.getAsJsonObject());
            done();
        }, this::showError);
    }

    private void render(JsonObject d) {
        Context c = requireContext();
        body.removeAllViews();
        List<JsonObject> allocations = J.list(d, "allocations");
        JsonObject limits = J.o(d, "qr_limits");

        JsonObject open = J.o(d, "open_session");
        if (open != null) {
            View row = Ui.row(body, "● An attendance session is open", "Tap to show the live QR again",
                    Ui.chip(c, "LIVE", Ui.attr(c, R.attr.nxSuccess)), v -> openLive(J.str(open, "id")));
            body.addView(row);
        }

        int flags = J.i(d, "pending_flags");
        int corrections = J.i(d, "pending_corrections");
        List<JsonObject> today = J.list(d, "today");

        // Bento grid: big "Start" tile + flags / corrections stacked beside it
        View.OnClickListener start = allocations.isEmpty() ? null
                : v -> StartSessionSheet.show(requireActivity(), allocations, limits, null, null, null, this::openLive);
        body.addView(Bento.feature(c,
                Bento.tile(c, Bento.INK, R.drawable.ic_play, "Start", "Take attendance", start),
                Bento.tile(c, Bento.PLAIN, R.drawable.ic_flag, String.valueOf(flags), "Flags to review",
                        flags > 0 ? Ui.attr(c, R.attr.nxDanger) : 0, flags > 0 ? v -> goTab(R.id.nav_3) : null),
                Bento.tile(c, Bento.SKY, R.drawable.ic_edit, String.valueOf(corrections), "Corrections",
                        corrections > 0 ? v -> goTab(R.id.nav_3) : null)));

        body.addView(Ui.section(c, "Today's lectures"));
        if (today.isEmpty()) body.addView(Ui.empty(c, "No lectures in your timetable today."));
        for (JsonObject t : today) {
            body.addView(Ui.row(body, J.str(t, "subject_name"),
                    J.str(t, "start_time") + "–" + J.str(t, "end_time") + " · " + J.str(t, "class") + " · " + J.strOr(t, "room", "No room"),
                    Ui.chip(c, "▶ Start", Ui.attr(c, R.attr.nxText)),
                    v -> StartSessionSheet.show(requireActivity(), allocations, limits, J.str(t, "allocation_id"), J.str(t, "timetable_id"),
                            J.has(t, "room") ? J.str(t, "room") : null, this::openLive)));
        }

        body.addView(Ui.section(c, "Assigned subjects"));
        for (JsonObject a : allocations) {
            StringBuilder slots = new StringBuilder();
            for (JsonObject t : J.list(a, "timetable")) {
                if (slots.length() > 0) slots.append("  ·  ");
                slots.append(Ui.WEEKDAYS[J.i(t, "day_of_week")]).append(' ').append(J.str(t, "start_time"));
            }
            // Clean row: one line of details and a small CSV chip to export
            android.widget.TextView csv = Ui.chip(c, "CSV", Ui.attr(c, R.attr.nxText));
            csv.setOnClickListener(v -> export(a));
            View row = Ui.row(body, J.str(a, "subject_name"),
                    J.str(a, "class") + " · " + J.str(a, "students") + " students" + (slots.length() > 0 ? " · " + slots : ""),
                    csv, null);
            body.addView(row);
        }
    }

    private void openLive(String sessionId) {
        Intent i = new Intent(requireContext(), LiveSessionActivity.class);
        i.putExtra(LiveSessionActivity.EXTRA_ID, sessionId);
        startActivity(i);
    }

    private void export(JsonObject a) {
        Context c = requireContext();
        Ui.toast(c, "Preparing report…");
        Api.text("faculty/allocations/" + J.str(a, "id") + "/report", csv -> {
            try {
                File dir = new File(c.getCacheDir(), "reports");
                if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("No storage");
                File f = new File(dir, "NEXORA_" + J.str(a, "subject_code") + "_" + System.currentTimeMillis() + ".csv");
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(csv.getBytes(StandardCharsets.UTF_8));
                }
                Uri uri = FileProvider.getUriForFile(c, c.getPackageName() + ".files", f);
                Intent share = new Intent(Intent.ACTION_SEND).setType("text/csv")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .putExtra(Intent.EXTRA_SUBJECT, "Attendance report: " + J.str(a, "subject_name"))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(share, "Share report"));
            } catch (Exception e) {
                Ui.toast(c, "Could not save the report: " + e.getMessage());
            }
        }, e -> Ui.toast(c, e.message));
    }
}

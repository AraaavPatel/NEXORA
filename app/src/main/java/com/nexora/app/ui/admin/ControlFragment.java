package com.nexora.app.ui.admin;

import android.content.Context;
import android.content.Intent;

import com.nexora.app.core.Ui;
import com.nexora.app.ui.PageFragment;

public class ControlFragment extends PageFragment {
    @Override protected String overline() { return "Administrator"; }
    @Override protected String title() { return "Control"; }

    @Override
    protected void load() {
        Context c = requireContext();
        body.removeAllViews();
        body.addView(Ui.row(body, "Registration requests", "Approve or reject new students and faculty", null, v ->
                startActivity(new Intent(c, RegistrationsActivity.class))));
        body.addView(Ui.row(body, "Attendance rules", "QR interval limits, shortage %, network policy", null, v ->
                startActivity(new Intent(c, RulesActivity.class))));
        body.addView(Ui.row(body, "Audit log", "Every sign-in, change and correction", null, v ->
                startActivity(new Intent(c, AuditActivity.class))));
        body.addView(Ui.section(c, "Demo"));
        body.addView(Ui.row(body, "Load more demo data", "More faculty, students, subjects and 3 weeks of past lectures", null, v -> confirmDemo()));
        done();
    }

    /** Adds the demo college (runs once). Takes a little while because it writes over a thousand records. */
    private void confirmDemo() {
        Context c = requireContext();
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(c)
                .setTitle("Load more demo data?")
                .setMessage("Adds 3 faculty, 30 students, 6 subjects per class with a weekly timetable, and 3 weeks of past lectures "
                        + "with attendance, plus a few flags and correction requests to review.\n\nThe new people are profiles only "
                        + "(they can't sign in). This can only be done once.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Load", (d, w) -> {
                    androidx.appcompat.app.AlertDialog wait = new com.google.android.material.dialog.MaterialAlertDialogBuilder(c)
                            .setTitle("Adding demo data…")
                            .setMessage("This can take up to a minute. Keep the app open and stay online.")
                            .setCancelable(false).show();
                    com.nexora.app.core.Api.post("admin/demo-data", new com.google.gson.JsonObject(), data -> {
                        wait.dismiss();
                        new com.google.android.material.dialog.MaterialAlertDialogBuilder(c).setTitle("Done")
                                .setMessage(com.nexora.app.core.J.str(data.getAsJsonObject(), "message"))
                                .setPositiveButton("OK", null).show();
                    }, e -> {
                        wait.dismiss();
                        Ui.toast(c, e.message);
                    });
                }).show();
    }
}

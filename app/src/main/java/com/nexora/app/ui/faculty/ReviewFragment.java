package com.nexora.app.ui.faculty;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.PageFragment;

/** Flagged scans (network not verified) and student correction requests. */
public class ReviewFragment extends PageFragment {
    private boolean flags = true;
    private boolean pendingOnly = true;
    private LinearLayout list;

    @Override protected String overline() { return "Attendance"; }
    @Override protected String title() { return "Review"; }

    /** Coming back to this page picks up renamed students and new requests. */
    @Override
    public void onResume() {
        super.onResume();
        if (list != null && list.getChildCount() > 0) load();
    }

    @Override
    protected void load() {
        Context c = requireContext();
        if (list == null) {
            body.addView(toggle(c, new String[]{"Flagged", "Corrections"}, flags ? 0 : 1, i -> { flags = i == 0; refresh(); }));
            body.addView(toggle(c, new String[]{"Pending", "All"}, pendingOnly ? 0 : 1, i -> { pendingOnly = i == 0; refresh(); }));
            list = new LinearLayout(c);
            list.setOrientation(LinearLayout.VERTICAL);
            list.setPadding(0, Ui.dp(c, 10), 0, 0);
            body.addView(list);
        }
        String path = flags ? "faculty/flags" : "faculty/corrections";
        Api.get(path, Api.q("status", pendingOnly ? "pending" : "all"), d -> {
            if (!alive()) return;
            list.removeAllViews();
            var items = J.list(d);
            if (items.isEmpty()) list.addView(Ui.empty(c, "Nothing to review."));
            for (JsonObject it : items) list.addView(item(c, it));
            done();
        }, this::showError);
    }

    private void refresh() {
        swipe.setRefreshing(true);
        load();
    }

    private View item(Context c, JsonObject it) {
        View row = Ui.row(list, J.str(it, "student"),
                J.str(it, "enrollment_no") + " · " + J.str(it, "subject") + "\n" + Ui.fmt(J.str(it, "date"), "EEE, d MMM · h:mm a"),
                Ui.statusChip(c, J.str(it, "status")), null);
        LinearLayout extra = Ui.extra(row);
        TextView reason = Ui.text(c, J.str(it, "reason"), 14, R.attr.nxText, false);
        reason.setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 4));
        extra.addView(reason);
        if ("pending".equals(J.str(it, "status"))) {
            String id = J.str(it, "id");
            extra.addView(Ui.button(c, flags ? "Keep present" : "Approve", 1, v -> decide(id, flags ? "accepted" : "approved")));
            extra.addView(Ui.button(c, flags ? "Mark absent" : "Reject", 2, v -> decide(id, "rejected")));
        }
        return row;
    }

    private void decide(String id, String decision) {
        String path = (flags ? "faculty/flags/" : "faculty/corrections/") + id + "/review";
        Ui.askText(requireActivity(), "rejected".equals(decision) ? "Reject" : "Approve", "Note for the record", 3, note ->
                Api.post(path, J.obj("decision", decision, "note", note), d -> {
                    if (!alive()) return;
                    Ui.toast(requireContext(), J.str(d.getAsJsonObject(), "message"));
                    refresh();
                }, e -> { if (alive()) Ui.toast(requireContext(), e.message); }));
    }

    public interface Pick { void run(int index); }

    /** Segmented control built on MaterialButtonToggleGroup. */
    public static MaterialButtonToggleGroup toggle(Context c, String[] labels, int selected, Pick pick) {
        MaterialButtonToggleGroup g = new MaterialButtonToggleGroup(c);
        g.setSingleSelection(true);
        g.setSelectionRequired(true);
        int[] ids = new int[labels.length];
        for (int n = 0; n < labels.length; n++) {
            com.google.android.material.button.MaterialButton b =
                    new com.google.android.material.button.MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            b.setText(labels[n]);
            b.setAllCaps(false);
            ids[n] = View.generateViewId();
            b.setId(ids[n]);
            g.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        }
        g.check(ids[selected]);
        g.addOnButtonCheckedListener((grp, checkedId, isChecked) -> {
            if (!isChecked) return;
            for (int n = 0; n < ids.length; n++) if (ids[n] == checkedId) pick.run(n);
        });
        g.setLayoutParams(Ui.lp(c, 0, 0, 0, 8));
        return g;
    }
}

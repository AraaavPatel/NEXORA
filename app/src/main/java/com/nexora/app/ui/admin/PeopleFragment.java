package com.nexora.app.ui.admin;

import android.content.Context;
import android.content.Intent;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.PageFragment;
import com.nexora.app.ui.faculty.ReviewFragment;

public class PeopleFragment extends PageFragment {
    private static final String[] ROLES = {"student", "faculty", "admin"};
    private int role = 0;
    private String query = "";
    private LinearLayout list;

    private final ActivityResultLauncher<Intent> form = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), r -> { if (alive()) { swipe.setRefreshing(true); load(); } });

    @Override protected String overline() { return "Administrator"; }
    @Override protected String title() { return "People"; }

    @Override
    protected void load() {
        Context c = requireContext();
        if (list == null) {
            body.addView(ReviewFragment.toggle(c, new String[]{"Students", "Faculty", "Admins"}, role, i -> {
                role = i;
                swipe.setRefreshing(true);
                load();
            }));
            EditText search = new EditText(c);
            search.setHint("Search name or email");
            search.setSingleLine(true);
            search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            search.setBackgroundResource(R.drawable.neu_inset);
            int p = Ui.dp(c, 14);
            search.setPadding(p, p, p, p);
            search.setLayoutParams(Ui.lp(c, 0, 4, 0, 8));
            search.setOnEditorActionListener((v, id, e) -> {
                query = v.getText().toString().trim();
                swipe.setRefreshing(true);
                load();
                return true;
            });
            body.addView(search);
            body.addView(Ui.button(c, "Registration requests", 0, v -> startActivity(new Intent(c, RegistrationsActivity.class))));
            body.addView(Ui.button(c, "Add person", 1, v -> open(null)));
            list = new LinearLayout(c);
            list.setOrientation(LinearLayout.VERTICAL);
            list.setPadding(0, Ui.dp(c, 8), 0, 0);
            body.addView(list);
        }
        Api.get("admin/users", Api.q("role", ROLES[role], "q", query.isEmpty() ? null : query), d -> {
            if (!alive()) return;
            list.removeAllViews();
            var users = J.list(d);
            if (users.isEmpty()) list.addView(Ui.empty(c, "No one found."));
            for (JsonObject u : users) {
                JsonObject s = J.o(u, "student"), f = J.o(u, "faculty");
                String sub = s != null ? J.str(s, "enrollment_no") + " · " + J.str(s, "class")
                        : f != null ? J.str(f, "employee_code") + " · " + J.str(f, "department") : J.str(u, "email");
                boolean active = J.b(u, "is_active");
                list.addView(Ui.row(list, J.str(u, "name"), sub,
                        Ui.chip(c, active ? "Active" : "Off", Ui.attr(c, active ? R.attr.nxSuccess : R.attr.nxDanger)), v -> actions(u, active)));
            }
            done();
        }, this::showError);
    }

    private void actions(JsonObject u, boolean active) {
        new MaterialAlertDialogBuilder(requireContext()).setTitle(J.str(u, "name"))
                .setItems(new String[]{"Edit", active ? "Deactivate account" : "Activate account"}, (d, w) -> {
                    if (w == 0) open(u);
                    else Api.post("admin/users/" + J.str(u, "id") + "/toggle-active", null, ok -> {
                        if (!alive()) return;
                        swipe.setRefreshing(true);
                        load();
                    }, e -> { if (alive()) Ui.toast(requireContext(), e.message); });
                }).show();
    }

    private void open(JsonObject u) {
        Intent i = new Intent(requireContext(), FormActivity.class)
                .putExtra(FormActivity.EXTRA_RESOURCE, "users")
                .putExtra(FormActivity.EXTRA_ROLE, ROLES[role]);
        if (u != null) i.putExtra(FormActivity.EXTRA_ITEM, u.toString());
        form.launch(i);
    }
}

package com.nexora.app.ui.admin;

import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.BaseActivity;

/** Lists one admin record type with add / edit / delete. */
public class ResourceListActivity extends BaseActivity {
    public static final String EXTRA_RESOURCE = "resource";

    private String resource;
    private LinearLayout items;
    private SwipeRefreshLayout swipe;

    private final ActivityResultLauncher<Intent> form = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), r -> { if (r.getResultCode() == RESULT_OK) reload(); });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_list);
        resource = getIntent().getStringExtra(EXTRA_RESOURCE);
        ((TextView) findViewById(R.id.listTitle)).setText(Registry.title(resource));
        findViewById(R.id.back).setOnClickListener(v -> finish());
        items = findViewById(R.id.items);
        Ui.animateChildren(items);
        swipe = findViewById(R.id.swipe);
        swipe.setOnRefreshListener(this::load);
        findViewById(R.id.add).setOnClickListener(v -> open(null));
        reload();
    }

    private void reload() {
        swipe.setRefreshing(true);
        load();
    }

    private void load() {
        Api.get(Registry.endpoint(resource), d -> {
            items.removeAllViews();
            var list = J.list(d);
            if (list.isEmpty()) items.addView(Ui.empty(this, "Nothing here yet. Tap Add."));
            for (JsonObject o : list) {
                items.addView(Ui.row(items, Registry.itemTitle(resource, o), Registry.itemSubtitle(resource, o),
                        J.b(o, "is_active") && "network".equals(resource) ? Ui.chip(this, "Active", Ui.attr(this, R.attr.nxSuccess)) : null,
                        v -> actions(o)));
            }
            swipe.setRefreshing(false);
        }, e -> {
            swipe.setRefreshing(false);
            Ui.toast(this, e.message);
        });
    }

    private void actions(JsonObject o) {
        new MaterialAlertDialogBuilder(this).setTitle(Registry.itemTitle(resource, o))
                .setItems(new String[]{"Edit", "Delete"}, (d, w) -> {
                    if (w == 0) open(o);
                    else Ui.confirm(this, "Delete this record?", Registry.itemTitle(resource, o), "Delete", () ->
                            Api.delete(Registry.endpoint(resource) + "/" + J.str(o, "id"), ok -> reload(), e -> Ui.toast(this, e.message)));
                }).show();
    }

    private void open(JsonObject o) {
        Intent i = new Intent(this, FormActivity.class).putExtra(FormActivity.EXTRA_RESOURCE, resource);
        if (o != null) i.putExtra(FormActivity.EXTRA_ITEM, o.toString());
        form.launch(i);
    }
}

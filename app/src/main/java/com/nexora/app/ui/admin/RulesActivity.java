package com.nexora.app.ui.admin;

import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.BaseActivity;

/** QR interval limits, shortage threshold and network policy. */
public class RulesActivity extends BaseActivity {
    private EditText min, max, threshold;
    private MaterialButtonToggleGroup policy;
    private TextView hint, error;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_rules);
        min = findViewById(R.id.min);
        max = findViewById(R.id.max);
        threshold = findViewById(R.id.threshold);
        policy = findViewById(R.id.policy);
        hint = findViewById(R.id.policyHint);
        error = findViewById(R.id.error);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        policy.addOnButtonCheckedListener((g, id, on) -> { if (on) updateHint(); });
        findViewById(R.id.save).setOnClickListener(v -> save());

        Api.get("admin/settings", d -> {
            JsonObject s = d.getAsJsonObject();
            min.setText(J.str(s, "qr_min_interval_seconds"));
            max.setText(J.str(s, "qr_max_interval_seconds"));
            threshold.setText(J.str(s, "attendance_shortage_threshold"));
            policy.check("enforce".equals(J.str(s, "network_policy")) ? R.id.pEnforce : R.id.pFlag);
        }, e -> showError(e.message));
    }

    private void updateHint() {
        hint.setText(policy.getCheckedButtonId() == R.id.pEnforce
                ? "The scan is rejected unless the student's phone was near the faculty's phone."
                : "The student is marked present but flagged for the faculty to review.");
    }

    private Integer num(EditText e) {
        try { return Integer.parseInt(e.getText().toString().trim()); } catch (NumberFormatException x) { return null; }
    }

    private void save() {
        error.setVisibility(View.GONE);
        JsonObject body = J.obj(
                "qr_min_interval_seconds", num(min),
                "qr_max_interval_seconds", num(max),
                "attendance_shortage_threshold", num(threshold),
                "network_policy", policy.getCheckedButtonId() == R.id.pEnforce ? "enforce" : "flag");
        Api.put("admin/settings", body, d -> Ui.toast(this, "Rules saved."), e -> showError(e.message));
    }

    private void showError(String m) {
        error.setText(m);
        error.setVisibility(View.VISIBLE);
    }
}

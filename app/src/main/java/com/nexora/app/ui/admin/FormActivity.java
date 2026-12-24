package com.nexora.app.ui.admin;

import android.app.TimePickerDialog;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.BaseActivity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Generic create / edit form for every admin record type, driven by {@link Registry}. */
public class FormActivity extends BaseActivity {
    public static final String EXTRA_RESOURCE = "resource";
    public static final String EXTRA_ITEM = "item";
    public static final String EXTRA_ROLE = "role";

    private String resource;
    private JsonObject item;
    private List<FieldSpec> specs;
    private final Map<String, Object> values = new HashMap<>();
    private final Map<String, View> wrappers = new HashMap<>();
    private final Map<String, TextInputEditText> texts = new HashMap<>();
    private TextView error;

    private boolean editing() { return item != null && J.has(item, "id"); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_form);
        resource = getIntent().getStringExtra(EXTRA_RESOURCE);
        String raw = getIntent().getStringExtra(EXTRA_ITEM);
        item = raw == null ? null : flatten(JsonParser.parseString(raw).getAsJsonObject());
        specs = Registry.fields(resource, editing());
        String role = getIntent().getStringExtra(EXTRA_ROLE);
        if (item != null && J.has(item, "role")) role = J.str(item, "role");
        if (role != null) values.put("role", role);

        ((TextView) findViewById(R.id.formTitle)).setText((editing() ? "Edit " : "Add ") + Registry.title(resource).toLowerCase());
        findViewById(R.id.back).setOnClickListener(v -> finish());
        error = findViewById(R.id.error);
        findViewById(R.id.save).setOnClickListener(v -> save());

        LinearLayout box = findViewById(R.id.fields);
        for (FieldSpec f : specs) {
            Object initial = initialValue(f);
            if (initial != null) values.put(f.key, initial);
            View w = build(f, initial);
            wrappers.put(f.key, w);
            box.addView(w);
        }
        updateVisibility();
    }

    /** Users carry student / faculty details in nested objects; lift them up for the form. */
    private JsonObject flatten(JsonObject o) {
        JsonObject out = o.deepCopy();
        for (String nested : new String[]{"student", "faculty"}) {
            JsonObject n = J.o(o, nested);
            if (n == null) continue;
            for (Map.Entry<String, JsonElement> e : n.entrySet()) if (!e.getKey().equals("id")) out.add(e.getKey(), e.getValue());
        }
        return out;
    }

    private Object initialValue(FieldSpec f) {
        if (item == null || !J.has(item, f.key) || f.kind == FieldSpec.Kind.SECRET) return values.get(f.key);
        JsonElement e = item.get(f.key);
        switch (f.kind) {
            case TOGGLE: return e.getAsBoolean();
            case LIST: {
                List<String> parts = new ArrayList<>();
                if (e.isJsonArray()) for (JsonElement x : e.getAsJsonArray()) parts.add(x.getAsString());
                return String.join(", ", parts);
            }
            case TIME: {
                String t = e.getAsString();
                return t.length() >= 5 ? t.substring(0, 5) : t;
            }
            default: return e.isJsonPrimitive() ? e.getAsString() : e.toString();
        }
    }

    private View build(FieldSpec f, Object initial) {
        Context c = this;
        String label = f.required ? f.label : f.label + " (optional)";
        switch (f.kind) {
            case SELECT: {
                LinearLayout w = new LinearLayout(c);
                w.setOrientation(LinearLayout.VERTICAL);
                w.setPadding(0, Ui.dp(c, 6), 0, Ui.dp(c, 8));
                w.addView(Ui.text(c, label, 12.5f, R.attr.nxMuted, true));
                Spinner sp = new Spinner(c);
                sp.setBackgroundResource(R.drawable.neu_inset);
                sp.setPadding(Ui.dp(c, 10), 0, Ui.dp(c, 10), 0);
                LinearLayout.LayoutParams lp = Ui.lp(c, 0, 6, 0, 0);
                lp.height = Ui.dp(c, 50);
                w.addView(sp, lp);
                if (f.options != null) fillSpinner(f, sp, toPairs(f.options));
                else loadOptions(f, sp);
                return w;
            }
            case TOGGLE: {
                SwitchMaterial s = new SwitchMaterial(c);
                s.setText(f.label);
                s.setTextColor(Ui.attr(c, R.attr.nxText));
                s.setChecked(Boolean.TRUE.equals(initial));
                s.setOnCheckedChangeListener((b, on) -> values.put(f.key, on));
                s.setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 8));
                return s;
            }
            default: {
                TextInputLayout til = new TextInputLayout(c, null, com.google.android.material.R.attr.textInputOutlinedStyle);
                til.setHint(label);
                TextInputEditText et = new TextInputEditText(til.getContext());
                if (f.kind == FieldSpec.Kind.NUMBER) et.setInputType(InputType.TYPE_CLASS_NUMBER);
                else if (f.kind == FieldSpec.Kind.SECRET) et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                else if ("email".equals(f.key)) et.setInputType(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS | InputType.TYPE_CLASS_TEXT);
                if (initial != null) et.setText(initial.toString());
                if (f.kind == FieldSpec.Kind.TIME) {
                    et.setFocusable(false);
                    et.setOnClickListener(v -> pickTime(et));
                }
                til.addView(et);
                til.setLayoutParams(Ui.lp(c, 0, 6, 0, 6));
                texts.put(f.key, et);
                return til;
            }
        }
    }

    private List<String[]> toPairs(String[][] o) {
        List<String[]> out = new ArrayList<>();
        for (String[] p : o) out.add(p);
        return out;
    }

    private void loadOptions(FieldSpec f, Spinner sp) {
        Api.get(f.optionsPath, d -> {
            List<String[]> pairs = new ArrayList<>();
            for (JsonObject o : J.list(d)) pairs.add(new String[]{f.optionValue.apply(o), f.optionLabel.apply(o)});
            fillSpinner(f, sp, pairs);
        }, e -> showError(e.message));
    }

    private void fillSpinner(FieldSpec f, Spinner sp, List<String[]> pairs) {
        List<String> labels = new ArrayList<>();
        labels.add("Choose…");
        int sel = 0;
        Object cur = values.get(f.key);
        for (int n = 0; n < pairs.size(); n++) {
            labels.add(pairs.get(n)[1]);
            if (cur != null && pairs.get(n)[0].equals(cur.toString())) sel = n + 1;
        }
        sp.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        sp.setSelection(sel);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos == 0) values.remove(f.key); else values.put(f.key, pairs.get(pos - 1)[0]);
                updateVisibility();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
    }

    private void pickTime(TextInputEditText et) {
        String[] cur = et.getText() == null ? new String[0] : et.getText().toString().split(":");
        int h = cur.length == 2 ? Integer.parseInt(cur[0]) : 9, m = cur.length == 2 ? Integer.parseInt(cur[1]) : 0;
        new TimePickerDialog(this, (v, hh, mm) -> et.setText(String.format("%02d:%02d", hh, mm)), h, m, false).show();
    }

    private boolean visible(FieldSpec f) { return f.visibleWhen == null || f.visibleWhen.test(values); }

    private void updateVisibility() {
        for (FieldSpec f : specs) {
            View w = wrappers.get(f.key);
            if (w != null) w.setVisibility(visible(f) ? View.VISIBLE : View.GONE);
        }
    }

    private void save() {
        JsonObject body = new JsonObject();
        for (FieldSpec f : specs) {
            if (!visible(f)) continue;
            String text = texts.containsKey(f.key) && texts.get(f.key).getText() != null ? texts.get(f.key).getText().toString().trim() : null;
            switch (f.kind) {
                case TOGGLE:
                    body.addProperty(f.key, Boolean.TRUE.equals(values.get(f.key)));
                    continue;
                case SELECT: {
                    Object v = values.get(f.key);
                    if (v == null) { if (f.required) { showError(f.label + " is required."); return; } continue; }
                    body.addProperty(f.key, v.toString());
                    continue;
                }
                case LIST: {
                    JsonArray arr = new JsonArray();
                    if (text != null) for (String p : text.split(",")) if (!p.trim().isEmpty()) arr.add(p.trim());
                    if (arr.size() == 0 && f.required) { showError(f.label + " is required."); return; }
                    body.add(f.key, arr);
                    continue;
                }
                default: {
                    if (text == null || text.isEmpty()) {
                        if (f.required && !(f.kind == FieldSpec.Kind.SECRET && editing())) { showError(f.label + " is required."); return; }
                        continue;
                    }
                    if (f.kind == FieldSpec.Kind.NUMBER) {
                        try { body.addProperty(f.key, Integer.parseInt(text)); }
                        catch (NumberFormatException e) { showError(f.label + " must be a number."); return; }
                    } else body.addProperty(f.key, text);
                }
            }
        }
        if ("users".equals(resource) && !body.has("role")) body.addProperty("role", String.valueOf(values.get("role")));

        error.setVisibility(View.GONE);
        View save = findViewById(R.id.save);
        save.setEnabled(false);
        Api.Ok ok = d -> {
            Ui.toast(this, "Saved.");
            setResult(RESULT_OK);
            finish();
        };
        Api.Fail fail = e -> {
            save.setEnabled(true);
            showError(e.message);
        };
        String ep = Registry.endpoint(resource);
        if (editing()) Api.put(ep + "/" + J.str(item, "id"), body, ok, fail);
        else Api.post(ep, body, ok, fail);
    }

    private void showError(String m) {
        error.setText(m);
        error.setVisibility(View.VISIBLE);
    }
}

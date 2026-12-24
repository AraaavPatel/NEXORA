package com.nexora.app.ui.admin;

import com.google.gson.JsonObject;

import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/** Describes one input on an admin form. */
public class FieldSpec {
    public enum Kind { TEXT, NUMBER, TIME, SELECT, TOGGLE, LIST, SECRET }

    public final String key, label;
    public Kind kind = Kind.TEXT;
    public boolean required = true;
    public String optionsPath;                       // e.g. "admin/departments"
    public Function<JsonObject, String> optionLabel;
    public Function<JsonObject, String> optionValue = o -> o.get("id").getAsString();
    public String[][] options;                       // fixed {value, label} pairs
    public Predicate<Map<String, Object>> visibleWhen;

    public FieldSpec(String key, String label) { this.key = key; this.label = label; }

    public FieldSpec kind(Kind k) { this.kind = k; return this; }
    public FieldSpec optional() { this.required = false; return this; }
    public FieldSpec from(String path, Function<JsonObject, String> label) { this.optionsPath = path; this.optionLabel = label; this.kind = Kind.SELECT; return this; }
    public FieldSpec value(Function<JsonObject, String> v) { this.optionValue = v; return this; }
    public FieldSpec options(String[][] o) { this.options = o; this.kind = Kind.SELECT; return this; }
    public FieldSpec when(Predicate<Map<String, Object>> p) { this.visibleWhen = p; return this; }
}

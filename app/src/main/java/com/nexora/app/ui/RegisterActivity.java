package com.nexora.app.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;

import java.util.ArrayList;
import java.util.List;

/** Self-registration for students and faculty. The account stays pending until an admin approves it. */
public class RegisterActivity extends BaseActivity {
    private MaterialButtonToggleGroup role;
    private EditText name, email, phone, enrollment, roll, employee, designation, password, confirm;
    private Spinner classSpinner, deptSpinner;
    private final List<String> classIds = new ArrayList<>(), deptIds = new ArrayList<>();
    private TextView error;
    private View submit;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_register);
        role = findViewById(R.id.role);
        name = findViewById(R.id.name);
        email = findViewById(R.id.email);
        phone = findViewById(R.id.phone);
        enrollment = findViewById(R.id.enrollment);
        roll = findViewById(R.id.roll);
        employee = findViewById(R.id.employee);
        designation = findViewById(R.id.designation);
        password = findViewById(R.id.password);
        confirm = findViewById(R.id.confirm);
        classSpinner = findViewById(R.id.classSpinner);
        deptSpinner = findViewById(R.id.deptSpinner);
        error = findViewById(R.id.error);
        submit = findViewById(R.id.submit);

        findViewById(R.id.back).setOnClickListener(v -> finish());
        role.addOnButtonCheckedListener((g, id, on) -> {
            if (!on) return;
            boolean student = id == R.id.rStudent;
            findViewById(R.id.studentBox).setVisibility(student ? View.VISIBLE : View.GONE);
            findViewById(R.id.facultyBox).setVisibility(student ? View.GONE : View.VISIBLE);
        });
        submit.setOnClickListener(v -> submit());

        Api.get("auth/register-options", d -> {
            JsonObject o = d.getAsJsonObject();
            List<String> classLabels = new ArrayList<>(), deptLabels = new ArrayList<>();
            classLabels.add("Choose your class…");
            deptLabels.add("Choose your department…");
            for (JsonObject c : J.list(o, "classes")) { classIds.add(J.str(c, "id")); classLabels.add(J.str(c, "label")); }
            for (JsonObject dpt : J.list(o, "departments")) { deptIds.add(J.str(dpt, "id")); deptLabels.add(J.str(dpt, "code") + " · " + J.str(dpt, "name")); }
            classSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, classLabels));
            deptSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, deptLabels));
        }, e -> showError(e.message));
    }

    private String t(EditText e) { return e.getText() == null ? "" : e.getText().toString().trim(); }

    private String pick(Spinner s, List<String> ids) {
        int i = s.getSelectedItemPosition();
        return i <= 0 || i > ids.size() ? null : ids.get(i - 1);
    }

    private void submit() {
        boolean student = role.getCheckedButtonId() == R.id.rStudent;
        if (t(name).isEmpty() || !t(email).contains("@")) { showError("Enter your full name and college email."); return; }
        if (t(password).length() < 8) { showError("Password must be at least 8 characters."); return; }
        if (!t(password).equals(t(confirm))) { showError("Passwords do not match."); return; }
        if (student && (t(enrollment).isEmpty() || pick(classSpinner, classIds) == null)) { showError("Enter your enrollment number and choose your class."); return; }
        if (!student && (t(employee).isEmpty() || pick(deptSpinner, deptIds) == null)) { showError("Enter your employee code and choose your department."); return; }

        JsonObject body = J.obj("role", student ? "student" : "faculty", "name", t(name), "email", t(email),
                "phone", t(phone).isEmpty() ? null : t(phone), "password", t(password), "password_confirmation", t(confirm));
        if (student) {
            body.addProperty("enrollment_no", t(enrollment));
            body.addProperty("academic_class_id", pick(classSpinner, classIds));
            if (!t(roll).isEmpty()) body.addProperty("roll_no", t(roll));
        } else {
            body.addProperty("employee_code", t(employee));
            body.addProperty("department_id", pick(deptSpinner, deptIds));
            if (!t(designation).isEmpty()) body.addProperty("designation", t(designation));
        }
        submit.setEnabled(false);
        error.setVisibility(View.GONE);
        Api.post("auth/register", body, d -> new MaterialAlertDialogBuilder(this)
                .setTitle("Registration submitted")
                .setMessage(J.str(d.getAsJsonObject(), "message"))
                .setCancelable(false)
                .setPositiveButton("Back to sign in", (x, w) -> finish())
                .show(), e -> {
            submit.setEnabled(true);
            showError(e.message);
        });
    }

    private void showError(String m) {
        error.setText(m);
        error.setVisibility(View.VISIBLE);
    }
}

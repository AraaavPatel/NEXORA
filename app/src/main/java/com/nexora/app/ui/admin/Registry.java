package com.nexora.app.ui.admin;

import com.google.gson.JsonObject;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Fields and list labels for each admin record type. */
public final class Registry {
    private Registry() {}

    public static String endpoint(String resource) { return "users".equals(resource) ? "admin/users" : "admin/" + resource; }

    public static String classLabel(JsonObject c) {
        if (c == null) return "—";
        return J.strOr(c, "label", "Sem " + J.str(c, "semester") + " - " + J.str(c, "division")) + " (" + J.str(c, "academic_year") + ")";
    }

    private static String dept(JsonObject o) { return J.str(o, "code") + " · " + J.str(o, "name"); }

    public static String title(String resource) {
        switch (resource) {
            case "departments": return "Departments";
            case "classes": return "Classes";
            case "subjects": return "Subjects";
            case "allocations": return "Subject allocation";
            case "timetables": return "Timetable";
            case "network": return "College network";
            default: return "People";
        }
    }

    public static String itemTitle(String resource, JsonObject o) {
        switch (resource) {
            case "departments": return J.str(o, "code");
            case "classes": return J.str(o, "label");
            case "subjects": return J.str(o, "code") + " · " + J.str(o, "name");
            case "allocations": return J.str(J.o(o, "subject"), "name");
            case "timetables": return Ui.WEEKDAYS[J.i(o, "day_of_week")] + " " + cut(J.str(o, "start_time")) + "–" + cut(J.str(o, "end_time"));
            case "network": return J.str(o, "name");
            default: return J.str(o, "name");
        }
    }

    public static String itemSubtitle(String resource, JsonObject o) {
        switch (resource) {
            case "departments": return J.str(o, "name");
            case "classes": return J.str(o, "academic_year");
            case "subjects": return J.str(J.o(o, "department"), "code") + " · Semester " + J.str(o, "semester");
            case "allocations": return J.str(J.o(J.o(o, "faculty"), "user"), "name") + " · " + classLabel(J.o(o, "academic_class"));
            case "timetables": return J.str(J.o(J.o(o, "allocation"), "subject"), "name") + " · " + J.strOr(o, "room", "No room");
            case "network":
                switch (J.str(o, "driver")) {
                    case "ip_range": return "IP range · " + J.a(o, "cidr_ranges").toString().replaceAll("[\\[\\]\"]", "");
                    case "gateway": return "Gateway · " + J.strOr(o, "gateway_url", "not set");
                    default: return "Simulation · not for production";
                }
            default: return J.str(o, "email");
        }
    }

    private static String cut(String t) { return t.length() >= 5 ? t.substring(0, 5) : t; }

    public static List<FieldSpec> fields(String resource, boolean editing) {
        switch (resource) {
            case "departments":
                return Arrays.asList(new FieldSpec("code", "Code"), new FieldSpec("name", "Name"));
            case "classes":
                return Arrays.asList(
                        new FieldSpec("department_id", "Department").from("admin/departments", Registry::dept),
                        new FieldSpec("semester", "Semester").kind(FieldSpec.Kind.NUMBER),
                        new FieldSpec("division", "Division"),
                        new FieldSpec("academic_year", "Academic year (e.g. 2026-2027)"));
            case "subjects":
                return Arrays.asList(
                        new FieldSpec("code", "Subject code"),
                        new FieldSpec("name", "Subject name"),
                        new FieldSpec("department_id", "Department").from("admin/departments", Registry::dept),
                        new FieldSpec("semester", "Semester").kind(FieldSpec.Kind.NUMBER));
            case "allocations":
                return Arrays.asList(
                        new FieldSpec("subject_id", "Subject").from("admin/subjects", o -> J.str(o, "code") + " · " + J.str(o, "name")),
                        new FieldSpec("faculty_id", "Faculty").from("admin/users?role=faculty",
                                o -> J.str(o, "name") + " (" + J.str(J.o(o, "faculty"), "employee_code") + ")")
                                .value(o -> J.str(J.o(o, "faculty"), "id")),
                        new FieldSpec("academic_class_id", "Class").from("admin/classes", Registry::classLabel));
            case "timetables": {
                String[][] days = new String[7][];
                for (int n = 1; n <= 7; n++) days[n - 1] = new String[]{String.valueOf(n), Ui.WEEKDAYS[n]};
                return Arrays.asList(
                        new FieldSpec("subject_allocation_id", "Subject allocation").from("admin/allocations",
                                o -> J.str(J.o(o, "subject"), "name") + " · " + classLabel(J.o(o, "academic_class"))),
                        new FieldSpec("day_of_week", "Day").options(days),
                        new FieldSpec("start_time", "Start time").kind(FieldSpec.Kind.TIME),
                        new FieldSpec("end_time", "End time").kind(FieldSpec.Kind.TIME),
                        new FieldSpec("room", "Room").optional());
            }
            case "network":
                return Arrays.asList(
                        new FieldSpec("name", "Name"),
                        new FieldSpec("driver", "Verification method").options(new String[][]{
                                {"ip_range", "College public IP range (CIDR)"},
                                {"gateway", "Trusted college gateway API"},
                                {"simulation", "Simulation (development only)"}}),
                        new FieldSpec("cidr_ranges", "IP ranges, comma separated (e.g. 203.0.113.0/24)").kind(FieldSpec.Kind.LIST)
                                .when(v -> "ip_range".equals(v.get("driver"))),
                        new FieldSpec("gateway_url", "Gateway URL (https)").when(v -> "gateway".equals(v.get("driver"))),
                        new FieldSpec("gateway_secret", "Gateway shared secret (16+ characters)").kind(FieldSpec.Kind.SECRET)
                                .when(v -> "gateway".equals(v.get("driver"))),
                        new FieldSpec("is_active", "Make this the active network").kind(FieldSpec.Kind.TOGGLE).optional());
            default: {
                List<FieldSpec> f = new ArrayList<>();
                if (!editing) f.add(new FieldSpec("role", "Role").options(new String[][]{{"student", "Student"}, {"faculty", "Faculty"}, {"admin", "Administrator"}}));
                f.add(new FieldSpec("name", "Full name"));
                f.add(new FieldSpec("email", "Email"));
                f.add(new FieldSpec("phone", "Phone").optional());
                FieldSpec pw = new FieldSpec("password", editing ? "New password (leave blank to keep)" : "Password (8+ characters)").kind(FieldSpec.Kind.SECRET);
                if (editing) pw.optional();
                f.add(pw);
                f.add(new FieldSpec("enrollment_no", "Enrollment number").when(v -> "student".equals(v.get("role"))));
                f.add(new FieldSpec("academic_class_id", "Class").from("admin/classes", Registry::classLabel).when(v -> "student".equals(v.get("role"))));
                f.add(new FieldSpec("roll_no", "Roll number").kind(FieldSpec.Kind.NUMBER).optional().when(v -> "student".equals(v.get("role"))));
                f.add(new FieldSpec("employee_code", "Employee code").when(v -> "faculty".equals(v.get("role"))));
                f.add(new FieldSpec("department_id", "Department").from("admin/departments", Registry::dept).when(v -> "faculty".equals(v.get("role"))));
                f.add(new FieldSpec("designation", "Designation").optional().when(v -> "faculty".equals(v.get("role"))));
                return f;
            }
        }
    }
}

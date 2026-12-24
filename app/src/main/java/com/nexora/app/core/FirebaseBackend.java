package com.nexora.app.core;

import android.content.Context;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.EmailAuthProvider;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseAuthWeakPasswordException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.WriteBatch;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * NEXORA's engine on Firebase. It answers the same requests (paths, JSON shapes, error codes)
 * as the earlier server, so every screen works unchanged.
 *
 * - Data: Cloud Firestore, with its on-phone cache, so reads work offline and writes queue
 *   until the phone is back online.
 * - Sign-in: Firebase Authentication (email + password).
 * - QR: time-window codes from {@link QrCrypto}, generated on the faculty phone (works offline).
 * - Students submit scans; the faculty phone verifies each scan (QR code, time window,
 *   class, Bluetooth proximity) and writes the attendance record.
 *
 * All methods run on a background thread (see {@link Api}).
 */
public final class FirebaseBackend {

    public static final class Err extends RuntimeException {
        public final String code;
        public final int status;
        Err(int status, String code, String message) { super(message); this.status = status; this.code = code; }
    }

    private static final String QR_PREFIX = "NEXORA2";
    private static final String SECONDARY = "nexora-secondary";
    private final Context context;
    private final FirebaseFirestore db;
    private final FirebaseAuth auth;
    private JsonObject me;

    public FirebaseBackend(Context c) {
        context = c.getApplicationContext();
        db = FirebaseFirestore.getInstance();
        auth = FirebaseAuth.getInstance();
    }

    // =====================================================================
    // Routing
    // =====================================================================

    public synchronized JsonElement handle(String method, String rawPath, Map<String, String> query, JsonObject body, String token) {
        try {
            return route(method, rawPath, query, body);
        } catch (Err e) {
            throw e;
        } catch (Exception e) {
            throw translate(e);
        }
    }

    public synchronized String text(String rawPath, String token) {
        try {
            Map<String, String> q = new HashMap<>();
            String path = splitQuery(rawPath, q);
            me = current();
            need("faculty");
            String[] p = path.split("/");
            if (p.length == 4 && p[1].equals("allocations") && p[3].equals("report")) return report(p[2]);
            throw new Err(404, "HTTP_404", "Not found.");
        } catch (Err e) {
            throw e;
        } catch (Exception e) {
            throw translate(e);
        }
    }

    private JsonElement route(String method, String rawPath, Map<String, String> query, JsonObject body) throws Exception {
        Map<String, String> q = new HashMap<>(query == null ? Collections.emptyMap() : query);
        String path = splitQuery(rawPath, q);
        String[] p = path.split("/");
        JsonObject b = body == null ? new JsonObject() : body;
        me = null;

        switch (path) {
            case "auth/login": return login(b);
            case "auth/register": return register(b);
            case "auth/register-options": return registerOptions();
            case "auth/setup-status": return obj("done", get(db.document("meta/setup")).exists());
            case "auth/setup": return setup();
        }

        me = current();
        switch (path) {
            case "auth/me": return obj("user", profile(me));
            case "auth/logout":
                audit("auth.logout", null, null);
                auth.signOut();
                return obj("message", "Signed out.");
            case "auth/password": return changePassword(b);
        }

        switch (p[0]) {
            case "student": need("student"); return student(method, p, b);
            case "faculty": need("faculty"); return faculty(method, p, q, b);
            case "admin": need("admin"); return admin(method, p, q, b);
        }
        throw new Err(404, "HTTP_404", "Not found.");
    }

    private static String splitQuery(String raw, Map<String, String> q) {
        String path = raw.startsWith("/") ? raw.substring(1) : raw;
        int i = path.indexOf('?');
        if (i < 0) return path;
        for (String kv : path.substring(i + 1).split("&")) {
            String[] x = kv.split("=", 2);
            if (x.length == 2) q.put(x[0], x[1]);
        }
        return path.substring(0, i);
    }

    private void need(String role) {
        if (!role.equals(str(me, "role"))) throw new Err(403, "FORBIDDEN", "You do not have access to this area.");
    }

    private String uid() { return str(me, "id"); }

    // =====================================================================
    // Auth, registration, first-time setup
    // =====================================================================

    private JsonObject current() throws Exception {
        FirebaseUser u = auth.getCurrentUser();
        if (u == null) throw new Err(401, "UNAUTHENTICATED", "Please sign in again.");
        DocumentSnapshot d = getSoft(db.collection("users").document(u.getUid()));
        if (d == null || !d.exists()) throw new Err(401, "UNAUTHENTICATED", "Your profile was not found. Sign in again.");
        JsonObject o = json(d);
        if (!"approved".equals(str(o, "approval")) || !bool(o, "active")) {
            auth.signOut();
            throw new Err(401, "UNAUTHENTICATED", "Your account is not active.");
        }
        return o;
    }

    private JsonElement login(JsonObject b) throws Exception {
        String email = req(b, "email", "Email").toLowerCase(Locale.ROOT);
        String password = req(b, "password", "Password");
        try {
            await(auth.signInWithEmailAndPassword(email, password), 25);
        } catch (Exception e) {
            Throwable c = cause(e);
            if (c instanceof FirebaseAuthInvalidCredentialsException || c instanceof FirebaseAuthInvalidUserException) {
                throw new Err(401, "INVALID_CREDENTIALS", "Email or password is incorrect.");
            }
            throw translate(e);
        }
        FirebaseUser fu = auth.getCurrentUser();
        DocumentSnapshot d = get(db.collection("users").document(fu.getUid()));
        if (!d.exists()) {
            auth.signOut();
            throw new Err(403, "NO_PROFILE", "This account has no NEXORA profile. Ask the administrator.");
        }
        JsonObject u = json(d);
        String approval = str(u, "approval");
        if ("pending".equals(approval)) { auth.signOut(); throw new Err(403, "PENDING_APPROVAL", "Your registration is waiting for admin approval."); }
        if ("rejected".equals(approval)) {
            auth.signOut();
            String note = str(u, "approvalNote");
            throw new Err(403, "REGISTRATION_REJECTED", "Your registration was rejected" + (note.isEmpty() ? "." : ": " + note));
        }
        if (!bool(u, "active")) { auth.signOut(); throw new Err(403, "ACCOUNT_INACTIVE", "Your account has been deactivated. Contact the administrator."); }
        me = u;
        write(db.collection("users").document(fu.getUid()).update("lastLoginAt", now()));
        audit("auth.login", "User " + str(u, "name"), null);
        return obj("token", fu.getUid(), "user", profile(u));
    }

    private JsonElement registerOptions() throws Exception {
        JsonArray classes = new JsonArray();
        List<JsonObject> cls = jsons(query(db.collection("classes")));
        cls.sort((x, y) -> str(x, "label").compareTo(str(y, "label")));
        for (JsonObject c : cls) classes.add(obj("id", str(c, "id"), "label", str(c, "label") + " (" + str(c, "academic_year") + ")"));
        List<JsonObject> depts = jsons(query(db.collection("departments")));
        depts.sort((x, y) -> str(x, "code").compareTo(str(y, "code")));
        JsonArray d = new JsonArray();
        for (JsonObject x : depts) d.add(x);
        return obj("departments", d, "classes", classes);
    }

    private JsonElement register(JsonObject b) throws Exception {
        String role = req(b, "role", "Role");
        if (!role.equals("student") && !role.equals("faculty")) throw invalid("Choose Student or Faculty.");
        String name = req(b, "name", "Full name");
        String email = req(b, "email", "Email").toLowerCase(Locale.ROOT);
        if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw invalid("Enter a valid email address.");
        String password = req(b, "password", "Password");
        if (password.length() < 8) throw invalid("Password must be at least 8 characters.");
        if (!password.equals(s(b, "password_confirmation"))) throw invalid("Passwords do not match.");

        Map<String, Object> doc = new HashMap<>();
        doc.put("name", name);
        doc.put("email", email);
        doc.put("role", role);
        doc.put("phone", s(b, "phone"));
        doc.put("active", false);
        doc.put("approval", "pending");
        doc.put("registeredAt", now());
        if (role.equals("student")) {
            String enr = req(b, "enrollment_no", "Enrollment number");
            String classId = req(b, "academic_class_id", "Class");
            DocumentSnapshot c = get(db.collection("classes").document(classId));
            if (!c.exists()) throw invalid("Choose your class.");
            doc.put("enrollmentNo", enr);
            doc.put("classId", classId);
            doc.put("classLabel", c.getString("label"));
            doc.put("departmentName", str(json(c), "department_name"));
            doc.put("semester", c.getLong("semester"));
            doc.put("rollNo", optLong(b, "roll_no"));
        } else {
            String deptId = req(b, "department_id", "Department");
            DocumentSnapshot d = get(db.collection("departments").document(deptId));
            if (!d.exists()) throw invalid("Choose your department.");
            doc.put("employeeCode", req(b, "employee_code", "Employee code"));
            doc.put("departmentId", deptId);
            doc.put("departmentName", d.getString("name"));
            doc.put("designation", s(b, "designation"));
        }

        try {
            await(auth.createUserWithEmailAndPassword(email, password), 25);
        } catch (Exception e) {
            if (cause(e) instanceof FirebaseAuthUserCollisionException) throw new Err(409, "DUPLICATE", "This email is already registered.");
            if (cause(e) instanceof FirebaseAuthWeakPasswordException) throw invalid("Choose a stronger password.");
            throw translate(e);
        }
        String newUid = auth.getCurrentUser().getUid();
        try {
            await(db.collection("users").document(newUid).set(doc), 20);
            me = obj("id", newUid, "name", name, "role", role);
            audit("auth.registered", "User " + name, "{\"role\":\"" + role + "\"}");
        } finally {
            auth.signOut();
            me = null;
        }
        return obj("message", "Registration submitted. You can sign in after an administrator approves it.");
    }

    private JsonElement changePassword(JsonObject b) throws Exception {
        String cur = req(b, "current_password", "Current password");
        String next = req(b, "new_password", "New password");
        if (next.length() < 8) throw invalid("Use at least 8 characters.");
        if (!next.equals(s(b, "new_password_confirmation"))) throw invalid("Passwords do not match.");
        FirebaseUser u = auth.getCurrentUser();
        AuthCredential cred = EmailAuthProvider.getCredential(u.getEmail(), cur);
        try {
            await(u.reauthenticate(cred), 20);
        } catch (Exception e) {
            if (cause(e) instanceof FirebaseAuthInvalidCredentialsException) throw new Err(422, "INVALID_PASSWORD", "Current password is incorrect.");
            throw translate(e);
        }
        await(u.updatePassword(next), 20);
        audit("auth.password_changed", "User " + str(me, "name"), null);
        return obj("message", "Password updated.");
    }

    private JsonObject profile(JsonObject u) {
        JsonObject out = obj("id", str(u, "id"), "name", str(u, "name"), "email", str(u, "email"), "role", str(u, "role"), "phone", nul(u, "phone"));
        if ("student".equals(str(u, "role"))) {
            out.add("student", obj("enrollment_no", str(u, "enrollmentNo"), "roll_no", nul(u, "rollNo"), "class", str(u, "classLabel"),
                    "department", str(u, "departmentName"), "semester", nul(u, "semester")));
        } else if ("faculty".equals(str(u, "role"))) {
            out.add("faculty", obj("employee_code", str(u, "employeeCode"), "designation", nul(u, "designation"), "department", str(u, "departmentName")));
        }
        return out;
    }

    /** Creates demo data and the test accounts. Allowed only once, while meta/setup does not exist. */
    private JsonElement setup() throws Exception {
        if (get(db.document("meta/setup")).exists()) throw new Err(409, "HTTP_409", "Setup was already done.");

        // 1) The administrator signs in on this phone (created if needed).
        String adminEmail = "admin@nexora.test", adminPass = "Admin@123";
        try {
            await(auth.createUserWithEmailAndPassword(adminEmail, adminPass), 25);
        } catch (Exception e) {
            if (!(cause(e) instanceof FirebaseAuthUserCollisionException)) throw translate(e);
            await(auth.signInWithEmailAndPassword(adminEmail, adminPass), 25);
        }
        String adminUid = auth.getCurrentUser().getUid();
        await(db.collection("users").document(adminUid).set(map("name", "System Administrator", "email", adminEmail, "role", "admin",
                "active", true, "approval", "approved", "registeredAt", now())), 20);
        me = obj("id", adminUid, "name", "System Administrator", "role", "admin");

        try {
            await(db.document("settings/app").set(map("qr_min_interval_seconds", "30", "qr_max_interval_seconds", "300",
                    "attendance_shortage_threshold", "75", "network_policy", "flag")), 20);

            String bca = addDoc("departments", map("code", "BCA", "name", "Bachelor of Computer Applications"));
            addDoc("departments", map("code", "CS", "name", "Computer Science"));
            String classA = addDoc("classes", map("department_id", bca, "dept_code", "BCA", "department_name", "Bachelor of Computer Applications",
                    "semester", 6L, "division", "A", "academic_year", "2026-2027", "label", "BCA Sem 6 - A"));
            addDoc("classes", map("department_id", bca, "dept_code", "BCA", "department_name", "Bachelor of Computer Applications",
                    "semester", 6L, "division", "B", "academic_year", "2026-2027", "label", "BCA Sem 6 - B"));

            String f1 = createAccount("faculty@nexora.test", "Faculty@123", map("name", "Prof. Riya Shah", "role", "faculty",
                    "employeeCode", "FAC-1001", "departmentId", bca, "departmentName", "Bachelor of Computer Applications", "designation", "Assistant Professor"));
            String f2 = createAccount("faculty2@nexora.test", "Faculty@123", map("name", "Prof. Arjun Patel", "role", "faculty",
                    "employeeCode", "FAC-1002", "departmentId", bca, "departmentName", "Bachelor of Computer Applications", "designation", "Associate Professor"));
            String[][] students = {{"Aarav Mehta", "student@nexora.test"}, {"Diya Joshi", "student2@nexora.test"}, {"Kabir Desai", "student3@nexora.test"},
                    {"Meera Iyer", "student4@nexora.test"}, {"Vihaan Rao", "student5@nexora.test"}};
            for (int i = 0; i < students.length; i++) {
                createAccount(students[i][1], "Student@123", map("name", students[i][0], "role", "student",
                        "enrollmentNo", String.format(Locale.ROOT, "92300527%03d", i + 1), "classId", classA, "classLabel", "BCA Sem 6 - A",
                        "departmentName", "Bachelor of Computer Applications", "semester", 6L, "rollNo", (long) (i + 1)));
            }

            Object[][] subjects = {{"BCA601", "Mobile Application Development", f1, "Prof. Riya Shah"}, {"BCA602", "Information Security", f2, "Prof. Arjun Patel"},
                    {"BCA603", "Web Application Development (PHP)", f1, "Prof. Riya Shah"}, {"BCA604", "Cloud Computing", f2, "Prof. Arjun Patel"}};
            Object[][] slots = {{1L, "09:30", "10:30", "Lab 204"}, {2L, "10:30", "11:30", "Room 108"}, {3L, "11:45", "12:45", "Lab 204"}, {4L, "14:00", "15:00", "Room 310"}};
            for (int i = 0; i < subjects.length; i++) {
                String sid = addDoc("subjects", map("code", subjects[i][0], "name", subjects[i][1], "department_id", bca, "dept_code", "BCA", "semester", 6L));
                String aid = addDoc("allocations", map("subject_id", sid, "subject_code", subjects[i][0], "subject_name", subjects[i][1],
                        "faculty_id", subjects[i][2], "faculty_name", subjects[i][3], "academic_class_id", classA, "class_label", "BCA Sem 6 - A",
                        "academic_year", "2026-2027"));
                long day = (Long) slots[i][0];
                for (long d : new long[]{day, day + 2}) {
                    addDoc("timetables", map("subject_allocation_id", aid, "faculty_id", subjects[i][2], "subject_name", subjects[i][1],
                            "class_label", "BCA Sem 6 - A", "day_of_week", d, "start_time", slots[i][1], "end_time", slots[i][2], "room", slots[i][3]));
                }
            }
            await(db.document("meta/setup").set(map("done", true, "at", now())), 20);
            audit("setup.completed", null, null);
        } finally {
            auth.signOut();
            me = null;
        }
        return obj("message", "Setup complete. Sign in with admin@nexora.test / Admin@123, faculty@nexora.test / Faculty@123 or student@nexora.test / Student@123.");
    }

    /** Creates a Firebase sign-in account without signing the admin out (uses a second Firebase app). */
    private String createAccount(String email, String password, Map<String, Object> profile) throws Exception {
        FirebaseApp secondary;
        try {
            secondary = FirebaseApp.getInstance(SECONDARY);
        } catch (IllegalStateException e) {
            secondary = FirebaseApp.initializeApp(context, FirebaseApp.getInstance().getOptions(), SECONDARY);
        }
        FirebaseAuth sAuth = FirebaseAuth.getInstance(secondary);
        String newUid;
        try {
            await(sAuth.createUserWithEmailAndPassword(email, password), 25);
            newUid = sAuth.getCurrentUser().getUid();
        } catch (Exception e) {
            if (cause(e) instanceof FirebaseAuthUserCollisionException) {
                try {
                    await(sAuth.signInWithEmailAndPassword(email, password), 25);
                    newUid = sAuth.getCurrentUser().getUid();
                } catch (Exception again) {
                    throw new Err(409, "DUPLICATE", "The email " + email + " is already registered.");
                }
            } else {
                throw translate(e);
            }
        } finally {
            sAuth.signOut();
        }
        Map<String, Object> doc = new HashMap<>(profile);
        doc.put("email", email);
        doc.put("active", true);
        doc.put("approval", "approved");
        doc.put("registeredAt", now());
        await(db.collection("users").document(newUid).set(doc), 20);
        return newUid;
    }

    // =====================================================================
    // Student
    // =====================================================================

    private JsonElement student(String method, String[] p, JsonObject b) throws Exception {
        String r = p.length > 1 ? p[1] : "";
        switch (r) {
            case "dashboard": {
                JsonObject summary = studentSubjects();
                JsonArray alerts = new JsonArray();
                for (JsonElement e : summary.getAsJsonArray("subjects")) {
                    JsonObject s = e.getAsJsonObject();
                    if (s.get("shortage").getAsBoolean()) {
                        alerts.add(obj("subject", str(s, "subject_name"), "percentage", s.get("percentage"),
                                "message", "Attendance in " + str(s, "subject_name") + " is " + str(s, "percentage") + "%. Attend the next "
                                        + str(s, "classes_needed") + " classes to reach " + str(summary, "threshold") + "%."));
                    }
                }
                return obj("summary", summary, "alerts", alerts, "recent", new JsonArray());
            }
            case "subjects": return studentSubjects();
            case "history": return history();
            case "network-status": return proximityStatus();
            case "attendance":
                if (p.length > 2 && p[2].equals("mark") && method.equals("POST")) return mark(b);
                break;
            case "corrections":
                return method.equals("POST") ? requestCorrection(b) : myCorrections();
        }
        throw new Err(404, "HTTP_404", "Not found.");
    }

    private JsonObject proximityStatus() {
        return obj("verified", true, "driver", "bluetooth", "simulated", false,
                "message", "Keep Bluetooth and Location on. Your phone must be near your faculty's phone when you scan.");
    }

    private JsonObject studentSubjects() throws Exception {
        double threshold = Double.parseDouble(setting("attendance_shortage_threshold", "75"));
        String classId = str(me, "classId");
        List<JsonObject> sessions = jsons(query(db.collection("sessions").whereEqualTo("classId", classId)));
        Set<String> present = new HashSet<>();
        for (JsonObject r : jsons(query(db.collection("records").whereEqualTo("studentUid", uid())))) {
            String st = str(r, "status");
            if (st.equals("present") || st.equals("late")) present.add(str(r, "sessionId"));
        }
        JsonArray subjects = new JsonArray();
        long totalHeld = 0, totalAttended = 0;
        List<JsonObject> allocs = jsons(query(db.collection("allocations").whereEqualTo("academic_class_id", classId)));
        allocs.sort((x, y) -> str(x, "subject_code").compareTo(str(y, "subject_code")));
        for (JsonObject a : allocs) {
            long held = 0, attended = 0;
            for (JsonObject x : sessions) {
                if (!str(x, "allocationId").equals(str(a, "id")) || !"closed".equals(str(x, "status"))) continue;
                held++;
                if (present.contains(str(x, "id"))) attended++;
            }
            Double pct = held > 0 ? Math.round(attended * 1000.0 / held) / 10.0 : null;
            int needed = 0;
            if (pct != null && pct < threshold) {
                double t = threshold / 100;
                needed = (int) Math.ceil((t * held - attended) / (1 - t));
            }
            subjects.add(obj("allocation_id", str(a, "id"), "subject_code", str(a, "subject_code"), "subject_name", str(a, "subject_name"),
                    "faculty", str(a, "faculty_name"), "held", held, "attended", attended, "percentage", pct,
                    "shortage", pct != null && pct < threshold, "classes_needed", needed));
            totalHeld += held;
            totalAttended += attended;
        }
        return obj("threshold", (long) threshold, "overall", totalHeld > 0 ? Math.round(totalAttended * 1000.0 / totalHeld) / 10.0 : null,
                "held", totalHeld, "attended", totalAttended, "subjects", subjects);
    }

    private JsonElement history() throws Exception {
        List<JsonObject> sessions = jsons(query(db.collection("sessions").whereEqualTo("classId", str(me, "classId"))));
        sessions.sort((x, y) -> Long.compare(lng(y, "startedAt"), lng(x, "startedAt")));
        Map<String, JsonObject> records = byField(jsons(query(db.collection("records").whereEqualTo("studentUid", uid()))), "sessionId");
        Map<String, JsonObject> scans = byField(jsons(query(db.collection("scans").whereEqualTo("studentUid", uid()))), "sessionId");
        Map<String, JsonObject> corr = byField(jsons(query(db.collection("corrections").whereEqualTo("studentUid", uid()))), "sessionId");
        JsonArray data = new JsonArray();
        for (JsonObject x : sessions.subList(0, Math.min(100, sessions.size()))) {
            String sid = str(x, "id");
            JsonObject r = records.get(sid), sc = scans.get(sid), c = corr.get(sid);
            String status;
            if (r != null) status = str(r, "status");
            else if (sc != null && "pending".equals(str(sc, "status"))) status = "pending";
            else status = "open".equals(str(x, "status")) ? "open" : "absent";
            data.add(obj("session_id", sid, "subject", str(x, "subjectName"), "subject_code", str(x, "subjectCode"),
                    "date", iso(lng(x, "startedAt")), "session_status", str(x, "status"), "status", status,
                    "method", r == null ? null : str(r, "method"), "marked_at", r == null ? null : iso(lng(r, "markedAt")),
                    "correction", c == null ? JsonNull.INSTANCE : obj("status", str(c, "status"), "reason", str(c, "reason"), "decision_note", nul(c, "decisionNote"))));
        }
        return obj("data", data, "meta", obj("current_page", 1, "last_page", 1));
    }

    /**
     * Saves the student's scan. Works offline: the scan is queued and synced later.
     * Body: payload (QR text or 6-character code), ble {rssi, window, mac} or null.
     */
    private JsonElement mark(JsonObject b) throws Exception {
        String payload = req(b, "payload", "QR code").trim();
        JsonObject ble = b.has("ble") && b.get("ble").isJsonObject() ? b.getAsJsonObject("ble") : null;
        String sessionId, facultyUid, token = null, code = null, subject = "your lecture";
        long window;
        int range;

        if (payload.startsWith(QR_PREFIX + "|")) {
            String[] parts = payload.split("\\|");
            if (parts.length != 6) throw new Err(422, "INVALID_QR", "This is not a valid NEXORA attendance QR code.");
            sessionId = parts[1];
            facultyUid = parts[2];
            try {
                window = Long.parseLong(parts[3]);
                range = Integer.parseInt(parts[4]);
            } catch (NumberFormatException e) {
                throw new Err(422, "INVALID_QR", "This is not a valid NEXORA attendance QR code.");
            }
            token = parts[5];
            DocumentSnapshot x = getSoft(db.collection("sessions").document(sessionId));
            if (x != null && x.exists()) {
                JsonObject xs = json(x);
                subject = str(xs, "subjectName");
                if ("closed".equals(str(xs, "status"))) throw new Err(409, "SESSION_CLOSED", "Attendance for this lecture is closed.");
                if (!str(xs, "classId").equals(str(me, "classId"))) throw new Err(403, "NOT_ENROLLED", "You are not enrolled in this lecture.");
            }
        } else {
            code = payload.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
            if (code.length() != 6) throw new Err(422, "INVALID_QR", "Enter the 6-character code shown under the QR, or scan the QR.");
            List<JsonObject> open = jsons(query(db.collection("sessions").whereEqualTo("classId", str(me, "classId")).whereEqualTo("status", "open")));
            if (open.isEmpty()) throw new Err(404, "UNKNOWN_SESSION", "No open lecture found for your class. Scan the QR instead (typing the code needs internet).");
            open.sort((x, y) -> Long.compare(lng(y, "startedAt"), lng(x, "startedAt")));
            JsonObject x = open.get(0);
            sessionId = str(x, "id");
            facultyUid = str(x, "facultyUid");
            subject = str(x, "subjectName");
            range = (int) lng(x, "rangeMeters");
            window = QrCrypto.windowAt(anchors(x), lng(x, "intervalSeconds") * 1000L, now());
        }

        if (range > 0) {
            int needed = QrCrypto.rssiFor(range);
            if (ble == null) throw new Err(403, "OUT_OF_RANGE", "Your faculty's Bluetooth signal was not found. Turn on Bluetooth and Location, and stand near your faculty.");
            if (ble.get("rssi").getAsInt() < needed) {
                throw new Err(403, "OUT_OF_RANGE", "You seem to be too far from your faculty (signal " + ble.get("rssi").getAsInt() + " dBm). Move closer and scan again.");
            }
        }

        String docId = sessionId + "_" + uid();
        DocumentSnapshot existingRecord = getSoft(db.collection("records").document(docId));
        if (existingRecord != null && existingRecord.exists()) throw new Err(409, "ALREADY_MARKED", "Your attendance is already marked for this lecture.");
        DocumentSnapshot existingScan = getSoft(db.collection("scans").document(docId));
        if (existingScan != null && existingScan.exists()) {
            String st = existingScan.getString("status");
            if ("rejected".equals(st)) throw new Err(409, "ALREADY_SCANNED", "Your scan for this lecture was rejected: " + existingScan.getString("reason") + ". Ask your faculty to correct it.");
            throw new Err(409, "ALREADY_MARKED", "You already scanned for this lecture. It is waiting for your faculty's phone to confirm.");
        }

        Map<String, Object> scan = new HashMap<>();
        scan.put("sessionId", sessionId);
        scan.put("facultyUid", facultyUid);
        scan.put("studentUid", uid());
        scan.put("studentName", str(me, "name"));
        scan.put("enrollmentNo", str(me, "enrollmentNo"));
        scan.put("classId", str(me, "classId"));
        scan.put("window", window);
        scan.put("token", token);
        scan.put("code", code);
        scan.put("scannedAt", now());
        scan.put("status", "pending");
        if (ble != null) scan.put("ble", map("rssi", ble.get("rssi").getAsLong(), "window", ble.get("window").getAsLong(), "mac", ble.get("mac").getAsString()));
        else scan.put("ble", null);
        write(db.collection("scans").document(docId).set(scan));
        audit("attendance.scanned", "Session " + sessionId, null);

        return obj("message", "Scan saved.", "status", "pending", "subject", subject, "marked_at", iso(now()), "flagged", false,
                "network", proximityStatus());
    }

    private JsonElement myCorrections() throws Exception {
        List<JsonObject> list = jsons(query(db.collection("corrections").whereEqualTo("studentUid", uid())));
        list.sort((x, y) -> Long.compare(lng(y, "createdAt"), lng(x, "createdAt")));
        JsonArray out = new JsonArray();
        for (JsonObject c : list) {
            out.add(obj("id", str(c, "id"), "subject", str(c, "subjectName"), "date", iso(lng(c, "sessionStartedAt")), "reason", str(c, "reason"),
                    "status", str(c, "status"), "decision_note", nul(c, "decisionNote")));
        }
        return out;
    }

    private JsonElement requestCorrection(JsonObject b) throws Exception {
        String sid = req(b, "session_id", "Lecture");
        String reason = req(b, "reason", "Reason");
        if (reason.length() < 10) throw invalid("Explain the reason in at least 10 characters.");
        DocumentSnapshot d = get(db.collection("sessions").document(sid));
        if (!d.exists()) throw new Err(404, "HTTP_404", "Lecture not found.");
        JsonObject x = json(d);
        if (!str(x, "classId").equals(str(me, "classId"))) throw new Err(403, "FORBIDDEN", "You are not enrolled in this lecture.");
        if ("open".equals(str(x, "status"))) throw invalid("You can request a correction after the lecture is closed.");
        String docId = sid + "_" + uid();
        DocumentSnapshot existing = getSoft(db.collection("corrections").document(docId));
        if (existing != null && existing.exists()) throw new Err(409, "DUPLICATE", "You already submitted a correction request for this lecture.");
        write(db.collection("corrections").document(docId).set(map("sessionId", sid, "studentUid", uid(), "studentName", str(me, "name"),
                "enrollmentNo", str(me, "enrollmentNo"), "facultyUid", str(x, "facultyUid"), "subjectName", str(x, "subjectName"),
                "sessionStartedAt", lng(x, "startedAt"), "reason", reason, "status", "pending", "createdAt", now())));
        audit("correction.requested", "Session " + sid, null);
        return obj("message", "Correction request sent to your faculty.");
    }

    // =====================================================================
    // Faculty
    // =====================================================================

    private JsonElement faculty(String method, String[] p, Map<String, String> q, JsonObject b) throws Exception {
        String r = p.length > 1 ? p[1] : "";
        switch (r) {
            case "dashboard": return facultyDashboard();
            case "sessions": {
                if (p.length == 2) return method.equals("POST") ? startSession(b) : facultySessions();
                JsonObject x = ownSession(p[2]);
                if (p.length == 3) return sessionDetail(x);
                switch (p[3]) {
                    case "qr": return currentQr(x);
                    case "rotate": return rotate(x);
                    case "close": return closeSession(x);
                    case "manual": return manualMark(x, b);
                }
                break;
            }
            case "flags":
                if (p.length == 2) return flags(q);
                if (p.length == 4 && p[3].equals("review")) return reviewFlag(p[2], b);
                break;
            case "corrections":
                if (p.length == 2) return facultyCorrections(q);
                if (p.length == 4 && p[3].equals("review")) return reviewCorrection(p[2], b);
                break;
        }
        throw new Err(404, "HTTP_404", "Not found.");
    }

    private JsonElement facultyDashboard() throws Exception {
        verifyAllPending();
        long today = LocalDate.now().getDayOfWeek().getValue();
        List<JsonObject> allocs = jsons(query(db.collection("allocations").whereEqualTo("faculty_id", uid())));
        allocs.sort((x, y) -> str(x, "subject_code").compareTo(str(y, "subject_code")));
        List<JsonObject> timetables = jsons(query(db.collection("timetables").whereEqualTo("faculty_id", uid())));
        List<JsonObject> sessions = jsons(query(db.collection("sessions").whereEqualTo("facultyUid", uid())));
        JsonArray allocArr = new JsonArray(), todayArr = new JsonArray();
        List<JsonObject> todayRows = new ArrayList<>();
        Map<String, Long> classSizes = new HashMap<>();
        for (JsonObject a : allocs) {
            String aid = str(a, "id");
            List<JsonObject> tt = new ArrayList<>();
            for (JsonObject t : timetables) if (str(t, "subject_allocation_id").equals(aid)) tt.add(t);
            tt.sort((x, y) -> {
                int c = Long.compare(lng(x, "day_of_week"), lng(y, "day_of_week"));
                return c != 0 ? c : str(x, "start_time").compareTo(str(y, "start_time"));
            });
            JsonArray ttArr = new JsonArray();
            for (JsonObject t : tt) {
                ttArr.add(obj("id", str(t, "id"), "day_of_week", lng(t, "day_of_week"), "start_time", str(t, "start_time"),
                        "end_time", str(t, "end_time"), "room", nul(t, "room")));
                if (lng(t, "day_of_week") == today) {
                    todayRows.add(obj("allocation_id", aid, "timetable_id", str(t, "id"), "subject_name", str(a, "subject_name"),
                            "class", str(a, "class_label"), "start_time", str(t, "start_time"), "end_time", str(t, "end_time"), "room", nul(t, "room")));
                }
            }
            String classId = str(a, "academic_class_id");
            if (!classSizes.containsKey(classId)) classSizes.put(classId, (long) classStudents(classId).size());
            long held = 0;
            for (JsonObject x : sessions) if (str(x, "allocationId").equals(aid) && "closed".equals(str(x, "status"))) held++;
            allocArr.add(obj("id", aid, "subject_code", str(a, "subject_code"), "subject_name", str(a, "subject_name"), "class", str(a, "class_label"),
                    "students", classSizes.get(classId), "sessions_held", held, "timetable", ttArr));
        }
        todayRows.sort((x, y) -> str(x, "start_time").compareTo(str(y, "start_time")));
        for (JsonObject t : todayRows) todayArr.add(t);
        JsonObject open = null;
        for (JsonObject x : sessions) if ("open".equals(str(x, "status")) && (open == null || lng(x, "startedAt") > lng(open, "startedAt"))) open = x;
        long flags = query(db.collection("flags").whereEqualTo("facultyUid", uid()).whereEqualTo("status", "pending")).size();
        long corrections = query(db.collection("corrections").whereEqualTo("facultyUid", uid()).whereEqualTo("status", "pending")).size();
        return obj("allocations", allocArr, "today", todayArr,
                "open_session", open == null ? JsonNull.INSTANCE : obj("id", str(open, "id")),
                "pending_flags", flags, "pending_corrections", corrections,
                "qr_limits", obj("min", Long.parseLong(setting("qr_min_interval_seconds", "30")), "max", Long.parseLong(setting("qr_max_interval_seconds", "300"))));
    }

    private List<JsonObject> classStudents(String classId) throws Exception {
        List<JsonObject> list = jsons(query(db.collection("users").whereEqualTo("classId", classId).whereEqualTo("role", "student")
                .whereEqualTo("approval", "approved")));
        list.sort((x, y) -> {
            int c = Long.compare(lng(x, "rollNo"), lng(y, "rollNo"));
            return c != 0 ? c : str(x, "name").compareTo(str(y, "name"));
        });
        return list;
    }

    private JsonElement startSession(JsonObject b) throws Exception {
        long min = Long.parseLong(setting("qr_min_interval_seconds", "30")), max = Long.parseLong(setting("qr_max_interval_seconds", "300"));
        String allocId = req(b, "allocation_id", "Lecture");
        long interval = reqLong(b, "interval_seconds", "Refresh interval");
        if (interval < min || interval > max) throw invalid("The refresh interval must be between " + min + " and " + max + " seconds.");
        Long rangeL = optLong(b, "range_meters");
        int range = rangeL == null ? 10 : rangeL.intValue();
        DocumentSnapshot ad = get(db.collection("allocations").document(allocId));
        if (!ad.exists() || !uid().equals(ad.getString("faculty_id"))) throw new Err(403, "FORBIDDEN", "This subject is not assigned to you.");
        JsonObject a = json(ad);

        for (JsonObject o : jsons(query(db.collection("sessions").whereEqualTo("facultyUid", uid()).whereEqualTo("status", "open")))) {
            write(db.collection("sessions").document(str(o, "id")).update("status", "closed", "closedAt", now()));
            audit("session.auto_closed", "Session " + str(o, "id"), null);
        }

        DocumentReference ref = db.collection("sessions").document();
        String secret = QrCrypto.newSecret();
        long started = now();
        List<Map<String, Object>> anchors = new ArrayList<>();
        anchors.add(map("w", 0L, "at", started));
        write(ref.set(map("allocationId", allocId, "subjectName", str(a, "subject_name"), "subjectCode", str(a, "subject_code"),
                "classId", str(a, "academic_class_id"), "classLabel", str(a, "class_label"), "facultyUid", uid(), "facultyName", str(me, "name"),
                "timetableId", s(b, "timetable_id"), "room", s(b, "room"), "intervalSeconds", interval, "rangeMeters", (long) range,
                "status", "open", "startedAt", started, "closedAt", null, "anchors", anchors)));
        Prefs.saveSecret(ref.getId(), secret);
        write(db.collection("sessionSecrets").document(ref.getId()).set(map("facultyUid", uid(), "secret", secret)));
        audit("session.started", "Session " + ref.getId(), "{\"interval\":" + interval + ",\"range\":" + range + "}");
        return obj("id", ref.getId());
    }

    private JsonObject ownSession(String id) throws Exception {
        DocumentSnapshot d = get(db.collection("sessions").document(id));
        if (!d.exists()) throw new Err(404, "HTTP_404", "Session not found.");
        JsonObject x = json(d);
        if (!uid().equals(str(x, "facultyUid"))) throw new Err(403, "FORBIDDEN", "This is not your lecture.");
        return x;
    }

    private String secretOf(String sessionId) throws Exception {
        String s = Prefs.secret(sessionId);
        if (s != null) return s;
        DocumentSnapshot d = getSoft(db.collection("sessionSecrets").document(sessionId));
        if (d == null || !d.exists()) throw new Err(409, "NO_SECRET", "This session's secret is not on this phone yet. Connect to the internet once.");
        s = d.getString("secret");
        Prefs.saveSecret(sessionId, s);
        return s;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> anchors(JsonObject x) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (x.has("anchors") && x.get("anchors").isJsonArray()) {
            for (JsonElement e : x.getAsJsonArray("anchors")) {
                JsonObject a = e.getAsJsonObject();
                out.add(map("w", a.get("w").getAsLong(), "at", a.get("at").getAsLong()));
            }
        }
        if (out.isEmpty()) out.add(map("w", 0L, "at", lng(x, "startedAt")));
        return out;
    }

    private JsonObject sessionSummary(JsonObject x, long present) {
        return obj("id", str(x, "id"), "uuid", str(x, "id"), "subject_name", str(x, "subjectName"), "subject_code", str(x, "subjectCode"),
                "class", str(x, "classLabel"), "room", nul(x, "room"), "status", str(x, "status"), "interval_seconds", lng(x, "intervalSeconds"),
                "range_meters", lng(x, "rangeMeters"),
                "started_at", iso(lng(x, "startedAt")), "closed_at", has(x, "closedAt") ? iso(lng(x, "closedAt")) : null, "records_count", present);
    }

    private JsonElement facultySessions() throws Exception {
        verifyAllPending();
        List<JsonObject> sessions = jsons(query(db.collection("sessions").whereEqualTo("facultyUid", uid())));
        sessions.sort((x, y) -> Long.compare(lng(y, "startedAt"), lng(x, "startedAt")));
        Map<String, Long> counts = new HashMap<>();
        for (JsonObject r : jsons(query(db.collection("records").whereEqualTo("facultyUid", uid())))) {
            String st = str(r, "status");
            if (st.equals("present") || st.equals("late")) counts.merge(str(r, "sessionId"), 1L, Long::sum);
        }
        JsonArray data = new JsonArray();
        for (JsonObject x : sessions.subList(0, Math.min(100, sessions.size()))) data.add(sessionSummary(x, counts.getOrDefault(str(x, "id"), 0L)));
        return obj("data", data, "meta", obj("current_page", 1, "last_page", 1));
    }

    private JsonElement sessionDetail(JsonObject x) throws Exception {
        verifyPending(x);
        String sid = str(x, "id");
        Map<String, JsonObject> records = byField(jsons(query(db.collection("records").whereEqualTo("facultyUid", uid()).whereEqualTo("sessionId", sid))), "studentUid");
        Map<String, JsonObject> scans = byField(jsons(query(db.collection("scans").whereEqualTo("facultyUid", uid()).whereEqualTo("sessionId", sid))), "studentUid");
        Set<String> flagged = new HashSet<>();
        for (JsonObject f : jsons(query(db.collection("flags").whereEqualTo("facultyUid", uid()).whereEqualTo("sessionId", sid).whereEqualTo("status", "pending")))) {
            flagged.add(str(f, "studentUid"));
        }
        JsonArray list = new JsonArray();
        long present = 0;
        for (JsonObject s : classStudents(str(x, "classId"))) {
            String su = str(s, "id");
            JsonObject r = records.get(su), sc = scans.get(su);
            String status = r != null ? str(r, "status") : (sc != null && "pending".equals(str(sc, "status")) ? "pending" : "absent");
            if (status.equals("present") || status.equals("late")) present++;
            String method = r != null ? str(r, "method") : (sc != null ? "rejected".equals(str(sc, "status")) ? "rejected: " + str(sc, "reason") : "scan" : null);
            list.add(obj("student_id", su, "name", str(s, "name"), "enrollment_no", str(s, "enrollmentNo"), "roll_no", nul(s, "rollNo"),
                    "status", status, "method", method, "marked_at", r != null ? iso(lng(r, "markedAt")) : null,
                    "network_verified", r != null && bool(r, "bleVerified"), "flagged", flagged.contains(su)));
        }
        JsonObject out = sessionSummary(x, present);
        out.addProperty("present", present);
        out.addProperty("total", list.size());
        out.add("students", list);
        return out;
    }

    private JsonObject qrResponse(JsonObject x, String secret, long t) {
        List<Map<String, Object>> anchors = anchors(x);
        long intervalMs = lng(x, "intervalSeconds") * 1000L;
        long w = QrCrypto.windowAt(anchors, intervalMs, t);
        long start = QrCrypto.windowStart(anchors, intervalMs, t);
        String payload = QR_PREFIX + "|" + str(x, "id") + "|" + str(x, "facultyUid") + "|" + w + "|" + lng(x, "rangeMeters") + "|" + QrCrypto.token(secret, w);
        return obj("payload", payload, "short_code", QrCrypto.code(secret, w), "issued_at", iso(start), "expires_at", iso(start + intervalMs),
                "server_time", iso(t), "interval_seconds", lng(x, "intervalSeconds"),
                "ble_window", w, "ble_mac", QrCrypto.hex(QrCrypto.bleMac(secret, w)), "range_meters", lng(x, "rangeMeters"));
    }

    private JsonElement currentQr(JsonObject x) throws Exception {
        if (!"open".equals(str(x, "status"))) throw new Err(409, "SESSION_CLOSED", "This attendance session is closed.");
        return qrResponse(x, secretOf(str(x, "id")), now());
    }

    private JsonElement rotate(JsonObject x) throws Exception {
        if (!"open".equals(str(x, "status"))) throw new Err(409, "SESSION_CLOSED", "This attendance session is closed.");
        List<Map<String, Object>> anchors = anchors(x);
        long t = now();
        long next = QrCrypto.windowAt(anchors, lng(x, "intervalSeconds") * 1000L, t) + 1;
        anchors.add(map("w", next, "at", t));
        write(db.collection("sessions").document(str(x, "id")).update("anchors", anchors));
        JsonArray arr = new JsonArray();
        for (Map<String, Object> a : anchors) arr.add(obj("w", a.get("w"), "at", a.get("at")));
        x.add("anchors", arr);
        audit("session.qr_rotated_manually", "Session " + str(x, "id"), null);
        return qrResponse(x, secretOf(str(x, "id")), t);
    }

    private JsonElement closeSession(JsonObject x) throws Exception {
        verifyPending(x);
        if ("open".equals(str(x, "status"))) {
            write(db.collection("sessions").document(str(x, "id")).update("status", "closed", "closedAt", now()));
        }
        audit("session.closed", "Session " + str(x, "id"), null);
        return obj("message", "Attendance session closed. All QR codes for this lecture are now invalid.");
    }

    /** Verifies pending scans for every open or recent session of this faculty. */
    private void verifyAllPending() throws Exception {
        List<JsonObject> pending = jsons(query(db.collection("scans").whereEqualTo("facultyUid", uid()).whereEqualTo("status", "pending")));
        Set<String> sessionIds = new HashSet<>();
        for (JsonObject sc : pending) sessionIds.add(str(sc, "sessionId"));
        for (String sid : sessionIds) {
            DocumentSnapshot d = getSoft(db.collection("sessions").document(sid));
            if (d != null && d.exists()) verifyPending(json(d), filter(pending, "sessionId", sid));
        }
    }

    private void verifyPending(JsonObject x) throws Exception {
        verifyPending(x, jsons(query(db.collection("scans").whereEqualTo("facultyUid", uid()).whereEqualTo("sessionId", str(x, "id"))
                .whereEqualTo("status", "pending"))));
    }

    /**
     * The anti-cheating check. A scan becomes Present only if:
     * 1. the student belongs to the lecture's class,
     * 2. its window existed while the session was open,
     * 3. its QR token / code matches that window (needs the faculty's secret),
     * 4. it was scanned while that window was current (one window of clock drift allowed),
     * 5. Bluetooth: the faculty's beacon was heard for that window, strongly enough.
     */
    private void verifyPending(JsonObject x, List<JsonObject> scans) throws Exception {
        if (scans.isEmpty()) return;
        String secret;
        try {
            secret = secretOf(str(x, "id"));
        } catch (Err e) {
            return;
        }
        List<Map<String, Object>> anchors = anchors(x);
        long intervalMs = lng(x, "intervalSeconds") * 1000L;
        long end = has(x, "closedAt") ? lng(x, "closedAt") : now();
        long maxWindow = QrCrypto.windowAt(anchors, intervalMs, end);
        int range = (int) lng(x, "rangeMeters");
        String policy = setting("network_policy", "flag");

        for (JsonObject sc : scans) {
            String su = str(sc, "studentUid");
            String docId = str(x, "id") + "_" + su;
            long w = lng(sc, "window");
            String reason = null;

            DocumentSnapshot student = getSoft(db.collection("users").document(su));
            String classId = student != null && student.exists() ? student.getString("classId") : str(sc, "classId");
            if (!str(x, "classId").equals(classId)) reason = "Not enrolled in this class";
            else if (w < 0 || w > maxWindow) reason = "Code from outside the lecture time";
            else if (has(sc, "token") && !QrCrypto.token(secret, w).equals(str(sc, "token"))) reason = "QR code is not genuine";
            else if (has(sc, "code") && !QrCrypto.code(secret, w).equals(str(sc, "code"))) reason = "Typed code is wrong or expired";
            else if (!has(sc, "token") && !has(sc, "code")) reason = "No code in the scan";
            else {
                long scannedWindow = QrCrypto.windowAt(anchors, intervalMs, lng(sc, "scannedAt"));
                if (Math.abs(scannedWindow - w) > 1) reason = "Code had expired when it was scanned";
            }
            if (reason != null) {
                write(db.collection("scans").document(docId).update("status", "rejected", "reason", reason, "verifiedAt", now()));
                continue;
            }

            String bleProblem = null;
            boolean bleOk = false;
            if (range > 0) {
                JsonObject ble = sc.has("ble") && sc.get("ble").isJsonObject() ? sc.getAsJsonObject("ble") : null;
                if (ble == null) bleProblem = "No Bluetooth signal from the faculty phone";
                else {
                    long bw = ble.get("window").getAsLong();
                    if (Math.abs(bw - w) > 1) bleProblem = "Bluetooth signal was from a different moment";
                    else if (!QrCrypto.hex(QrCrypto.bleMac(secret, bw)).equalsIgnoreCase(ble.get("mac").getAsString())) bleProblem = "Bluetooth signal is not from this lecture";
                    else if (ble.get("rssi").getAsInt() < QrCrypto.rssiFor(range)) bleProblem = "Out of range (" + ble.get("rssi").getAsInt() + " dBm)";
                    else bleOk = true;
                }
            } else {
                bleOk = true;
            }

            if (bleProblem != null && "enforce".equals(policy)) {
                write(db.collection("scans").document(docId).update("status", "rejected", "reason", bleProblem, "verifiedAt", now()));
                continue;
            }
            write(db.collection("records").document(docId).set(map("sessionId", str(x, "id"), "allocationId", str(x, "allocationId"),
                    "classId", str(x, "classId"), "studentUid", su, "facultyUid", uid(), "status", "present", "method", "qr",
                    "bleVerified", bleOk, "markedAt", lng(sc, "scannedAt"))));
            write(db.collection("scans").document(docId).update("status", "accepted", "verifiedAt", now()));
            if (bleProblem != null) {
                write(db.collection("flags").document(docId).set(map("sessionId", str(x, "id"), "studentUid", su, "studentName", str(sc, "studentName"),
                        "enrollmentNo", str(sc, "enrollmentNo"), "facultyUid", uid(), "subjectName", str(x, "subjectName"),
                        "sessionStartedAt", lng(x, "startedAt"), "reason", bleProblem, "status", "pending", "createdAt", now())));
            }
        }
    }

    private JsonElement manualMark(JsonObject x, JsonObject b) throws Exception {
        String su = req(b, "student_id", "Student");
        String status = req(b, "status", "Status");
        if (!status.equals("present") && !status.equals("absent") && !status.equals("late")) throw invalid("Choose present, late or absent.");
        String reason = req(b, "reason", "Reason");
        if (reason.length() < 5) throw invalid("Enter a reason of at least 5 characters.");
        DocumentSnapshot s = get(db.collection("users").document(su));
        if (!s.exists() || !str(x, "classId").equals(s.getString("classId"))) throw invalid("Student is not in this class.");
        String docId = str(x, "id") + "_" + su;
        DocumentSnapshot old = getSoft(db.collection("records").document(docId));
        String from = old != null && old.exists() ? old.getString("status") : "absent";
        write(db.collection("records").document(docId).set(map("sessionId", str(x, "id"), "allocationId", str(x, "allocationId"),
                "classId", str(x, "classId"), "studentUid", su, "facultyUid", uid(), "status", status, "method", "manual",
                "bleVerified", false, "markedAt", old != null && old.exists() && old.getLong("markedAt") != null ? old.getLong("markedAt") : now())));
        audit("attendance.manual_correction", "Session " + str(x, "id"),
                "{\"student\":\"" + esc(s.getString("name")) + "\",\"from\":\"" + from + "\",\"to\":\"" + status + "\",\"reason\":\"" + esc(reason) + "\"}");
        return obj("message", "Attendance updated.", "status", status);
    }

    private JsonElement flags(Map<String, String> q) throws Exception {
        String st = q.getOrDefault("status", "pending");
        Query qq = db.collection("flags").whereEqualTo("facultyUid", uid());
        if (!"all".equals(st)) qq = qq.whereEqualTo("status", st);
        List<JsonObject> list = jsons(query(qq));
        list.sort((x, y) -> Long.compare(lng(y, "createdAt"), lng(x, "createdAt")));
        JsonArray out = new JsonArray();
        Map<String, JsonObject> people = new HashMap<>();
        for (JsonObject g : list) {
            JsonObject who = person(people, str(g, "studentUid"));
            out.add(obj("id", str(g, "id"), "student", who != null ? str(who, "name") : str(g, "studentName"),
                    "enrollment_no", who != null ? str(who, "enrollmentNo") : str(g, "enrollmentNo"), "subject", str(g, "subjectName"),
                    "date", iso(lng(g, "sessionStartedAt")), "reason", str(g, "reason"), "status", str(g, "status"), "review_note", nul(g, "reviewNote")));
        }
        return out;
    }

    /** The person's current profile (cached per request), so renamed students show their new name. */
    private JsonObject person(Map<String, JsonObject> cache, String uid) {
        if (uid == null || uid.isEmpty()) return null;
        if (cache.containsKey(uid)) return cache.get(uid);
        JsonObject o = null;
        try {
            DocumentSnapshot d = getSoft(db.collection("users").document(uid));
            if (d != null && d.exists()) o = json(d);
        } catch (Exception ignored) { }
        cache.put(uid, o);
        return o;
    }

    private JsonElement reviewFlag(String id, JsonObject b) throws Exception {
        String decision = req(b, "decision", "Decision");
        String note = req(b, "note", "Note");
        DocumentSnapshot d = get(db.collection("flags").document(id));
        if (!d.exists() || !uid().equals(d.getString("facultyUid"))) throw new Err(403, "FORBIDDEN", "This flag is not for your lecture.");
        if (!"pending".equals(d.getString("status"))) throw new Err(409, "HTTP_409", "This flag was already reviewed.");
        write(db.collection("flags").document(id).update("status", decision, "reviewNote", note, "reviewedAt", now(), "facultyUid", uid()));
        if ("rejected".equals(decision)) {
            write(db.collection("records").document(id).update("status", "absent", "method", "manual", "facultyUid", uid()));
        }
        audit("flag.reviewed", "Flag " + id, "{\"decision\":\"" + decision + "\"}");
        return obj("message", "rejected".equals(decision) ? "Attendance changed to absent." : "Attendance kept as present.");
    }

    private JsonElement facultyCorrections(Map<String, String> q) throws Exception {
        String st = q.getOrDefault("status", "pending");
        Query qq = db.collection("corrections").whereEqualTo("facultyUid", uid());
        if (!"all".equals(st)) qq = qq.whereEqualTo("status", st);
        List<JsonObject> list = jsons(query(qq));
        list.sort((x, y) -> Long.compare(lng(y, "createdAt"), lng(x, "createdAt")));
        JsonArray out = new JsonArray();
        Map<String, JsonObject> people = new HashMap<>();
        for (JsonObject c : list) {
            JsonObject who = person(people, str(c, "studentUid"));
            out.add(obj("id", str(c, "id"), "student", who != null ? str(who, "name") : str(c, "studentName"),
                    "enrollment_no", who != null ? str(who, "enrollmentNo") : str(c, "enrollmentNo"), "subject", str(c, "subjectName"),
                    "date", iso(lng(c, "sessionStartedAt")), "reason", str(c, "reason"), "status", str(c, "status"), "decision_note", nul(c, "decisionNote")));
        }
        return out;
    }

    private JsonElement reviewCorrection(String id, JsonObject b) throws Exception {
        String decision = req(b, "decision", "Decision");
        String note = req(b, "note", "Note");
        DocumentSnapshot d = get(db.collection("corrections").document(id));
        if (!d.exists() || !uid().equals(d.getString("facultyUid"))) throw new Err(403, "FORBIDDEN", "This request is not for your lecture.");
        if (!"pending".equals(d.getString("status"))) throw new Err(409, "HTTP_409", "This request was already reviewed.");
        write(db.collection("corrections").document(id).update("status", decision, "decisionNote", note, "reviewedAt", now(), "facultyUid", uid()));
        if ("approved".equals(decision)) {
            DocumentSnapshot x = get(db.collection("sessions").document(d.getString("sessionId")));
            write(db.collection("records").document(id).set(map("sessionId", d.getString("sessionId"), "allocationId", x.getString("allocationId"),
                    "classId", x.getString("classId"), "studentUid", d.getString("studentUid"), "facultyUid", uid(), "status", "present",
                    "method", "manual", "bleVerified", false, "markedAt", now())));
        }
        audit("correction.reviewed", "Correction " + id, "{\"decision\":\"" + decision + "\"}");
        return obj("message", "approved".equals(decision) ? "Marked present." : "Request rejected.");
    }

    private String report(String allocId) throws Exception {
        DocumentSnapshot ad = get(db.collection("allocations").document(allocId));
        if (!ad.exists() || !uid().equals(ad.getString("faculty_id"))) throw new Err(403, "FORBIDDEN", "This subject is not assigned to you.");
        JsonObject a = json(ad);
        List<JsonObject> sessions = new ArrayList<>();
        for (JsonObject x : jsons(query(db.collection("sessions").whereEqualTo("facultyUid", uid()).whereEqualTo("allocationId", allocId)))) {
            if ("closed".equals(str(x, "status"))) sessions.add(x);
        }
        sessions.sort((x, y) -> Long.compare(lng(x, "startedAt"), lng(y, "startedAt")));
        Map<String, String> status = new HashMap<>();
        for (JsonObject r : jsons(query(db.collection("records").whereEqualTo("facultyUid", uid()).whereEqualTo("allocationId", allocId)))) {
            status.put(str(r, "sessionId") + "_" + str(r, "studentUid"), str(r, "status"));
        }
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
        StringBuilder csv = new StringBuilder();
        csv.append(cell(str(a, "subject_code") + " " + str(a, "subject_name") + " - " + str(a, "class_label"))).append('\n');
        csv.append("Roll,Enrollment,Name");
        for (JsonObject x : sessions) csv.append(',').append(OffsetDateTime.ofInstant(Instant.ofEpochMilli(lng(x, "startedAt")), ZoneId.systemDefault()).format(fmt));
        csv.append(",Attended,Held,%\n");
        for (JsonObject s : classStudents(str(a, "academic_class_id"))) {
            csv.append(str(s, "rollNo")).append(',').append(cell(str(s, "enrollmentNo"))).append(',').append(cell(str(s, "name")));
            int attended = 0;
            for (JsonObject x : sessions) {
                String st = status.getOrDefault(str(x, "id") + "_" + str(s, "id"), "absent");
                csv.append(',').append(Character.toUpperCase(st.charAt(0)));
                if (st.equals("present") || st.equals("late")) attended++;
            }
            int held = sessions.size();
            csv.append(',').append(attended).append(',').append(held).append(',')
                    .append(held == 0 ? "" : String.valueOf(Math.round(attended * 1000.0 / held) / 10.0)).append('\n');
        }
        audit("report.exported", "Allocation " + allocId, null);
        return csv.toString();
    }

    private static String cell(String s) { return "\"" + s.replace("\"", "\"\"") + "\""; }

    // =====================================================================
    // Admin
    // =====================================================================

    private JsonElement admin(String method, String[] p, Map<String, String> q, JsonObject b) throws Exception {
        String r = p.length > 1 ? p[1] : "";
        switch (r) {
            case "dashboard": return adminDashboard();
            case "settings": return method.equals("PUT") ? updateSettings(b) : settings();
            case "audit-logs": return auditLogs();
            case "registrations":
                if (p.length == 2) return registrations(q);
                if (p.length == 4 && p[3].equals("approve")) return decideRegistration(p[2], true, b);
                if (p.length == 4 && p[3].equals("reject")) return decideRegistration(p[2], false, b);
                break;
            case "users":
                if (p.length == 2) return method.equals("POST") ? saveUser(null, b) : users(q);
                if (p.length == 3 && method.equals("PUT")) return saveUser(p[2], b);
                if (p.length == 4 && p[3].equals("toggle-active")) return toggleActive(p[2]);
                break;
            case "departments": case "classes": case "subjects": case "allocations": case "timetables":
                if (p.length == 2) return method.equals("POST") ? saveResource(r, null, b) : listResource(r);
                if (p.length == 3 && method.equals("PUT")) return saveResource(r, p[2], b);
                if (p.length == 3 && method.equals("DELETE")) return deleteResource(r, p[2]);
                break;
            case "network":
                throw new Err(404, "HTTP_404", "Proximity is checked with Bluetooth; there is no network setup in this version.");
            case "demo-data":
                if (method.equals("POST")) return DemoData.load(this);
                break;
        }
        throw new Err(404, "HTTP_404", "Not found.");
    }

    private JsonElement adminDashboard() throws Exception {
        List<JsonObject> users = jsons(query(db.collection("users")));
        repairNames(users);
        List<JsonObject> sessions = jsons(query(db.collection("sessions")));
        List<JsonObject> records = jsons(query(db.collection("records")));
        Map<String, Long> classSize = new HashMap<>();
        long students = 0, faculty = 0, pendingRegs = 0;
        for (JsonObject u : users) {
            String ap = str(u, "approval");
            if ("pending".equals(ap)) pendingRegs++;
            if (!"approved".equals(ap)) continue;
            if ("student".equals(str(u, "role"))) { students++; classSize.merge(str(u, "classId"), 1L, Long::sum); }
            if ("faculty".equals(str(u, "role"))) faculty++;
        }
        Map<String, JsonObject> sessionById = new HashMap<>();
        for (JsonObject x : sessions) sessionById.put(str(x, "id"), x);
        long expected = 0, attended = 0;
        for (JsonObject x : sessions) if ("closed".equals(str(x, "status"))) expected += classSize.getOrDefault(str(x, "classId"), 0L);
        for (JsonObject r : records) {
            JsonObject x = sessionById.get(str(r, "sessionId"));
            String st = str(r, "status");
            if (x != null && "closed".equals(str(x, "status")) && (st.equals("present") || st.equals("late"))) attended++;
        }
        ZoneId zone = ZoneId.systemDefault();
        JsonArray trend = new JsonArray();
        for (int back = 6; back >= 0; back--) {
            LocalDate day = LocalDate.now().minusDays(back);
            long from = day.atStartOfDay(zone).toInstant().toEpochMilli(), to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            long n = 0, exp = 0, pres = 0;
            Set<String> ids = new HashSet<>();
            for (JsonObject x : sessions) {
                long t = lng(x, "startedAt");
                if (t >= from && t < to) { n++; exp += classSize.getOrDefault(str(x, "classId"), 0L); ids.add(str(x, "id")); }
            }
            for (JsonObject r : records) {
                String st = str(r, "status");
                if (ids.contains(str(r, "sessionId")) && (st.equals("present") || st.equals("late"))) pres++;
            }
            trend.add(obj("date", day.toString(), "percentage", exp > 0 ? Math.round(pres * 1000.0 / exp) / 10.0 : null, "sessions", n));
        }
        long todayStart = LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli();
        long today = 0, open = 0;
        for (JsonObject x : sessions) { if (lng(x, "startedAt") >= todayStart) today++; if ("open".equals(str(x, "status"))) open++; }
        long flags = query(db.collection("flags").whereEqualTo("status", "pending")).size();
        return obj("counts", obj("students", students, "faculty", faculty,
                        "departments", (long) query(db.collection("departments")).size(), "subjects", (long) query(db.collection("subjects")).size(),
                        "sessions_today", today, "open_sessions", open, "pending_flags", flags, "pending_registrations", pendingRegs),
                "average_attendance", expected > 0 ? Math.round(attended * 1000.0 / expected) / 10.0 : null,
                "trend", trend,
                "network", obj("name", "Bluetooth proximity", "driver", "bluetooth", "production_ready", true),
                "settings", settings());
    }

    private JsonObject settings() throws Exception {
        JsonObject o = new JsonObject();
        o.addProperty("qr_min_interval_seconds", setting("qr_min_interval_seconds", "30"));
        o.addProperty("qr_max_interval_seconds", setting("qr_max_interval_seconds", "300"));
        o.addProperty("attendance_shortage_threshold", setting("attendance_shortage_threshold", "75"));
        o.addProperty("network_policy", setting("network_policy", "flag"));
        return o;
    }

    private JsonElement updateSettings(JsonObject b) throws Exception {
        long min = reqLong(b, "qr_min_interval_seconds", "Minimum interval");
        long max = reqLong(b, "qr_max_interval_seconds", "Maximum interval");
        long th = reqLong(b, "attendance_shortage_threshold", "Shortage %");
        String policy = req(b, "network_policy", "Out-of-range policy");
        if (min < 10 || min > 3600) throw invalid("Minimum interval must be between 10 and 3600 seconds.");
        if (max < min || max > 3600) throw invalid("Maximum interval must be at least the minimum and at most 3600 seconds.");
        if (th < 1 || th > 100) throw invalid("Shortage % must be between 1 and 100.");
        write(db.document("settings/app").set(map("qr_min_interval_seconds", String.valueOf(min), "qr_max_interval_seconds", String.valueOf(max),
                "attendance_shortage_threshold", String.valueOf(th), "network_policy", policy.equals("enforce") ? "enforce" : "flag")));
        audit("settings.updated", null, null);
        return settings();
    }

    private JsonElement auditLogs() throws Exception {
        JsonArray data = new JsonArray();
        for (JsonObject l : jsons(query(db.collection("audit").orderBy("at", Query.Direction.DESCENDING).limit(200)))) {
            JsonObject row = obj("id", str(l, "id"), "action", str(l, "action"), "user", nul(l, "name"), "role", nul(l, "role"),
                    "entity", nul(l, "entity"), "ip", nul(l, "device"), "created_at", iso(lng(l, "at")));
            row.add("meta", has(l, "meta") ? com.google.gson.JsonParser.parseString(str(l, "meta")) : JsonNull.INSTANCE);
            data.add(row);
        }
        return obj("data", data, "meta", obj("current_page", 1, "last_page", 1));
    }

    private JsonElement registrations(Map<String, String> q) throws Exception {
        String st = q.getOrDefault("status", "pending");
        Query qq = "all".equals(st) ? db.collection("users").whereIn("approval", Arrays.asList("pending", "rejected"))
                : db.collection("users").whereEqualTo("approval", st);
        List<JsonObject> list = jsons(query(qq));
        list.sort((x, y) -> Long.compare(lng(y, "registeredAt"), lng(x, "registeredAt")));
        JsonArray out = new JsonArray();
        for (JsonObject u : list) {
            JsonObject row = userRow(u);
            row.addProperty("approval", str(u, "approval"));
            row.add("approval_note", nul(u, "approvalNote"));
            row.add("registered_at", has(u, "registeredAt") ? new JsonPrimitive(iso(lng(u, "registeredAt"))) : JsonNull.INSTANCE);
            out.add(row);
        }
        return out;
    }

    private JsonElement decideRegistration(String id, boolean approve, JsonObject b) throws Exception {
        DocumentSnapshot d = get(db.collection("users").document(id));
        if (!d.exists()) throw new Err(404, "HTTP_404", "Registration not found.");
        if (!"pending".equals(d.getString("approval"))) throw new Err(409, "HTTP_409", "This registration was already reviewed.");
        String note = s(b, "note");
        if (!approve && (note == null || note.length() < 3)) throw invalid("Give a reason for rejecting (at least 3 characters).");
        write(db.collection("users").document(id).update("approval", approve ? "approved" : "rejected", "active", approve,
                "approvalNote", note, "reviewedBy", uid(), "reviewedAt", now()));
        audit(approve ? "registration.approved" : "registration.rejected", "User " + d.getString("name"), null);
        return obj("message", approve ? d.getString("name") + " can now sign in." : "Registration rejected.");
    }

    private JsonObject userRow(JsonObject u) {
        JsonObject row = obj("id", str(u, "id"), "name", str(u, "name"), "email", str(u, "email"), "role", str(u, "role"), "phone", nul(u, "phone"),
                "is_active", bool(u, "active"), "last_login_at", has(u, "lastLoginAt") ? iso(lng(u, "lastLoginAt")) : null);
        row.add("student", "student".equals(str(u, "role")) ? obj("id", str(u, "id"), "enrollment_no", str(u, "enrollmentNo"), "roll_no", nul(u, "rollNo"),
                "academic_class_id", str(u, "classId"), "class", str(u, "classLabel")) : JsonNull.INSTANCE);
        row.add("faculty", "faculty".equals(str(u, "role")) ? obj("id", str(u, "id"), "employee_code", str(u, "employeeCode"),
                "department_id", str(u, "departmentId"), "department", str(u, "departmentName"), "designation", nul(u, "designation")) : JsonNull.INSTANCE);
        return row;
    }

    private JsonElement users(Map<String, String> q) throws Exception {
        Query qq = db.collection("users").whereEqualTo("approval", "approved");
        if (q.get("role") != null) qq = qq.whereEqualTo("role", q.get("role"));
        String search = q.get("q") == null ? null : q.get("q").toLowerCase(Locale.ROOT);
        List<JsonObject> list = jsons(query(qq));
        list.sort((x, y) -> str(x, "name").compareToIgnoreCase(str(y, "name")));
        JsonArray out = new JsonArray();
        for (JsonObject u : list) {
            if (search != null && !search.isEmpty() && !str(u, "name").toLowerCase(Locale.ROOT).contains(search)
                    && !str(u, "email").toLowerCase(Locale.ROOT).contains(search)) continue;
            out.add(userRow(u));
        }
        return out;
    }

    private JsonElement saveUser(String id, JsonObject b) throws Exception {
        DocumentSnapshot existing = id == null ? null : get(db.collection("users").document(id));
        if (id != null && !existing.exists()) throw new Err(404, "HTTP_404", "User not found.");
        String role = existing != null ? existing.getString("role") : req(b, "role", "Role");
        String name = req(b, "name", "Full name");
        String email = req(b, "email", "Email").toLowerCase(Locale.ROOT);
        String password = s(b, "password");
        if (existing != null && password != null) {
            throw invalid("For security, a password can only be changed by its owner (Profile → Change password).");
        }
        if (existing != null && !email.equalsIgnoreCase(existing.getString("email"))) {
            throw invalid("The sign-in email can't be changed here. Create a new account instead.");
        }
        Map<String, Object> doc = new HashMap<>();
        doc.put("name", name);
        doc.put("role", role);
        doc.put("phone", s(b, "phone"));
        if (role.equals("student")) {
            String classId = req(b, "academic_class_id", "Class");
            DocumentSnapshot c = get(db.collection("classes").document(classId));
            if (!c.exists()) throw invalid("Choose a class.");
            doc.put("enrollmentNo", req(b, "enrollment_no", "Enrollment number"));
            doc.put("classId", classId);
            doc.put("classLabel", c.getString("label"));
            doc.put("departmentName", c.getString("department_name"));
            doc.put("semester", c.getLong("semester"));
            doc.put("rollNo", optLong(b, "roll_no"));
        } else if (role.equals("faculty")) {
            String deptId = req(b, "department_id", "Department");
            DocumentSnapshot d = get(db.collection("departments").document(deptId));
            if (!d.exists()) throw invalid("Choose a department.");
            doc.put("employeeCode", req(b, "employee_code", "Employee code"));
            doc.put("departmentId", deptId);
            doc.put("departmentName", d.getString("name"));
            doc.put("designation", s(b, "designation"));
        }
        String uidSaved;
        if (existing == null) {
            if (password == null || password.length() < 8) throw invalid("Password must be at least 8 characters.");
            uidSaved = createAccount(email, password, doc);
            audit("admin.user.created", "User " + name, null);
        } else {
            uidSaved = id;
            write(db.collection("users").document(id).update(doc));
            // Names are copied into other documents for fast screens; keep those copies in step.
            // Always done, even if the name looks unchanged: an older copy may still be out of date.
            if (role.equals("faculty")) {
                cascade(db.collection("allocations").whereEqualTo("faculty_id", id), map("faculty_name", name));
                cascadeSoft(db.collection("sessions").whereEqualTo("facultyUid", id), map("facultyName", name));
            }
            if (role.equals("student")) {
                Map<String, Object> copy = map("studentName", name, "enrollmentNo", doc.get("enrollmentNo"));
                for (String c : new String[]{"flags", "corrections", "scans"}) {
                    cascadeSoft(db.collection(c).whereEqualTo("studentUid", id), copy);
                }
            }
            audit("admin.user.updated", "User " + name, null);
        }
        return userRow(json(get(db.collection("users").document(uidSaved))));
    }

    private JsonElement toggleActive(String id) throws Exception {
        if (id.equals(uid())) throw invalid("You cannot deactivate your own account.");
        DocumentSnapshot d = get(db.collection("users").document(id));
        if (!d.exists()) throw new Err(404, "HTTP_404", "User not found.");
        boolean active = !Boolean.TRUE.equals(d.getBoolean("active"));
        write(db.collection("users").document(id).update("active", active));
        audit(active ? "admin.user.activated" : "admin.user.deactivated", "User " + d.getString("name"), null);
        return userRow(json(get(db.collection("users").document(id))));
    }

    private JsonElement listResource(String r) throws Exception {
        List<JsonObject> list = jsons(query(db.collection(r)));
        Map<String, JsonObject> depts = new HashMap<>();
        if (r.equals("classes") || r.equals("subjects")) for (JsonObject d : jsons(query(db.collection("departments")))) depts.put(str(d, "id"), d);
        Map<String, JsonObject> allocs = new HashMap<>();
        if (r.equals("timetables")) for (JsonObject a : jsons(query(db.collection("allocations")))) allocs.put(str(a, "id"), a);
        JsonArray out = new JsonArray();
        switch (r) {
            case "departments":
                list.sort((x, y) -> str(x, "code").compareTo(str(y, "code")));
                break;
            case "classes":
                list.sort((x, y) -> str(x, "label").compareTo(str(y, "label")));
                for (JsonObject c : list) c.add("department", depts.getOrDefault(str(c, "department_id"), new JsonObject()));
                break;
            case "subjects":
                list.sort((x, y) -> str(x, "code").compareTo(str(y, "code")));
                for (JsonObject s : list) s.add("department", depts.getOrDefault(str(s, "department_id"), new JsonObject()));
                break;
            case "allocations":
                list.sort((x, y) -> str(x, "subject_code").compareTo(str(y, "subject_code")));
                for (JsonObject a : list) allocationShape(a);
                break;
            case "timetables":
                list.sort((x, y) -> {
                    int c = Long.compare(lng(x, "day_of_week"), lng(y, "day_of_week"));
                    return c != 0 ? c : str(x, "start_time").compareTo(str(y, "start_time"));
                });
                for (JsonObject t : list) {
                    JsonObject a = allocs.get(str(t, "subject_allocation_id"));
                    t.add("allocation", a == null ? obj("subject", obj("name", str(t, "subject_name"))) : allocationShape(a));
                }
                break;
        }
        for (JsonObject o : list) out.add(o);
        return out;
    }

    private JsonObject allocationShape(JsonObject a) {
        a.add("subject", obj("id", str(a, "subject_id"), "code", str(a, "subject_code"), "name", str(a, "subject_name")));
        a.add("faculty", obj("id", str(a, "faculty_id"), "user", obj("name", str(a, "faculty_name"))));
        a.add("academic_class", obj("id", str(a, "academic_class_id"), "label", str(a, "class_label"), "academic_year", str(a, "academic_year")));
        return a;
    }

    private JsonElement saveResource(String r, String id, JsonObject b) throws Exception {
        Map<String, Object> doc;
        switch (r) {
            case "departments":
                doc = map("code", req(b, "code", "Code").toUpperCase(Locale.ROOT), "name", req(b, "name", "Name"));
                if (duplicate("departments", "code", (String) doc.get("code"), id)) throw new Err(409, "DUPLICATE", "A department with this code already exists.");
                break;
            case "classes": {
                String year = req(b, "academic_year", "Academic year");
                if (!year.matches("^\\d{4}-\\d{4}$")) throw invalid("Academic year must look like 2026-2027.");
                String deptId = req(b, "department_id", "Department");
                DocumentSnapshot d = get(db.collection("departments").document(deptId));
                if (!d.exists()) throw invalid("Choose a department.");
                long sem = range(reqLong(b, "semester", "Semester"), 1, 12, "Semester");
                String div = req(b, "division", "Division").toUpperCase(Locale.ROOT);
                doc = map("department_id", deptId, "dept_code", d.getString("code"), "department_name", d.getString("name"), "semester", sem,
                        "division", div, "academic_year", year, "label", d.getString("code") + " Sem " + sem + " - " + div);
                break;
            }
            case "subjects": {
                String deptId = req(b, "department_id", "Department");
                DocumentSnapshot d = get(db.collection("departments").document(deptId));
                if (!d.exists()) throw invalid("Choose a department.");
                doc = map("code", req(b, "code", "Subject code").toUpperCase(Locale.ROOT), "name", req(b, "name", "Subject name"),
                        "department_id", deptId, "dept_code", d.getString("code"), "semester", range(reqLong(b, "semester", "Semester"), 1, 12, "Semester"));
                if (duplicate("subjects", "code", (String) doc.get("code"), id)) throw new Err(409, "DUPLICATE", "A subject with this code already exists.");
                break;
            }
            case "allocations": {
                DocumentSnapshot s = get(db.collection("subjects").document(req(b, "subject_id", "Subject")));
                DocumentSnapshot f = get(db.collection("users").document(req(b, "faculty_id", "Faculty")));
                DocumentSnapshot c = get(db.collection("classes").document(req(b, "academic_class_id", "Class")));
                if (!s.exists() || !f.exists() || !c.exists() || !"faculty".equals(f.getString("role"))) throw invalid("Choose a subject, a faculty member and a class.");
                doc = map("subject_id", s.getId(), "subject_code", s.getString("code"), "subject_name", s.getString("name"),
                        "faculty_id", f.getId(), "faculty_name", f.getString("name"), "academic_class_id", c.getId(),
                        "class_label", c.getString("label"), "academic_year", c.getString("academic_year"));
                for (JsonObject other : jsons(query(db.collection("allocations").whereEqualTo("subject_id", s.getId()).whereEqualTo("academic_class_id", c.getId())))) {
                    if (!str(other, "id").equals(id)) throw new Err(409, "DUPLICATE", "This subject is already allocated for that class.");
                }
                break;
            }
            default: {
                String start = req(b, "start_time", "Start time"), end = req(b, "end_time", "End time");
                if (!start.matches("^\\d{2}:\\d{2}$") || !end.matches("^\\d{2}:\\d{2}$")) throw invalid("Times must be in HH:MM format.");
                if (end.compareTo(start) <= 0) throw invalid("End time must be after the start time.");
                DocumentSnapshot a = get(db.collection("allocations").document(req(b, "subject_allocation_id", "Subject allocation")));
                if (!a.exists()) throw invalid("Choose a subject allocation.");
                doc = map("subject_allocation_id", a.getId(), "faculty_id", a.getString("faculty_id"), "subject_name", a.getString("subject_name"),
                        "class_label", a.getString("class_label"), "day_of_week", range(reqLong(b, "day_of_week", "Day"), 1, 7, "Day"),
                        "start_time", start, "end_time", end, "room", s(b, "room"));
            }
        }
        String saved;
        if (id == null) saved = addDoc(r, doc);
        else {
            saved = id;
            DocumentSnapshot before = getSoft(db.collection(r).document(id));
            write(db.collection(r).document(id).set(doc));
            if (before != null && before.exists()) cascadeResource(r, id, doc);
        }
        audit("admin." + r + (id == null ? ".created" : ".updated"), r + " " + saved, null);
        return obj("id", saved);
    }

    /** Updates every document matched by the query with the same fields (in batches of up to 450). */
    void cascade(Query q, Map<String, Object> fields) throws Exception {
        Batcher b = new Batcher();
        for (DocumentSnapshot d : query(q)) b.update(d.getReference(), fields);
        b.flush();
    }

    /** For past lectures: if the published rules don't allow it yet, the rest of the save must still succeed. */
    private void cascadeSoft(Query q, Map<String, Object> fields) {
        try { cascade(q, fields); } catch (Exception ignored) { }
    }

    /**
     * Repairs subject allocations whose copied faculty or subject name no longer matches the original.
     * Runs when the admin's home page loads, so names left over from earlier versions fix themselves.
     */
    private void repairNames(List<JsonObject> users) {
        try {
            Map<String, JsonObject> people = byField(users, "id"), subjects = byField(jsons(query(db.collection("subjects"))), "id");
            Batcher batch = new Batcher();
            for (JsonObject a : jsons(query(db.collection("allocations")))) {
                Map<String, Object> fix = new HashMap<>();
                JsonObject f = people.get(str(a, "faculty_id")), sub = subjects.get(str(a, "subject_id"));
                if (f != null && !str(f, "name").equals(str(a, "faculty_name"))) fix.put("faculty_name", str(f, "name"));
                if (sub != null && !str(sub, "name").equals(str(a, "subject_name"))) fix.put("subject_name", str(sub, "name"));
                if (!fix.isEmpty()) batch.update(db.collection("allocations").document(str(a, "id")), fix);
            }
            batch.flush();
        } catch (Exception ignored) { // offline: tried again next time
        }
    }

    /** After an admin edits a department, class, subject or allocation, refresh the names copied elsewhere. */
    private void cascadeResource(String r, String id, Map<String, Object> now) throws Exception {
        switch (r) {
            case "departments":
                {
                    cascade(db.collection("classes").whereEqualTo("department_id", id), map("department_name", now.get("name"), "dept_code", now.get("code")));
                    cascade(db.collection("subjects").whereEqualTo("department_id", id), map("dept_code", now.get("code")));
                    cascade(db.collection("users").whereEqualTo("departmentId", id), map("departmentName", now.get("name")));
                }
                break;
            case "classes": {
                String label = (String) now.get("label");
                {
                    cascade(db.collection("users").whereEqualTo("classId", id), map("classLabel", label, "departmentName", now.get("department_name")));
                    cascade(db.collection("allocations").whereEqualTo("academic_class_id", id), map("class_label", label));
                    cascadeSoft(db.collection("sessions").whereEqualTo("classId", id), map("classLabel", label));
                    for (JsonObject a : jsons(query(db.collection("allocations").whereEqualTo("academic_class_id", id)))) {
                        cascade(db.collection("timetables").whereEqualTo("subject_allocation_id", str(a, "id")), map("class_label", label));
                    }
                }
                break;
            }
            case "subjects":
                {
                    for (JsonObject a : jsons(query(db.collection("allocations").whereEqualTo("subject_id", id)))) {
                        String aid = str(a, "id");
                        write(db.collection("allocations").document(aid).update("subject_name", now.get("name"), "subject_code", now.get("code")));
                        cascade(db.collection("timetables").whereEqualTo("subject_allocation_id", aid), map("subject_name", now.get("name")));
                        cascadeSoft(db.collection("sessions").whereEqualTo("allocationId", aid), map("subjectName", now.get("name"), "subjectCode", now.get("code")));
                    }
                }
                break;
            case "allocations":
                cascade(db.collection("timetables").whereEqualTo("subject_allocation_id", id),
                        map("faculty_id", now.get("faculty_id"), "subject_name", now.get("subject_name"), "class_label", now.get("class_label")));
                break;
        }
    }

    /** Groups many writes into Firestore batches (max 500 operations each). */
    final class Batcher {
        private WriteBatch batch = db.batch();
        private int n;
        int total;

        void set(DocumentReference r, Map<String, Object> m) throws Exception { batch.set(r, m); bump(); }

        void update(DocumentReference r, Map<String, Object> m) throws Exception { batch.update(r, m); bump(); }

        private void bump() throws Exception { n++; total++; if (n >= 450) flush(); }

        void flush() throws Exception {
            if (n == 0) return;
            await(batch.commit(), 60);
            batch = db.batch();
            n = 0;
        }
    }

    // Small accessors for DemoData (same package)
    FirebaseFirestore firestore() { return db; }
    List<DocumentSnapshot> runQuery(Query q) throws Exception { return query(q); }
    DocumentSnapshot getDoc(DocumentReference r) throws Exception { return get(r); }
    void setDoc(DocumentReference r, Map<String, Object> m) throws Exception { await(r.set(m), 30); }
    void log(String action, String entity) { audit(action, entity, null); }

    private boolean duplicate(String coll, String field, String value, String exceptId) throws Exception {
        for (JsonObject o : jsons(query(db.collection(coll).whereEqualTo(field, value)))) if (!str(o, "id").equals(exceptId)) return true;
        return false;
    }

    private JsonElement deleteResource(String r, String id) throws Exception {
        String[][] uses = {
                {"departments", "classes", "department_id"}, {"departments", "subjects", "department_id"},
                {"classes", "allocations", "academic_class_id"}, {"classes", "users", "classId"},
                {"subjects", "allocations", "subject_id"}, {"allocations", "sessions", "allocationId"},
                {"allocations", "timetables", "subject_allocation_id"}};
        for (String[] u : uses) {
            if (u[0].equals(r) && !query(db.collection(u[1]).whereEqualTo(u[2], id).limit(1)).isEmpty()) {
                throw new Err(409, "IN_USE", "This record is in use (" + u[1] + ") and cannot be deleted.");
            }
        }
        write(db.collection(r).document(id).delete());
        audit("admin." + r + ".deleted", r + " " + id, null);
        return obj("message", "Deleted.");
    }

    // =====================================================================
    // Helpers: Firestore
    // =====================================================================

    private static <T> T await(Task<T> task, int seconds) throws Exception {
        return Tasks.await(task, seconds, TimeUnit.SECONDS);
    }

    private DocumentSnapshot get(DocumentReference ref) throws Exception {
        return await(ref.get(), 20);
    }

    /** Like get(), but returns null instead of failing when offline and not cached. */
    private DocumentSnapshot getSoft(DocumentReference ref) {
        try {
            return await(ref.get(), 15);
        } catch (Exception e) {
            return null;
        }
    }

    private List<DocumentSnapshot> query(Query q) throws Exception {
        return await(q.get(), 20).getDocuments();
    }

    /** Writes go to the phone's cache at once and sync later; wait briefly only to catch permission errors. */
    private void write(Task<?> task) throws Exception {
        try {
            Tasks.await(task, 3, TimeUnit.SECONDS);
        } catch (TimeoutException offline) {
            // Queued; Firestore will send it when the phone is online.
        } catch (ExecutionException e) {
            throw translate(e);
        }
    }

    private String addDoc(String collection, Map<String, Object> data) throws Exception {
        DocumentReference ref = db.collection(collection).document();
        write(ref.set(data));
        return ref.getId();
    }

    private String setting(String key, String def) throws Exception {
        DocumentSnapshot d = getSoft(db.document("settings/app"));
        if (d == null || !d.exists() || d.getString(key) == null) return def;
        return d.getString(key);
    }

    private void audit(String action, String entity, String metaJson) {
        try {
            Map<String, Object> m = map("action", action, "entity", entity, "meta", metaJson, "at", now(), "device", android.os.Build.MODEL);
            if (me != null) {
                m.put("uid", str(me, "id"));
                m.put("name", str(me, "name"));
                m.put("role", str(me, "role"));
            }
            db.collection("audit").document().set(m);
        } catch (Exception ignored) {}
    }

    private static Throwable cause(Throwable e) {
        Throwable c = e;
        while ((c instanceof ExecutionException || c instanceof java.util.concurrent.CompletionException) && c.getCause() != null) c = c.getCause();
        return c;
    }

    private static Err translate(Throwable e) {
        Throwable c = cause(e);
        if (c instanceof Err) return (Err) c;
        if (c instanceof FirebaseNetworkException || c instanceof TimeoutException) {
            return new Err(0, "NETWORK", "No internet connection. This action needs internet; try again when you're online.");
        }
        if (c instanceof FirebaseFirestoreException) {
            FirebaseFirestoreException f = (FirebaseFirestoreException) c;
            switch (f.getCode()) {
                case PERMISSION_DENIED: return new Err(403, "FORBIDDEN", "Permission denied by the database rules. Check that firestore.rules is published.");
                case UNAVAILABLE: return new Err(0, "NETWORK", "The database can't be reached right now. Data saved on this phone will sync when you're online.");
                case FAILED_PRECONDITION: return new Err(500, "INDEX", "The database needs an index for this list: " + f.getMessage());
                default: return new Err(500, "DB_" + f.getCode().name(), "Database error: " + f.getMessage());
            }
        }
        if (c instanceof FirebaseAuthInvalidCredentialsException || c instanceof FirebaseAuthInvalidUserException) {
            return new Err(401, "INVALID_CREDENTIALS", "Email or password is incorrect.");
        }
        return new Err(500, "INTERNAL", "Something went wrong: " + c.getMessage());
    }

    @SuppressWarnings("unchecked")
    private static JsonElement toJson(Object v) {
        if (v == null) return JsonNull.INSTANCE;
        if (v instanceof Boolean) return new JsonPrimitive((Boolean) v);
        if (v instanceof Number) return new JsonPrimitive((Number) v);
        if (v instanceof String) return new JsonPrimitive((String) v);
        if (v instanceof Map) {
            JsonObject o = new JsonObject();
            for (Map.Entry<String, Object> e : ((Map<String, Object>) v).entrySet()) o.add(e.getKey(), toJson(e.getValue()));
            return o;
        }
        if (v instanceof List) {
            JsonArray a = new JsonArray();
            for (Object x : (List<Object>) v) a.add(toJson(x));
            return a;
        }
        return new JsonPrimitive(v.toString());
    }

    private static JsonObject json(DocumentSnapshot d) {
        JsonObject o = d.getData() == null ? new JsonObject() : (JsonObject) toJson(d.getData());
        o.addProperty("id", d.getId());
        return o;
    }

    private static List<JsonObject> jsons(List<DocumentSnapshot> docs) {
        List<JsonObject> out = new ArrayList<>();
        for (DocumentSnapshot d : docs) out.add(json(d));
        return out;
    }

    private static Map<String, JsonObject> byField(List<JsonObject> list, String field) {
        Map<String, JsonObject> m = new HashMap<>();
        for (JsonObject o : list) m.put(str(o, field), o);
        return m;
    }

    private static List<JsonObject> filter(List<JsonObject> list, String field, String value) {
        List<JsonObject> out = new ArrayList<>();
        for (JsonObject o : list) if (value.equals(str(o, field))) out.add(o);
        return out;
    }

    // =====================================================================
    // Helpers: values
    // =====================================================================

    private static long now() { return System.currentTimeMillis(); }

    private static String iso(long ms) { return OffsetDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).toString(); }

    private static String esc(String s) { return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\""); }

    private static Err invalid(String m) { return new Err(422, "VALIDATION", m); }

    private static long range(long v, long lo, long hi, String label) {
        if (v < lo || v > hi) throw invalid(label + " must be between " + lo + " and " + hi + ".");
        return v;
    }

    private static String s(JsonObject b, String k) {
        if (b == null || !b.has(k) || b.get(k).isJsonNull()) return null;
        String v = b.get(k).getAsString().trim();
        return v.isEmpty() ? null : v;
    }

    private static String req(JsonObject b, String k, String label) {
        String v = s(b, k);
        if (v == null) throw invalid(label + " is required.");
        return v;
    }

    private static long reqLong(JsonObject b, String k, String label) {
        String v = req(b, k, label);
        try { return Long.parseLong(v); } catch (NumberFormatException e) { throw invalid(label + " must be a number."); }
    }

    private static Long optLong(JsonObject b, String k) {
        String v = s(b, k);
        if (v == null) return null;
        try { return Long.parseLong(v); } catch (NumberFormatException e) { throw invalid(k.replace('_', ' ') + " must be a number."); }
    }

    private static boolean has(JsonObject o, String k) { return o != null && o.has(k) && !o.get(k).isJsonNull(); }

    private static String str(JsonObject o, String k) {
        if (!has(o, k)) return "";
        JsonElement e = o.get(k);
        return e.isJsonPrimitive() ? e.getAsString() : e.toString();
    }

    private static long lng(JsonObject o, String k) {
        if (!has(o, k)) return 0;
        try { return o.get(k).getAsLong(); } catch (Exception e) { return 0; }
    }

    private static boolean bool(JsonObject o, String k) { return has(o, k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean(); }

    private static JsonElement nul(JsonObject o, String k) { return has(o, k) ? o.get(k) : JsonNull.INSTANCE; }

    private static JsonObject obj(Object... kv) {
        JsonObject o = new JsonObject();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            String k = (String) kv[i];
            Object v = kv[i + 1];
            if (v == null) o.add(k, JsonNull.INSTANCE);
            else if (v instanceof JsonElement) o.add(k, (JsonElement) v);
            else if (v instanceof Boolean) o.addProperty(k, (Boolean) v);
            else if (v instanceof Number) o.addProperty(k, (Number) v);
            else o.addProperty(k, v.toString());
        }
        return o;
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}

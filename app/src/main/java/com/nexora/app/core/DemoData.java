package com.nexora.app.core;

import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Admin → Control → "Load more demo data".
 *
 * Adds a realistic college on top of the first-time setup: more faculty, two full classes of students,
 * six subjects per class, a weekly timetable and three weeks of past lectures with attendance, plus a few
 * flags and correction requests to review. Runs once (marked by meta/demo). Today's lectures are left
 * empty so a live demo starts clean.
 *
 * The extra faculty and students are profiles only (no sign-in password); the original demo accounts
 * still sign in as before. Every document written here carries demo = true.
 */
final class DemoData {
    private static final String CLASS_A = "BCA Sem 6 - A", CLASS_B = "BCA Sem 6 - B";
    private static final String DEPT = "Bachelor of Computer Applications";

    private DemoData() { }

    static JsonElement load(FirebaseBackend fb) throws Exception {
        FirebaseFirestore db = fb.firestore();
        if (fb.getDoc(db.document("meta/demo")).exists()) {
            throw new FirebaseBackend.Err(409, "DUPLICATE", "Demo data was already added.");
        }
        Random rnd = new Random(2026);
        FirebaseBackend.Batcher batch = fb.new Batcher();

        // ---- department and classes
        String dept = findOrAdd(fb, "departments", "code", "BCA", m("code", "BCA", "name", DEPT));
        String classA = findOrAdd(fb, "classes", "label", CLASS_A, m("department_id", dept, "dept_code", "BCA", "department_name", DEPT,
                "semester", 6L, "division", "A", "academic_year", "2026-2027", "label", CLASS_A));
        String classB = findOrAdd(fb, "classes", "label", CLASS_B, m("department_id", dept, "dept_code", "BCA", "department_name", DEPT,
                "semester", 6L, "division", "B", "academic_year", "2026-2027", "label", CLASS_B));

        // ---- faculty (existing demo accounts are reused by email)
        Map<String, String[]> faculty = new HashMap<>(); // key -> {uid, name}
        Object[][] fac = {
                {"riya", "faculty@nexora.test", "Prof. Riya Shah", "FAC-1001", "Assistant Professor"},
                {"arjun", "faculty2@nexora.test", "Prof. Arjun Patel", "FAC-1002", "Associate Professor"},
                {"neha", "neha.trivedi@nexora.test", "Prof. Neha Trivedi", "FAC-1003", "Assistant Professor"},
                {"karan", "karan.malhotra@nexora.test", "Prof. Karan Malhotra", "FAC-1004", "Assistant Professor"},
                {"pooja", "pooja.vyas@nexora.test", "Prof. Pooja Vyas", "FAC-1005", "Associate Professor"}};
        int addedFaculty = 0;
        for (Object[] f : fac) {
            DocumentSnapshot existing = first(fb, db.collection("users").whereEqualTo("email", f[1]));
            if (existing != null) {
                faculty.put((String) f[0], new String[]{existing.getId(), existing.getString("name")});
                continue;
            }
            DocumentReference ref = db.collection("users").document();
            batch.set(ref, m("name", f[2], "email", f[1], "role", "faculty", "employeeCode", f[3], "departmentId", dept,
                    "departmentName", DEPT, "designation", f[4], "active", true, "approval", "approved",
                    "registeredAt", System.currentTimeMillis(), "demo", true));
            faculty.put((String) f[0], new String[]{ref.getId(), (String) f[2]});
            addedFaculty++;
        }

        // ---- subjects
        Object[][] subj = {
                {"BCA601", "Mobile Application Development"}, {"BCA602", "Information Security"},
                {"BCA603", "Web Application Development (PHP)"}, {"BCA604", "Cloud Computing"},
                {"BCA605", "Software Testing & Quality Assurance"}, {"BCA606", "Python for Data Science"}};
        Map<String, String[]> subjects = new HashMap<>(); // code -> {id, name}
        for (Object[] s : subj) {
            String id = findOrAdd(fb, "subjects", "code", s[0], m("code", s[0], "name", s[1], "department_id", dept, "dept_code", "BCA", "semester", 6L));
            subjects.put((String) s[0], new String[]{id, (String) s[1]});
        }

        // ---- allocations + timetable (only for pairs that don't exist yet)
        // class, subject, faculty, day1, day2, start, end, room
        Object[][] plan = {
                {CLASS_A, "BCA605", "neha", 1L, 4L, "15:00", "16:00", "Room 205"},
                {CLASS_A, "BCA606", "karan", 2L, 5L, "15:00", "16:00", "Lab 301"},
                {CLASS_A, "BCA601", "riya", 1L, 3L, "09:30", "10:30", "Lab 204"},
                {CLASS_A, "BCA602", "arjun", 2L, 4L, "10:30", "11:30", "Room 108"},
                {CLASS_A, "BCA603", "riya", 3L, 5L, "11:45", "12:45", "Lab 204"},
                {CLASS_A, "BCA604", "arjun", 4L, 6L, "14:00", "15:00", "Room 310"},
                {CLASS_B, "BCA601", "pooja", 1L, 3L, "11:45", "12:45", "Lab 202"},
                {CLASS_B, "BCA602", "arjun", 1L, 4L, "09:30", "10:30", "Room 110"},
                {CLASS_B, "BCA603", "neha", 2L, 5L, "09:30", "10:30", "Lab 202"},
                {CLASS_B, "BCA604", "karan", 2L, 4L, "11:45", "12:45", "Room 312"},
                {CLASS_B, "BCA605", "neha", 3L, 6L, "14:00", "15:00", "Room 205"},
                {CLASS_B, "BCA606", "pooja", 3L, 5L, "15:00", "16:00", "Lab 301"}};
        int addedAllocations = 0;
        for (Object[] p : plan) {
            String cls = p[0].equals(CLASS_A) ? classA : classB;
            String[] s = subjects.get((String) p[1]);
            String[] f = faculty.get((String) p[2]);
            if (s == null || f == null) continue;
            if (first(fb, db.collection("allocations").whereEqualTo("subject_id", s[0]).whereEqualTo("academic_class_id", cls)) != null) continue;
            DocumentReference a = db.collection("allocations").document();
            batch.set(a, m("subject_id", s[0], "subject_code", p[1], "subject_name", s[1], "faculty_id", f[0], "faculty_name", f[1],
                    "academic_class_id", cls, "class_label", p[0], "academic_year", "2026-2027", "demo", true));
            for (Object day : new Object[]{p[3], p[4]}) {
                batch.set(db.collection("timetables").document(), m("subject_allocation_id", a.getId(), "faculty_id", f[0],
                        "subject_name", s[1], "class_label", p[0], "day_of_week", day, "start_time", p[5], "end_time", p[6],
                        "room", p[7], "demo", true));
            }
            addedAllocations++;
        }

        // ---- students (profiles only)
        String[] namesA = {"Ananya Sharma", "Rohan Gupta", "Ishita Verma", "Arnav Singh", "Saanvi Nair", "Yash Thakkar", "Priya Bhatt",
                "Dhruv Chauhan", "Riya Parmar", "Aditya Kulkarni", "Nisha Solanki", "Harsh Vaghela", "Tanvi Dave", "Kunal Rathod", "Sneha Pillai"};
        String[] namesB = {"Aryan Kapoor", "Khushi Jain", "Parth Mehta", "Zoya Khan", "Manav Shah", "Isha Raval", "Om Prajapati",
                "Pooja Mistry", "Rahul Bhavsar", "Simran Gill", "Varun Panchal", "Aditi Rao", "Jay Makwana", "Mitali Desai", "Neel Joshi"};
        int addedStudents = 0;
        addedStudents += addStudents(fb, batch, db, namesA, classA, CLASS_A, 6, "92300527");
        addedStudents += addStudents(fb, batch, db, namesB, classB, CLASS_B, 1, "92300528");
        batch.flush();

        // ---- three weeks of past lectures with attendance
        int sessions = 0, records = 0;
        String riya = faculty.containsKey("riya") ? faculty.get("riya")[0] : null;
        List<String[]> riyaAbsences = new ArrayList<>();   // {sessionId, studentUid, name, enrollment, subject, startedAt}
        List<String[]> riyaPresents = new ArrayList<>();
        for (String[] cls : new String[][]{{classA, CLASS_A}, {classB, CLASS_B}}) {
            List<DocumentSnapshot> students = fb.runQuery(db.collection("users").whereEqualTo("classId", cls[0])
                    .whereEqualTo("role", "student").whereEqualTo("approval", "approved"));
            Map<String, Double> likelihood = new HashMap<>();
            for (DocumentSnapshot st : students) likelihood.put(st.getId(), chanceFor(st.getString("name"), rnd));
            List<DocumentSnapshot> allocs = fb.runQuery(db.collection("allocations").whereEqualTo("academic_class_id", cls[0]));
            for (DocumentSnapshot a : allocs) {
                List<DocumentSnapshot> slots = fb.runQuery(db.collection("timetables").whereEqualTo("subject_allocation_id", a.getId()));
                for (int back = 21; back >= 1; back--) {
                    LocalDate day = LocalDate.now().minusDays(back);
                    long dow = day.getDayOfWeek().getValue();   // Monday = 1
                    if (day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
                    for (DocumentSnapshot slot : slots) {
                        Long d = slot.getLong("day_of_week");
                        if (d == null || d != dow) continue;
                        long started = at(day, slot.getString("start_time"), rnd);
                        DocumentReference sref = db.collection("sessions").document();
                        List<Map<String, Object>> anchors = new ArrayList<>();
                        anchors.add(m("w", 0L, "at", started));
                        batch.set(sref, m("allocationId", a.getId(), "subjectName", a.getString("subject_name"),
                                "subjectCode", a.getString("subject_code"), "classId", cls[0], "classLabel", cls[1],
                                "facultyUid", a.getString("faculty_id"), "facultyName", a.getString("faculty_name"),
                                "timetableId", slot.getId(), "room", slot.getString("room"), "intervalSeconds", 30L, "rangeMeters", 10L,
                                "status", "closed", "startedAt", started, "closedAt", started + 50 * 60_000L, "anchors", anchors, "demo", true));
                        sessions++;
                        for (DocumentSnapshot st : students) {
                            double r = rnd.nextDouble(), p = likelihood.get(st.getId());
                            boolean mine = riya != null && riya.equals(a.getString("faculty_id"));
                            String[] info = {sref.getId(), st.getId(), st.getString("name"), st.getString("enrollmentNo"),
                                    a.getString("subject_name"), String.valueOf(started)};
                            if (r >= p) {                       // absent: no record
                                if (mine && back <= 7) riyaAbsences.add(info);
                                continue;
                            }
                            String status = r < p * 0.95 ? "present" : "late";
                            long marked = started + (status.equals("late") ? 12 + rnd.nextInt(10) : 1 + rnd.nextInt(8)) * 60_000L;
                            batch.set(db.collection("records").document(sref.getId() + "_" + st.getId()), m("sessionId", sref.getId(),
                                    "allocationId", a.getId(), "classId", cls[0], "studentUid", st.getId(),
                                    "facultyUid", a.getString("faculty_id"), "status", status, "method", "scan", "bleVerified", true,
                                    "markedAt", marked, "demo", true));
                            records++;
                            if (mine && back <= 3 && status.equals("present")) riyaPresents.add(info);
                        }
                    }
                }
            }
        }
        batch.flush();

        // ---- something to review for Prof. Riya Shah
        long now = System.currentTimeMillis();
        String[] flagReasons = {"No Bluetooth signal from the faculty phone", "Bluetooth signal was from a different moment"};
        for (int i = 0; i < Math.min(2, riyaPresents.size()); i++) {
            String[] x = riyaPresents.get(Math.max(0, riyaPresents.size() - 1 - i * 3));
            batch.set(db.collection("flags").document(x[0] + "_" + x[1]), m("sessionId", x[0], "studentUid", x[1], "studentName", x[2],
                    "enrollmentNo", x[3], "facultyUid", riya, "subjectName", x[4], "sessionStartedAt", Long.parseLong(x[5]),
                    "reason", flagReasons[i], "status", "pending", "createdAt", now - i * 3_600_000L, "demo", true));
        }
        String[] reasons = {"My phone's Bluetooth was off. I was in the class, seat 14.",
                "The camera would not open, I showed my faculty the code in class."};
        for (int i = 0; i < Math.min(2, riyaAbsences.size()); i++) {
            String[] x = riyaAbsences.get(Math.max(0, riyaAbsences.size() - 1 - i * 4));
            batch.set(db.collection("corrections").document(x[0] + "_" + x[1]), m("sessionId", x[0], "studentUid", x[1], "studentName", x[2],
                    "enrollmentNo", x[3], "facultyUid", riya, "subjectName", x[4], "sessionStartedAt", Long.parseLong(x[5]),
                    "reason", reasons[i], "status", "pending", "createdAt", now - i * 7_200_000L, "demo", true));
        }
        batch.flush();

        fb.setDoc(db.document("meta/demo"), m("done", true, "at", now, "sessions", (long) sessions, "records", (long) records));
        fb.log("demo.loaded", sessions + " lectures, " + records + " records");

        JsonObject out = new JsonObject();
        out.addProperty("message", String.format(Locale.ROOT,
                "Added %d faculty, %d students, %d subject allocations and %d past lectures with %d attendance records.",
                addedFaculty, addedStudents, addedAllocations, sessions, records));
        return out;
    }

    private static int addStudents(FirebaseBackend fb, FirebaseBackend.Batcher batch, FirebaseFirestore db, String[] names,
                                   String classId, String label, int firstRoll, String enrollPrefix) throws Exception {
        int added = 0;
        for (int i = 0; i < names.length; i++) {
            String email = names[i].toLowerCase(Locale.ROOT).replace(' ', '.') + "@nexora.test";
            if (first(fb, db.collection("users").whereEqualTo("email", email)) != null) continue;
            long roll = firstRoll + i;
            batch.set(db.collection("users").document(), m("name", names[i], "email", email, "role", "student",
                    "enrollmentNo", enrollPrefix + String.format(Locale.ROOT, "%03d", roll), "classId", classId, "classLabel", label,
                    "departmentName", DEPT, "semester", 6L, "rollNo", roll, "active", true, "approval", "approved",
                    "registeredAt", System.currentTimeMillis(), "demo", true));
            added++;
        }
        return added;
    }

    /** How likely a student is to attend. A few are kept low so shortage alerts appear. */
    private static double chanceFor(String name, Random rnd) {
        if (name == null) return 0.85;
        switch (name) {
            case "Kabir Desai": return 0.62;
            case "Vihaan Rao": return 0.70;
            case "Harsh Vaghela": return 0.58;
            case "Om Prajapati": return 0.66;
            case "Aarav Mehta": return 0.93;
            default: return 0.80 + rnd.nextDouble() * 0.17;
        }
    }

    private static long at(LocalDate day, String hhmm, Random rnd) {
        LocalTime t = hhmm != null && hhmm.matches("^\\d{2}:\\d{2}$") ? LocalTime.parse(hhmm) : LocalTime.of(10, 0);
        return day.atTime(t).plusMinutes(rnd.nextInt(5)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private static DocumentSnapshot first(FirebaseBackend fb, com.google.firebase.firestore.Query q) throws Exception {
        List<DocumentSnapshot> l = fb.runQuery(q.limit(1));
        return l.isEmpty() ? null : l.get(0);
    }

    private static String findOrAdd(FirebaseBackend fb, String coll, String field, Object value, Map<String, Object> data) throws Exception {
        DocumentSnapshot d = first(fb, fb.firestore().collection(coll).whereEqualTo(field, value));
        if (d != null) return d.getId();
        DocumentReference ref = fb.firestore().collection(coll).document();
        fb.setDoc(ref, data);
        return ref.getId();
    }

    private static Map<String, Object> m(Object... kv) {
        Map<String, Object> out = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) out.put((String) kv[i], kv[i + 1]);
        return out;
    }
}

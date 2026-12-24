# NEXORA — Java + XML with Firebase and Bluetooth proximity

NEXORA is a smart-attendance app for Android Studio, written in **Java + XML**.
- **Firebase** holds the data, so faculty and student phones share it. There's no PC or Laravel server to run.
- **Bluetooth** checks that each student is physically near the faculty's phone (about 5–20 m, chosen per lecture).
- **It works offline.** QR codes, scanning and the Bluetooth check work without internet, and scans sync automatically later.

---

## 1. Set up Firebase (once, about 10 minutes, free)

1. Go to **https://console.firebase.google.com**, click **Create a project**, name it `nexora`, and finish (Google Analytics is optional).
2. **Add the Android app:** click the Android icon.
   - Package name: **`com.nexora.app`** (it must be exactly this)
   - Click **Register app**, then **Download google-services.json**.
   - Put the file in **`android-firebase/app/`**, next to `app/build.gradle`.
3. **Turn on sign-in:** go to **Build → Authentication → Get started → Sign-in method → Email/Password → Enable → Save**.
4. **Create the database:** go to **Build → Firestore Database → Create database**.
   - Choose a location near you (for example `asia-south1`, Mumbai).
   - Start in **production mode**.
5. **Add the security rules:** open **Firestore Database → Rules**, delete what's there, paste the whole contents of **`firestore.rules`** (in this folder), and click **Publish**.

## 2. Open and run in Android Studio

1. **File → Open** → select the **`android-firebase`** folder → **Trust Project**.
2. Let Gradle sync finish. If it asks about Java, set **Gradle JDK = 17 or newer**.
3. **Run ▶** on a real phone. The emulator can't test Bluetooth properly.
4. On the sign-in screen, tap **First-time setup (create demo data)** and confirm. It needs internet and takes about a minute. It creates:

| Role | Email | Password |
|---|---|---|
| Admin | admin@nexora.test | Admin@123 |
| Faculty | faculty@nexora.test | Faculty@123 |
| Faculty | faculty2@nexora.test | Faculty@123 |
| Student | student@nexora.test … student5@nexora.test | Student@123 |

   It also creates the BCA Semester 6 A/B classes, four subjects and the timetable. The setup button disappears once it's done.

**APK:** **Build → Build App Bundle(s) / APK(s) → Build APK(s)** → `app/build/outputs/apk/debug/app-debug.apk`.
Install the same APK on the faculty and student phones.

## 3. Taking attendance (two phones)

**Faculty phone**
1. Sign in as faculty → **Start attendance** → pick the lecture, the QR refresh interval, and **"Students must be within"** (Off, 5, 10, 15 or 20 m).
2. Allow the Bluetooth and Location permissions. The screen shows the rotating QR, the 6-character code, and **"Bluetooth on: students must be near this phone"**.
3. Keep the screen open. Students show as **Present** in the class list within seconds.

**Student phone** (Bluetooth **and** Location turned on)
1. Sign in as a student → **Scan** → **Scan with camera**, then point it at the faculty's QR.
2. The app reads the QR and listens for the faculty's Bluetooth for a moment. If the phone is close enough, the scan is saved.
3. You'll see **"Scan saved"**, then **Present** in History once the faculty's phone confirms it.

Other ways to mark: **Enter code** (needs internet) or **Scan from photo**. Both still require the student to be near the faculty's Bluetooth signal.

## 4. What happens offline

| | No internet |
|---|---|
| Open the app, see timetable, attendance and history | ✅ from the phone's saved copy |
| Faculty starts attendance, QR rotates, Bluetooth broadcasts | ✅ |
| Student scans the QR (with the Bluetooth check) | ✅ saved as "waiting to sync" |
| Scan becomes **Present** | ⏳ when the scan and the faculty's phone have both synced, and the faculty opens NEXORA |
| First sign-in, registration, admin approval, setup | ❌ needs internet |

## 5. How cheating is blocked

A scan only becomes **Present** after the **faculty's phone** confirms all of these:
1. **Genuine QR code.** Each code is an HMAC-SHA256 of the session's secret and the current time window. Only the faculty's phone has the secret.
2. **Current code.** It was scanned while that code was showing (one window of clock drift is allowed). Old screenshots fail.
3. **Right class.** The student belongs to the lecture's class.
4. **Nearby.** The student's phone heard the faculty's Bluetooth signal for that same window, strongly enough for the chosen range. The signal carries its own changing proof, so a recorded signal can't be replayed.
5. **Once only.** There's one scan and one record per student per lecture.

**When the Bluetooth check fails**, the admin decides what happens in **Control → Attendance rules**:
- *Accept and flag:* the student is marked present, and the scan goes to the faculty's **Review** tab.
- *Reject:* the scan is refused.

**Honest limits**
- Distance is estimated from Bluetooth signal strength. Walls, bodies and phone models change it by several meters, so treat "10 m" as approximate.
- Some low-end phones can't *broadcast* Bluetooth. The faculty's screen says so, and the faculty can set the range to **Off**.
- With the free Firebase plan there's no server code, so the faculty's phone does the checking. The security rules stop students from writing their own attendance records.

## 6. Registration with admin approval

- **Students and faculty:** on the sign-in screen, tap **Create account** and fill in the form. Signing in then shows "waiting for admin approval".
- **Admin:** open **People → Registration requests** (it's also on the Overview screen) and tap **Approve** or **Reject**. A rejection needs a reason, which the person sees when they try to sign in.

## 7. Troubleshooting

| Problem | Fix |
|---|---|
| Build error: `File google-services.json is missing` | Do step 1.2: put `google-services.json` in `android-firebase/app/`. |
| "Permission denied by the database rules" | Paste `firestore.rules` into Firestore → Rules and **Publish** (step 1.5). |
| "Email or password is incorrect" on the first try | Run **First-time setup** first, and check that Email/Password sign-in is enabled (step 1.3). |
| "Your faculty's Bluetooth signal was not found" | Turn on Bluetooth **and** Location on the student phone, allow NEXORA's permissions, and stand closer. Check that the faculty's live screen says "Bluetooth on". |
| "Database needs an index" | Click the link in the error message. Firebase creates the index in about a minute. |
| Scan stays "pending" | Both phones need to sync once, and the faculty must open NEXORA (Today, Sessions or the live screen) to confirm. |

## Code layout

```
app/src/main/java/com/nexora/app/
  core/FirebaseBackend.java   all data logic: auth, Firestore, QR windows, scan verification, admin
  core/QrCrypto.java          time-window HMAC codes (QR, 6-char code, Bluetooth proof)
  ble/BleBeacon.java          faculty: Bluetooth LE broadcast
  ble/BleProximity.java       student: Bluetooth LE listening and signal strength
  ui/...                      screens (student, faculty, admin), XML layouts in res/layout
firestore.rules               database security rules (paste into the Firebase Console)
```

package com.nexora.app.ui.views;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.LruCache;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Random;

/**
 * Nexo, the NEXORA mascot: a soft, matte, see-through jelly with ear nubs and little paws.
 *
 *  - Drag it: it turns (the face slides round), its pupils follow your finger, then it springs back.
 *  - Tap it: it squishes, smiles, waves and throws sparkles.
 *  - Tilt the phone: it leans and looks around (uses the gravity sensor, no permission needed).
 *  - setShy(true): covers its eyes (used while typing a password).
 *  - lookAt(x): follows what you type. sad(): shakes. celebrate(): jumps.
 *  - setColor(i): sky or pink jelly.
 *  - Idle: floats, breathes, blinks and looks up at you.
 *
 * Everything is drawn with Canvas, so no 3D engine or extra library is needed.
 */
public class MascotView extends View implements SensorEventListener {

    /** Jelly colours: light, mid, deep. */
    public static final String[] COLOR_KEYS = {"sky", "pink"};
    public static final int[][] COLORS = {
            {0xFFE6FAFF, 0xFF8FD8F2, 0xFF2F9FCB},
            {0xFFFFEDF3, 0xFFF6AFC6, 0xFFDB6A92}};

    private static final int INK = 0xFF1B2440, MOUTH_FILL = 0xFF7A2F48, CHEEK = 0x61FF5F7D, SPARKLE = 0xFFE6C77E;
    private static final int NORMAL = 0, HAPPY = 2, SAD = 3;

    // The body picture is a square BOX × R wide; BOX_UP of it lies above the body's centre.
    private static final float BOX = 2.2f, BOX_UP = 0.6f, MAX_BAKE = 300f;
    private static final int COLS = 4, ROWS = 14;
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(6);

    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint paw = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final Random random = new Random();
    private final float[] mesh = new float[(COLS + 1) * (ROWS + 1) * 2];
    private final Runnable redraw = this::invalidate;
    private Bitmap bodyBmp;
    private int colorIndex;

    private float R; // body size in px
    private float extHop;      // set by the pet controller: lifts the body while the shadow stays down
    private float walkDir;     // -1 left … 1 right, 0 = standing

    // Spring-animated values
    private float yaw, yawV, pitch, pitchV, targetYaw, targetPitch;
    private float squash = 1f, squashV;
    private float lookX, lookY = -0.55f, targetLookX, targetLookY = -0.55f;
    private float cover, coverTarget;
    private float wave, jump, jumpV, shakeLeft, wob;
    private float tiltX, tiltY;

    private int expression = NORMAL;
    private long expressionUntil;
    private boolean sleepy;
    private boolean interactive = true;
    private long lookOverrideUntil;
    private long blinkStart = -1, nextBlink;
    private long lastFrame;
    private float time;

    // Touch
    private boolean dragging;
    private float downX, downY;
    private long downTime;
    private final int touchSlop;

    // Sparkles from a tap: x, y, vx, vy, life
    private final ArrayList<float[]> particles = new ArrayList<>();

    private SensorManager sensors;

    public MascotView(Context c) { this(c, null); }

    public MascotView(Context c, @Nullable AttributeSet a) {
        super(c, a);
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
        setClickable(true);
        setContentDescription("Nexo, the NEXORA mascot. Tap or drag to play.");
        nextBlink = SystemClock.uptimeMillis() + 1500;
        try { colorIndex = Math.max(0, Math.min(COLORS.length - 1, com.nexora.app.core.Prefs.mascotColor())); } catch (Exception ignored) { }
    }

    // ---------------------------------------------------------------- public API

    /** Covers its eyes (for example while the password is typed). */
    public void setShy(boolean shy) { coverTarget = shy ? 1f : 0f; }

    /** Looks at a point along a text field: -1 = left, 1 = right. */
    public void lookAt(float x) {
        targetLookX = Math.max(-1f, Math.min(1f, x));
        targetLookY = 0.6f;
        lookOverrideUntil = SystemClock.uptimeMillis() + 1500;
    }

    /** Stops following the text field. */
    public void lookAway() { lookOverrideUntil = 0; }

    /** Happy jump with a spin. */
    public void celebrate() {
        express(HAPPY, 1600);
        jumpV = -R * 7f;
        yawV += 14f;
        wave = 1f;
        wob = 1f;
        burst(10);
    }

    /** Sad face and a little head shake (for a failed sign-in). */
    public void sad() {
        express(SAD, 1800);
        shakeLeft = 1f;
        coverTarget = 0f;
    }

    /** Closed eyes and floating "z" (used for empty screens). */
    public void setSleepy(boolean s) { sleepy = s; }

    /** Jelly colour, one of COLOR_KEYS. Plays a happy wiggle when changed at runtime. */
    public void setColor(int index) {
        int i = Math.max(0, Math.min(COLORS.length - 1, index));
        if (i == colorIndex && bodyBmp != null) return;
        boolean wasSet = bodyBmp != null;
        colorIndex = i;
        buildShaders();
        if (wasSet) { squashV -= 6f; wob = 1f; express(HAPPY, 900); burst(6); }
    }

    public int getColor() { return colorIndex; }

    /** Pet mode: walking direction (-1 left, 1 right, 0 standing). It turns and looks where it goes. */
    public void setWalking(float dir) { walkDir = Math.max(-1f, Math.min(1f, dir)); }

    /** Pet mode: how high it is in the air (px). The shadow stays on the floor. */
    public void setHop(float px) { extHop = Math.max(0f, px); }

    /** Pet mode: a squishy landing. */
    public void land() { squashV -= 4.5f; wob = Math.max(wob, 0.5f); }

    /** Pet mode: a quick happy hop with sparkles. */
    public void cheer() { express(HAPPY, 1100); squashV -= 6f; wob = 1f; burst(6); }

    /** Pet mode: glance left or right for a moment. */
    public void glance(float x) {
        targetLookX = Math.max(-1f, Math.min(1f, x));
        targetLookY = -0.2f;
        lookOverrideUntil = SystemClock.uptimeMillis() + 1200;
    }

    /** Small decorative copies don't use the tilt sensor. */
    public void setInteractive(boolean on) {
        interactive = on;
        if (!on) unregister();
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        lastFrame = 0;
        if (interactive) {
            sensors = (SensorManager) getContext().getSystemService(Context.SENSOR_SERVICE);
            if (sensors != null) {
                Sensor s = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
                if (s == null) s = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                if (s != null) sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_UI);
            }
        }
        postInvalidateOnAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        unregister();
        removeCallbacks(redraw);
        super.onDetachedFromWindow();
    }

    private void unregister() {
        if (sensors != null) sensors.unregisterListener(this);
        sensors = null;
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        float tx = Math.max(-1f, Math.min(1f, -e.values[0] / 5f));
        float ty = Math.max(-1f, Math.min(1f, (e.values[1] - 7f) / 4f));
        tiltX += (tx - tiltX) * 0.15f;
        tiltY += (ty - tiltY) * 0.15f;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        R = Math.min(w * 0.3f, h * 0.36f);
        text.setTextSize(R * 0.24f);
        buildShaders();
    }

    private void buildShaders() {
        if (R <= 0) return;
        int[] c = COLORS[colorIndex];
        bodyBmp = bodyBitmap(colorIndex, R, com.nexora.app.core.Prefs.isDark());
        shadow.setShader(new RadialGradient(0, 0, R, alpha(c[2], 0.55f), alpha(c[2], 0f), Shader.TileMode.CLAMP));
        paw.setShader(new LinearGradient(0, -R * 0.15f, 0, R * 0.15f, c[1], blend(c[1], c[2], 0.55f), Shader.TileMode.CLAMP));
        invalidate();
    }

    // ---------------------------------------------------------------- touch

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float cx = getWidth() / 2f, cy = getHeight() * 0.58f;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                postInvalidateOnAnimation();
                downX = e.getX();
                downY = e.getY();
                downTime = SystemClock.uptimeMillis();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                targetYaw = clamp((e.getX() - downX) / (R * 2.2f), -0.95f, 0.95f);
                targetPitch = clamp((e.getY() - downY) / (R * 3f), -0.5f, 0.5f);
                targetLookX = clamp((e.getX() - cx) / (R * 1.6f), -1f, 1f);
                targetLookY = clamp((e.getY() - cy) / (R * 1.6f), -1f, 1f);
                lookOverrideUntil = SystemClock.uptimeMillis() + 600;
                return true;
            case MotionEvent.ACTION_UP:
                dragging = false;
                if (Math.hypot(e.getX() - downX, e.getY() - downY) < touchSlop
                        && SystemClock.uptimeMillis() - downTime < 350) {
                    tap();
                    performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() { return super.performClick(); }

    private void tap() {
        squashV -= 7f;
        wob = 1f;
        wave = 1f;
        express(HAPPY, 1200);
        burst(7);
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private void express(int e, long ms) {
        expression = e;
        expressionUntil = SystemClock.uptimeMillis() + ms;
    }

    private void burst(int n) {
        for (int i = 0; i < n; i++) {
            double a = -Math.PI / 2 + (random.nextFloat() - 0.5f) * 2.2f;
            float speed = R * (2.2f + random.nextFloat() * 2f);
            particles.add(new float[]{0f, -R * 0.9f, (float) Math.cos(a) * speed, (float) Math.sin(a) * speed, 1f});
        }
    }

    // ---------------------------------------------------------------- animation

    private void step(float dt, long now) {
        boolean override = now < lookOverrideUntil;
        if (!dragging) {
            targetYaw = tiltX * 0.35f + 0.08f * (float) Math.sin(time * 0.6f) + walkDir * 0.55f;
            targetPitch = tiltY * 0.12f + 0.04f * (float) Math.sin(time * 0.9f);
        }
        if (walkDir != 0f && !override && !dragging) {
            targetLookX = walkDir * 0.9f;
            targetLookY = -0.1f;
        } else if (!override && !dragging) {
            targetLookX = tiltX * 0.6f + 0.35f * (float) Math.sin(time * 0.45f);
            targetLookY = -0.55f + 0.2f * (float) Math.sin(time * 0.7f);
        }
        float k = dragging ? 220f : 70f, d = dragging ? 22f : 8f;
        yawV += ((targetYaw - yaw) * k - yawV * d) * dt;
        yaw += yawV * dt;
        pitchV += ((targetPitch - pitch) * k - pitchV * d) * dt;
        pitch += pitchV * dt;

        squashV += ((1f - squash) * 260f - squashV * 9f) * dt;
        squash += squashV * dt;

        float f = Math.min(1f, dt * 10f);
        lookX += (targetLookX - lookX) * f;
        lookY += (targetLookY - lookY) * f;
        cover += (coverTarget - cover) * Math.min(1f, dt * 9f);
        wave = Math.max(0f, wave - dt * 0.9f);
        wob = Math.max(0f, wob - dt * 0.8f);
        shakeLeft = Math.max(0f, shakeLeft - dt * 1.4f);

        if (jump < 0f || jumpV < 0f) {
            jumpV += R * 38f * dt;
            jump += jumpV * dt;
            if (jump >= 0f) { jump = 0f; jumpV = 0f; squashV -= 5f; }
        }

        if (expression != NORMAL && now > expressionUntil) expression = NORMAL;

        if (now >= nextBlink) {
            blinkStart = now;
            nextBlink = now + 2200 + random.nextInt(3200);
        }

        for (int i = particles.size() - 1; i >= 0; i--) {
            float[] p = particles.get(i);
            p[4] -= dt * 1.1f;
            if (p[4] <= 0f) { particles.remove(i); continue; }
            p[0] += p[2] * dt;
            p[1] += p[3] * dt;
            p[3] += R * 5f * dt;
        }
    }

    private float blinkAmount(long now) {
        if (blinkStart < 0) return 0f;
        float t = (now - blinkStart) / 90f;
        if (t >= 2f) return 0f;
        return t < 1f ? t : 2f - t;
    }

    // ---------------------------------------------------------------- drawing

    /** The jelly outline (a soft gumdrop with two ear nubs), in units of the body size s. */
    private static Path silhouette(float s) {
        Path p = new Path();
        p.moveTo(-0.98f * s, 0.18f * s);
        p.cubicTo(-0.98f * s, -0.22f * s, -0.88f * s, -0.5f * s, -0.74f * s, -0.7f * s);
        p.cubicTo(-0.80f * s, -1.02f * s, -0.52f * s, -1.16f * s, -0.36f * s, -0.94f * s);
        p.cubicTo(-0.14f * s, -1.01f * s, 0.14f * s, -1.01f * s, 0.36f * s, -0.94f * s);
        p.cubicTo(0.52f * s, -1.16f * s, 0.80f * s, -1.02f * s, 0.74f * s, -0.7f * s);
        p.cubicTo(0.88f * s, -0.5f * s, 0.98f * s, -0.22f * s, 0.98f * s, 0.18f * s);
        p.cubicTo(0.98f * s, 0.46f * s, 0.74f * s, 0.56f * s, 0.42f * s, 0.56f * s);
        p.lineTo(-0.42f * s, 0.56f * s);
        p.cubicTo(-0.74f * s, 0.56f * s, -0.98f * s, 0.46f * s, -0.98f * s, 0.18f * s);
        p.close();
        return p;
    }

    /**
     * Paints the whole jelly body once into a bitmap. Each frame then only bends that picture,
     * which is cheap even on slow phones. Shared between all Nexos of the same size and colour.
     */
    private static Bitmap bodyBitmap(int color, float bodySize, boolean dark) {
        float s = Math.min(bodySize, MAX_BAKE);
        int size = Math.max(8, Math.round(s * BOX));
        String key = color + ":" + size + ":" + dark;
        float solid = dark ? 0.32f : 0f; // less see-through on black, so the colour stays clean
        Bitmap hit = CACHE.get(key);
        if (hit != null) return hit;

        int[] c = COLORS[color];
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        cv.translate(size / 2f, size * BOX_UP);
        Path shape = silhouette(s);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, -1.1f * s, 0, 0.56f * s,
                new int[]{alpha(c[1], 0.62f + solid), alpha(c[1], 0.56f + solid), alpha(c[1], Math.min(1f, 0.74f + solid))}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        cv.drawPath(shape, p);

        // Everything below is painted only on top of the body, so it never spills over the edge
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        // light glowing through from below
        p.setShader(new RadialGradient(0, 0.42f * s, 0.95f * s,
                new int[]{alpha(c[0], 0.6f), alpha(c[0], 0.3f), alpha(c[0], 0f)}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(-size, -size, size, size, p);
        p.setShader(null);
        // deeper colour towards the edge gives it thickness
        p.setStyle(Paint.Style.STROKE);
        float[][] rims = {{0.44f, 0.05f}, {0.36f, 0.05f}, {0.28f, 0.06f}, {0.2f, 0.06f}, {0.13f, 0.08f}, {0.07f, 0.12f}, {0.03f, 0.25f}};
        for (float[] r : rims) {
            p.setStrokeWidth(r[0] * s);
            p.setColor(alpha(c[2], r[1]));
            cv.drawPath(shape, p);
        }
        // little air bubbles
        float[][] bubbles = {{-0.62f, 0.12f, 0.05f}, {-0.5f, 0.3f, 0.03f}, {0.66f, -0.1f, 0.045f}, {0.58f, -0.32f, 0.028f},
                {0.7f, 0.2f, 0.03f}, {-0.1f, -0.72f, 0.03f}, {0.2f, -0.62f, 0.022f}};
        for (float[] b : bubbles) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x4DFFFFFF);
            cv.drawCircle(b[0] * s, b[1] * s, b[2] * s, p);
        }
        // one soft, powdery light patch instead of shiny highlights
        p.setShader(new RadialGradient(-0.4f * s, -0.62f * s, 0.55f * s, 0x59FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        cv.drawRect(-size, -size, size, size, p);

        bmp.prepareToDraw(); // upload to the GPU early
        CACHE.put(key, bmp);
        return bmp;
    }

    /** Bends the body picture like jelly: the higher up, the more it sways. */
    private void bendMesh() {
        float box = R * BOX, sway = 0.02f + 0.1f * wob, puff = 0.008f + 0.05f * wob;
        int i = 0;
        for (int row = 0; row <= ROWS; row++) {
            float y = box * row / ROWS - box * BOX_UP;
            float k = Math.max(0f, (0.56f * R - y) / (1.66f * R));
            float dx = R * k * k * (sway * (float) Math.sin(time * 5f - k * 2.4f) + yaw * 0.12f);
            float sc = 1f + puff * (float) Math.sin(time * 6f + k * 5f);
            for (int col = 0; col <= COLS; col++) {
                mesh[i++] = (box * col / COLS - box / 2f) * sc + dx;
                mesh[i++] = y;
            }
        }
    }

    private static int blend(int a, int b, float t) {
        int r = Math.round(lerp((a >> 16) & 255, (b >> 16) & 255, t)), g = Math.round(lerp((a >> 8) & 255, (b >> 8) & 255, t));
        return 0xFF000000 | (r << 16) | (g << 8) | Math.round(lerp(a & 255, b & 255, t));
    }

    private static int alpha(int color, float a) { return ((int) (a * 255) << 24) | (color & 0x00FFFFFF); }

    @Override
    protected void onDraw(Canvas canvas) {
        if (R <= 0 || bodyBmp == null) return;
        long now = getDrawingTime(); // the frame's own time, steadier than reading the clock here
        float dt = lastFrame == 0 ? 0.016f : clamp((now - lastFrame) / 1000f, 0f, 0.1f);
        lastFrame = now;
        time += dt;
        // Small fixed steps keep the springs correct at any frame rate
        int steps = Math.max(1, (int) Math.ceil(dt / 0.017f));
        for (int i = 0; i < steps; i++) step(dt / steps, now);

        float w = getWidth(), h = getHeight();
        float baseCy = h * 0.57f;
        float hopY = jump - extHop;
        float cx = w / 2f + (float) Math.sin(time * 46f) * R * 0.07f * shakeLeft;
        float breathe = 0.018f * (float) Math.sin(time * 2.4f);
        float sy = squash + breathe, sx = 2f - squash - breathe;

        // Soft coloured shadow, smaller when it jumps
        float lift = clamp(1f + hopY / (R * 1.6f), 0.45f, 1.1f);
        canvas.save();
        canvas.translate(w / 2f, baseCy + R * 0.57f);
        canvas.scale(1.2f * lift, 0.17f * lift);
        canvas.drawCircle(0, 0, R, shadow);
        canvas.restore();

        drawSparkles(canvas, w, h);

        canvas.save();
        canvas.translate(cx, baseCy + hopY);
        canvas.scale(sx, sy, 0, R * 0.56f);
        bendMesh();
        canvas.drawBitmapMesh(bodyBmp, COLS, ROWS, mesh, 0, null, 0, bitmapPaint);
        drawFace(canvas, now);
        drawPaws(canvas);
        canvas.restore();

        drawParticles(canvas, cx, baseCy + hopY);
        if (sleepy) drawZzz(canvas, cx, baseCy);

        next();
    }

    /** Asks for the next frame: full speed when it matters, slower for small idle copies or when invisible. */
    private void next() {
        if (!isAttachedToWindow() || getVisibility() != VISIBLE) return;
        removeCallbacks(redraw);
        boolean calm = !interactive && !dragging && walkDir == 0f && extHop == 0f && jump == 0f && wob == 0f && wave == 0f && particles.isEmpty();
        if (getAlpha() == 0f) postDelayed(redraw, 150);
        else if (calm) postDelayed(redraw, 28);
        else postInvalidateOnAnimation();
    }

    private float faceX() { return yaw * R * 0.4f; }
    private float faceY() { return -R * 0.18f + pitch * R * 0.3f; }

    private void drawFace(Canvas canvas, long now) {
        boolean happy = expression == HAPPY, sad = expression == SAD;
        float blink = blinkAmount(now);
        float fx = faceX(), fy = faceY();

        fill.setColor(CHEEK);
        for (int side = -1; side <= 1; side += 2) {
            oval(canvas, fx + side * R * 0.52f, fy + R * 0.2f, R * 0.12f, R * 0.075f, fill);
        }

        stroke.setColor(INK);
        for (int side = -1; side <= 1; side += 2) {
            float ex = fx + side * R * 0.29f, ew = R * 0.25f, eh = R * 0.31f;
            stroke.setStrokeWidth(R * 0.05f);
            if (happy || cover > 0.5f || sleepy || blink > 0.6f) {
                float bend = (happy || cover > 0.5f) ? -0.5f : 0.28f;
                path.rewind();
                path.moveTo(ex - ew * 0.5f, fy + R * 0.03f);
                path.quadTo(ex, fy + eh * bend, ex + ew * 0.5f, fy + R * 0.03f);
                canvas.drawPath(path, stroke);
                continue;
            }
            float open = 1f - 0.8f * blink;
            float px = ex + lookX * R * 0.05f, py = fy + lookY * R * 0.035f;
            fill.setColor(INK);
            oval(canvas, px, py, ew / 2f, eh / 2f * open, fill);
            fill.setColor(alpha(COLORS[colorIndex][1], 0.75f));
            oval(canvas, px, py + eh * 0.24f * open, ew * 0.3f, eh * 0.15f * open, fill);
            fill.setColor(0xFFFFFFFF);
            canvas.drawCircle(px - ew * 0.14f, py - eh * 0.2f * open, R * 0.055f * open, fill);
            canvas.drawCircle(px + ew * 0.17f, py + eh * 0.06f * open, R * 0.024f * open, fill);
            if (sad) {
                stroke.setStrokeWidth(R * 0.04f);
                canvas.drawLine(ex + side * ew * 0.6f, fy - eh * 0.62f, ex - side * ew * 0.35f, fy - eh * 0.85f, stroke);
            }
        }

        float my = fy + R * 0.2f;
        stroke.setStrokeWidth(R * 0.036f);
        path.rewind();
        if (happy) {
            path.moveTo(fx - R * 0.12f, my);
            path.quadTo(fx, my + R * 0.22f, fx + R * 0.12f, my);
            path.close();
            fill.setColor(MOUTH_FILL);
            canvas.drawPath(path, fill);
        } else if (sad) {
            path.moveTo(fx - R * 0.08f, my + R * 0.06f);
            path.quadTo(fx, my - R * 0.02f, fx + R * 0.08f, my + R * 0.06f);
            canvas.drawPath(path, stroke);
        } else if (sleepy) {
            oval(canvas, fx, my + R * 0.03f, R * 0.03f, R * 0.038f, stroke);
        } else {
            path.moveTo(fx - R * 0.09f, my);
            path.quadTo(fx, my + R * 0.1f, fx + R * 0.09f, my);
            canvas.drawPath(path, stroke);
        }
    }

    private void drawPaws(Canvas canvas) {
        float fx = faceX(), fy = faceY();
        for (int side = -1; side <= 1; side += 2) {
            float x = lerp(side * R * 0.5f + yaw * R * 0.12f, fx + side * R * 0.29f, cover);
            float y = lerp(R * 0.44f, fy + R * 0.03f, cover), rot = 0f;
            if (side == 1 && wave > 0f && cover < 0.5f) {
                x += R * 0.36f * wave;
                y -= R * 0.42f * wave;
                rot = -28f * wave + 18f * wave * (float) Math.sin(time * 20f);
            }
            canvas.save();
            canvas.translate(x, y);
            canvas.rotate(rot);
            oval(canvas, 0, 0, R * 0.19f, R * 0.145f, paw);
            canvas.restore();
        }
    }

    private void oval(Canvas canvas, float x, float y, float rx, float ry, Paint p) {
        rect.set(x - rx, y - ry, x + rx, y + ry);
        canvas.drawOval(rect, p);
    }

    private void drawSparkles(Canvas canvas, float w, float h) {
        float[][] spots = {{0.16f, 0.24f, 0f}, {0.85f, 0.3f, 1.7f}, {0.8f, 0.8f, 3.1f}, {0.13f, 0.72f, 4.4f}};
        for (float[] s : spots) {
            float tw = 0.55f + 0.45f * (float) Math.sin(time * 2.2f + s[2]);
            fill.setColor(SPARKLE);
            fill.setAlpha((int) (255 * (0.35f + 0.65f * tw)));
            star(canvas, w * s[0], h * s[1], R * 0.09f * tw);
        }
        fill.setAlpha(255);
    }

    private void drawParticles(Canvas canvas, float cx, float cy) {
        for (float[] p : particles) {
            fill.setColor(SPARKLE);
            fill.setAlpha((int) (255 * Math.max(0f, p[4])));
            star(canvas, cx + p[0], cy + p[1], R * 0.08f * (0.4f + p[4]));
        }
        fill.setAlpha(255);
    }

    private void drawZzz(Canvas canvas, float cx, float cy) {
        float phase = (time * 0.6f) % 1f;
        text.setColor(alpha(COLORS[colorIndex][2], 0.9f));
        text.setAlpha((int) (255 * (1f - phase)));
        canvas.drawText("z", cx + R * (0.95f + phase * 0.3f), cy - R * (0.8f + phase * 0.6f), text);
        text.setAlpha(255);
    }

    /** Four-point sparkle. */
    private void star(Canvas canvas, float x, float y, float s) {
        path.rewind();
        path.moveTo(x, y - s);
        path.quadTo(x, y, x + s, y);
        path.quadTo(x, y, x, y + s);
        path.quadTo(x, y, x - s, y);
        path.quadTo(x, y, x, y - s);
        canvas.drawPath(path, fill);
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
}

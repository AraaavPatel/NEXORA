package com.nexora.app.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

import com.nexora.app.core.Prefs;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.views.MascotView;

import java.util.Random;

/**
 * Lets Nexo behave like a little pet.
 *
 * When nobody has touched the screen for a few seconds, the Nexo in the page header hops out and
 * wanders around the page: it hops to a spot, looks around, sits, and after a while dozes off.
 * As soon as the user touches the screen it hops back into the header. Tapping the pet itself
 * makes it giggle instead of sending it home.
 */
public class PetController {
    private static final long IDLE_MS = 6000;        // quiet time before Nexo comes out
    private static final long SLEEP_AFTER_MS = 45000; // roaming time before it naps

    private final MainActivity activity;
    private final FrameLayout root;
    private final View nav;
    private final MascotView pet;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final int petW, petH;

    private long lastTouch = SystemClock.uptimeMillis();
    private long outSince;
    private boolean out;           // pet is on the page
    private boolean goingHome;
    private MascotView home;       // the header Nexo it came from
    private ValueAnimator walk;
    private boolean paused;

    PetController(MainActivity activity, View nav) {
        this.activity = activity;
        this.nav = nav;
        root = activity.findViewById(android.R.id.content);
        petW = Ui.dp(activity, 92);
        petH = Ui.dp(activity, 104);
        pet = new MascotView(activity);
        pet.setInteractive(false);
        pet.setVisibility(View.GONE);
        pet.setElevation(Ui.dp(activity, 24));
        pet.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        // Tapping the pet: giggle and keep playing
        pet.setOnClickListener(v -> {
            pet.setSleepy(false);
            outSince = SystemClock.uptimeMillis();
            pet.cheer();
        });
        root.addView(pet, new FrameLayout.LayoutParams(petW, petH));
    }

    // ------------------------------------------------------------------ hooks from the activity

    /** Every touch on the screen. Returns nothing; the touch still reaches the page. */
    void onTouch(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_DOWN) return;
        lastTouch = SystemClock.uptimeMillis();
        if (out && !goingHome && !hits(e)) goHome();
    }

    void onResume() {
        paused = false;
        lastTouch = SystemClock.uptimeMillis();
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 1000);
    }

    void onPause() {
        paused = true;
        handler.removeCallbacksAndMessages(null);
        hideNow();
    }

    /** Tabs changed: the header Nexo is a new one, so put the pet away at once. */
    void onPageChanged() {
        lastTouch = SystemClock.uptimeMillis();
        hideNow();
    }

    // ------------------------------------------------------------------ behaviour

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (paused) return;
            long now = SystemClock.uptimeMillis();
            if (!out && Prefs.petRoams() && now - lastTouch > IDLE_MS) comeOut();
            handler.postDelayed(this, 1000);
        }
    };

    private boolean hits(MotionEvent e) {
        if (pet.getVisibility() != View.VISIBLE) return false;
        int[] at = new int[2];
        pet.getLocationOnScreen(at);
        float x = e.getRawX(), y = e.getRawY();
        return x >= at[0] && x <= at[0] + pet.getWidth() && y >= at[1] && y <= at[1] + pet.getHeight();
    }

    /** The visible header Nexo of the current page, or null. */
    private MascotView headerNexo() {
        androidx.fragment.app.Fragment f = activity.getSupportFragmentManager().findFragmentById(com.nexora.app.R.id.container);
        if (f == null || f.getView() == null) return null;
        View v = f.getView().findViewById(com.nexora.app.R.id.heroNexo);
        if (!(v instanceof MascotView) || !v.isShown()) return null;
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        if (at[1] + v.getHeight() / 2 < 0) return null; // scrolled off the top
        return (MascotView) v;
    }

    /** Position (in the root) where the pet lines up with a view. */
    private float[] spotOf(View v) {
        int[] a = new int[2], r = new int[2];
        v.getLocationInWindow(a);
        root.getLocationInWindow(r);
        float x = a[0] - r[0] + v.getWidth() / 2f - petW / 2f;
        // the dome's floor sits at 56% of each view's height
        float y = a[1] - r[1] + v.getHeight() * 0.56f - petH * 0.56f;
        return new float[]{x, y};
    }

    private void comeOut() {
        MascotView h = headerNexo();
        if (h == null || root.getWidth() == 0) return;
        home = h;
        out = true;
        goingHome = false;
        outSince = SystemClock.uptimeMillis();
        float[] s = spotOf(h);
        pet.setColor(h.getColor());
        pet.setSleepy(false);
        pet.setX(s[0]);
        pet.setY(s[1]);
        float scale = (float) h.getWidth() / petW;
        pet.setScaleX(scale);
        pet.setScaleY(scale);
        pet.setAlpha(1f);
        pet.setVisibility(View.VISIBLE);
        h.animate().alpha(0f).setDuration(120).start();
        pet.animate().scaleX(1f).scaleY(1f).setDuration(260).start();
        pet.cheer();
        // a first hop off the header, then roam
        handler.postDelayed(this::wander, 350);
    }

    private void wander() {
        if (!out || goingHome) return;
        long now = SystemClock.uptimeMillis();
        if (now - outSince > SLEEP_AFTER_MS) {     // tired: nap where it is
            pet.setWalking(0f);
            pet.setSleepy(true);
            return;
        }
        // pick a spot on the page, above the bottom bar and below the status area
        int pad = Ui.dp(activity, 6);
        float minX = pad, maxX = root.getWidth() - petW - pad;
        float minY = Ui.dp(activity, 70);
        float bottom = nav != null && nav.getVisibility() == View.VISIBLE ? nav.getTop() : root.getHeight();
        float maxY = bottom - petH + Ui.dp(activity, 6);
        if (maxX <= minX || maxY <= minY) return;
        float tx = minX + random.nextFloat() * (maxX - minX);
        float ty = minY + random.nextFloat() * (maxY - minY);
        // prefer short trips so it potters around instead of zooming
        float dx = tx - pet.getX(), dy = ty - pet.getY();
        float max = Ui.dp(activity, 220);
        float d = (float) Math.hypot(dx, dy);
        if (d > max) { tx = pet.getX() + dx / d * max; ty = pet.getY() + dy / d * max; }
        hopTo(tx, ty, false, () -> {
            idleBehaviour();
            handler.postDelayed(this::wander, 1400 + random.nextInt(2600));
        });
    }

    /** Something cute while standing still. */
    private void idleBehaviour() {
        int pick = random.nextInt(4);
        if (pick == 0) {
            pet.glance(-1f);
            handler.postDelayed(() -> pet.glance(1f), 700);
        } else if (pick == 1) {
            pet.cheer();
        } else if (pick == 2) {
            pet.land();
        }
    }

    /** Hops along a straight line in small bounces. */
    private void hopTo(float tx, float ty, boolean fast, Runnable done) {
        if (walk != null) walk.cancel();
        final float sx = pet.getX(), sy = pet.getY();
        float dist = (float) Math.hypot(tx - sx, ty - sy);
        final int hops = Math.max(1, Math.round(dist / Ui.dp(activity, fast ? 60 : 42)));
        final float hopH = Ui.dp(activity, fast ? 16 : 12);
        pet.setWalking(Math.signum(tx - sx) * Math.min(1f, Math.abs(tx - sx) / Ui.dp(activity, 40)));
        walk = ValueAnimator.ofFloat(0f, 1f);
        walk.setDuration((long) hops * (fast ? 260 : 380));
        walk.setInterpolator(new LinearInterpolator());
        final int[] lastHop = {0};
        walk.addUpdateListener(a -> {
            float p = (float) a.getAnimatedValue();
            // ease each hop: move mostly while in the air
            float hp = p * hops;
            int n = Math.min(hops - 1, (int) hp);
            float local = hp - n;
            float eased = (n + (float) (0.5 - 0.5 * Math.cos(Math.PI * local))) / hops;
            pet.setX(sx + (tx - sx) * eased);
            pet.setY(sy + (ty - sy) * eased);
            pet.setHop((float) Math.sin(Math.PI * local) * hopH);
            if (n != lastHop[0]) { lastHop[0] = n; pet.land(); }
        });
        walk.addListener(new AnimatorListenerAdapter() {
            boolean cancelled;
            @Override public void onAnimationCancel(Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(Animator a) {
                pet.setHop(0f);
                pet.setWalking(0f);
                if (!cancelled) { pet.land(); if (done != null) done.run(); }
            }
        });
        walk.start();
    }

    /** Hops back into the header and hands over to the header Nexo. */
    private void goHome() {
        goingHome = true;
        handler.removeCallbacksAndMessages(null);
        if (!paused) handler.postDelayed(tick, 1000);
        pet.setSleepy(false);
        MascotView h = home != null && home.isShown() ? home : null;
        if (h == null) { fadeOut(); return; }
        int[] at = new int[2];
        h.getLocationOnScreen(at);
        if (at[1] + h.getHeight() / 2 < 0) { fadeOut(); return; }
        float[] s = spotOf(h);
        hopTo(s[0], s[1], true, () -> {
            float scale = (float) h.getWidth() / petW;
            pet.animate().scaleX(scale).scaleY(scale).setDuration(160).withEndAction(() -> {
                pet.setVisibility(View.GONE);
                h.animate().alpha(1f).setDuration(120).start();
                out = false;
                goingHome = false;
            }).start();
        });
    }

    private void fadeOut() {
        pet.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(220).withEndAction(this::hideNow).start();
    }

    private void hideNow() {
        if (walk != null) walk.cancel();
        pet.animate().cancel();
        pet.setVisibility(View.GONE);
        pet.setHop(0f);
        pet.setWalking(0f);
        if (home != null) home.setAlpha(1f);
        out = false;
        goingHome = false;
    }
}

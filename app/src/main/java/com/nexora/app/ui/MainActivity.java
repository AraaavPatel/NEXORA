package com.nexora.app.ui;

import android.content.Intent;
import android.os.Bundle;

import androidx.fragment.app.Fragment;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.nexora.app.R;
import com.nexora.app.core.Prefs;
import com.nexora.app.ui.admin.AcademicsFragment;
import com.nexora.app.ui.admin.AdminHomeFragment;
import com.nexora.app.ui.admin.ControlFragment;
import com.nexora.app.ui.admin.PeopleFragment;
import com.nexora.app.ui.faculty.FacultyHomeFragment;
import com.nexora.app.ui.faculty.ReviewFragment;
import com.nexora.app.ui.faculty.SessionsFragment;
import com.nexora.app.ui.student.CorrectionsFragment;
import com.nexora.app.ui.student.HistoryFragment;
import com.nexora.app.ui.student.ScanFragment;
import com.nexora.app.ui.student.StudentHomeFragment;

/** Hosts the role's tabs. Each role gets its own bottom navigation. */
public class MainActivity extends BaseActivity {
    private String role;
    private PetController pet;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        role = Prefs.role();
        if (Prefs.token() == null || role.isEmpty()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_main);
        BottomNavigationView nav = findViewById(R.id.nav);
        nav.inflateMenu(role.equals("student") ? R.menu.nav_student : role.equals("faculty") ? R.menu.nav_faculty : R.menu.nav_admin);
        adaptNav(nav);
        nav.setOnItemSelectedListener(item -> {
            bounce(nav.findViewById(item.getItemId()));
            show(fragmentFor(item.getItemId()));
            return true;
        });
        nav.setOnItemReselectedListener(item -> {});
        if (savedInstanceState == null) show(fragmentFor(R.id.nav_1));
        pet = new PetController(this, nav);
    }

    /** Every touch: tells the pet Nexo the user is back (it hops home unless the pet itself was tapped). */
    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        if (pet != null) pet.onTouch(ev);
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pet != null) pet.onResume();
        refreshMyProfile();
    }

    /** If the admin renamed this user (or changed their class), pick up the new details and redraw the page. */
    private void refreshMyProfile() {
        if (Prefs.token() == null) return;
        String before = com.nexora.app.core.J.str(Prefs.user(), "name") + "|" + com.nexora.app.core.J.str(Prefs.user(), "email");
        com.nexora.app.core.Api.get("auth/me", data -> {
            com.google.gson.JsonObject u = data.getAsJsonObject().has("user") && data.getAsJsonObject().get("user").isJsonObject()
                    ? data.getAsJsonObject().getAsJsonObject("user") : null;
            if (u == null || isFinishing()) return;
            Prefs.saveUser(u);
            String after = com.nexora.app.core.J.str(u, "name") + "|" + com.nexora.app.core.J.str(u, "email");
            if (!after.equals(before)) {
                BottomNavigationView nav = findViewById(R.id.nav);
                show(fragmentFor(nav.getSelectedItemId()));
            }
        }, e -> { });
    }

    @Override
    protected void onPause() {
        if (pet != null) pet.onPause();
        super.onPause();
    }

    /** The tapped tab hops up and wiggles. */
    private void bounce(android.view.View item) {
        if (item == null) return;
        android.view.View icon = firstImage(item);
        android.view.View target = icon != null ? icon : item;
        target.animate().cancel();
        target.setScaleX(0.7f);
        target.setScaleY(0.7f);
        target.setRotation(-12f);
        target.animate().scaleX(1f).scaleY(1f).rotation(0f).setDuration(480)
                .setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start();
    }

    private static android.view.View firstImage(android.view.View v) {
        if (v instanceof android.widget.ImageView) return v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.view.View f = firstImage(g.getChildAt(i));
                if (f != null) return f;
            }
        }
        return null;
    }

    /** Icon-only floating bar, sized to its icons and centred. */
    private void adaptNav(BottomNavigationView nav) {
        // Android 15+: the bar would add the system navigation-bar height as bottom padding, which squeezes it
        // and pushes the icons onto their labels. The bar floats above the system area, so it needs none.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(nav, (v, insets) -> insets);
        nav.setPadding(0, 0, 0, 0);
        // Icons only. Tab names stay as content descriptions (TalkBack) and long-press tooltips.
        nav.setLabelVisibilityMode(com.google.android.material.navigation.NavigationBarView.LABEL_VISIBILITY_UNLABELED);
        int w = getResources().getConfiguration().screenWidthDp;
        int items = nav.getMenu().size();
        // Keep the bar compact: about 64dp per icon, centred, never wider than the screen allows
        int barDp = Math.min(w - 32, Math.max(240, items * 68 + 24));
        android.view.ViewGroup.MarginLayoutParams lp = (android.view.ViewGroup.MarginLayoutParams) nav.getLayoutParams();
        int m = com.nexora.app.core.Ui.dp(this, (w - barDp) / 2f);
        lp.setMarginStart(m);
        lp.setMarginEnd(m);
        nav.setLayoutParams(lp);
    }

    private Fragment fragmentFor(int id) {
        int n = id == R.id.nav_1 ? 1 : id == R.id.nav_2 ? 2 : id == R.id.nav_3 ? 3 : id == R.id.nav_4 ? 4 : 5;
        switch (role) {
            case "student":
                return n == 1 ? new StudentHomeFragment() : n == 2 ? new ScanFragment() : n == 3 ? new HistoryFragment()
                        : n == 4 ? new CorrectionsFragment() : new ProfileFragment();
            case "faculty":
                return n == 1 ? new FacultyHomeFragment() : n == 2 ? new SessionsFragment() : n == 3 ? new ReviewFragment() : new ProfileFragment();
            default:
                return n == 1 ? new AdminHomeFragment() : n == 2 ? new PeopleFragment() : n == 3 ? new AcademicsFragment()
                        : n == 4 ? new ControlFragment() : new ProfileFragment();
        }
    }

    private void show(Fragment f) {
        if (pet != null) pet.onPageChanged();
        getSupportFragmentManager().beginTransaction()
                .setCustomAnimations(R.anim.tab_enter, R.anim.tab_exit)
                .replace(R.id.container, f).commit();
    }
}

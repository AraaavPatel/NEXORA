package com.nexora.app.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Prefs;
import com.nexora.app.core.Ui;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Scrollable page with a gradient banner and pull-to-refresh. Subclasses fill {@link #body}. */
public abstract class PageFragment extends Fragment {
    protected LinearLayout body;
    protected SwipeRefreshLayout swipe;

    protected abstract String overline();
    protected abstract String title();
    protected abstract void load();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        View v = inflater.inflate(R.layout.fragment_page, container, false);
        ((TextView) v.findViewById(R.id.overline)).setText(overline());
        ((TextView) v.findViewById(R.id.pageTitle)).setText(title());
        ((TextView) v.findViewById(R.id.heroDate)).setText(
                LocalDate.now().format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault())).toUpperCase(Locale.getDefault()));
        com.nexora.app.ui.views.MascotView nexo = v.findViewById(R.id.heroNexo);
        nexo.setInteractive(false); // no tilt sensor for the small one; tapping still works
        TextView avatar = v.findViewById(R.id.avatar);
        String name = J.str(Prefs.user(), "name");
        if (name.isEmpty()) avatar.setVisibility(View.GONE);
        else {
            avatar.setText(Ui.initials(name));
            avatar.setTextColor(Ui.attr(requireContext(), R.attr.nxBentoOnInk));
            android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
            ring.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            ring.setColor(Ui.attr(requireContext(), R.attr.nxBentoInk));
            avatar.setBackground(ring);
        }
        body = v.findViewById(R.id.body);
        Ui.fitPage(v);
        Ui.animateChildren(body);
        swipe = v.findViewById(R.id.swipe);
        swipe.setColorSchemeColors(Ui.attr(requireContext(), R.attr.nxDanger), Ui.attr(requireContext(), R.attr.nxTileBlue));
        swipe.setOnRefreshListener(this::load);

        // Banner text drops in gently when the page opens.
        ViewGroup hero = v.findViewById(R.id.hero);
        for (int i = 0; i < hero.getChildCount(); i++) {
            View h = hero.getChildAt(i);
            h.setAlpha(0f);
            h.setTranslationY(-Ui.dp(requireContext(), 12));
            h.animate().alpha(1f).translationY(0f).setStartDelay(i * 90L).setDuration(460).setInterpolator(Ui.smooth()).start();
        }
        return v;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        swipe.setRefreshing(true);
        load();
    }

    protected boolean alive() { return isAdded() && getView() != null; }

    protected void done() { if (alive()) swipe.setRefreshing(false); }

    protected void showError(Api.ApiError e) {
        if (!alive()) return;
        done();
        if (body.getChildCount() == 0) body.addView(Ui.empty(requireContext(), e.message + "\n\nPull down to try again."));
        else Ui.toast(requireContext(), e.message);
    }

    /** Switches the bottom bar to another tab (used by tappable bento tiles). */
    protected void goTab(int navId) {
        com.google.android.material.bottomnavigation.BottomNavigationView nav = requireActivity().findViewById(R.id.nav);
        if (nav != null) nav.setSelectedItemId(navId);
    }
}

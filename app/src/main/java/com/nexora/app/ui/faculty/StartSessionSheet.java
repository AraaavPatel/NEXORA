package com.nexora.app.ui.faculty;

import android.app.Activity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.gson.JsonObject;
import com.nexora.app.R;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;

import java.util.ArrayList;
import java.util.List;

/** Faculty chooses the lecture and QR refresh interval (presets or custom within admin limits). */
public final class StartSessionSheet {
    public interface Started { void run(String sessionId); }

    private static final int[] PRESETS = {30, 60, 120, 180, 300};

    private StartSessionSheet() {}

    static String fmt(int s) {
        if (s < 60) return s + "s";
        return s % 60 == 0 ? (s / 60) + " min" : (s / 60) + "m " + (s % 60) + "s";
    }

    public static void show(Activity a, List<JsonObject> allocations, JsonObject limits, String allocationId,
                            String timetableId, String room, Started started) {
        int min = limits == null ? 30 : J.i(limits, "min");
        int max = limits == null ? 300 : J.i(limits, "max");
        BottomSheetDialog sheet = new BottomSheetDialog(a);
        View v = a.getLayoutInflater().inflate(R.layout.sheet_start_session, null);

        Spinner lecture = v.findViewById(R.id.lecture);
        List<String> labels = new ArrayList<>();
        int selected = 0;
        for (int n = 0; n < allocations.size(); n++) {
            JsonObject x = allocations.get(n);
            labels.add(J.str(x, "subject_name") + " · " + J.str(x, "class"));
            if (allocationId != null && J.str(x, "id").equals(allocationId)) selected = n;
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, labels);
        lecture.setAdapter(adapter);
        lecture.setSelection(selected);

        EditText roomInput = v.findViewById(R.id.room);
        if (room != null) roomInput.setText(room);

        final int[] interval = {min};
        for (int p : PRESETS) if (p >= min && p <= max) { interval[0] = p; break; }

        LinearLayout presets = v.findViewById(R.id.presets);
        View customBox = v.findViewById(R.id.customBox);
        TextView customValue = v.findViewById(R.id.customValue);
        SeekBar seek = v.findViewById(R.id.customSeek);
        ((TextView) v.findViewById(R.id.limits)).setText("Allowed by admin: " + fmt(min) + " – " + fmt(max));
        seek.setMax(Math.max(1, (max - min) / 5));

        List<TextView> chips = new ArrayList<>();
        Runnable refresh = () -> {
            for (TextView chip : chips) {
                boolean on = chip.getTag().equals(customBox.getVisibility() == View.VISIBLE ? -1 : interval[0]);
                chip.setBackgroundResource(on ? R.drawable.neu_button_primary : R.drawable.neu_button);
                chip.setTextColor(Ui.attr(a, on ? R.attr.nxOnAccent : R.attr.nxText));
            }
            customValue.setText(fmt(interval[0]));
        };
        List<Integer> options = new ArrayList<>();
        for (int p : PRESETS) if (p >= min && p <= max) options.add(p);
        options.add(-1);
        LinearLayout line = null;
        for (int n = 0; n < options.size(); n++) {
            if (n % 3 == 0) {
                line = new LinearLayout(a);
                presets.addView(line);
            }
            int value = options.get(n);
            TextView chip = Ui.text(a, value == -1 ? "Custom" : fmt(value), 14, R.attr.nxText, true);
            chip.setTag(value);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setPadding(0, Ui.dp(a, 14), 0, Ui.dp(a, 16));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(Ui.dp(a, 4), Ui.dp(a, 4), Ui.dp(a, 4), Ui.dp(a, 4));
            chip.setOnClickListener(x -> {
                if (value == -1) {
                    customBox.setVisibility(View.VISIBLE);
                    seek.setProgress((interval[0] - min) / 5);
                } else {
                    customBox.setVisibility(View.GONE);
                    interval[0] = value;
                }
                refresh.run();
            });
            chips.add(chip);
            line.addView(chip, lp);
        }
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                interval[0] = Math.min(max, min + p * 5);
                refresh.run();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        refresh.run();

        final int[] range = {10};
        LinearLayout ranges = v.findViewById(R.id.ranges);
        int[] rangeValues = {0, 5, 10, 15, 20};
        List<TextView> rangeChips = new ArrayList<>();
        Runnable rangeRefresh = () -> {
            for (TextView chip : rangeChips) {
                boolean on = (Integer) chip.getTag() == range[0];
                chip.setBackgroundResource(on ? R.drawable.neu_button_primary : R.drawable.neu_button);
                chip.setTextColor(Ui.attr(a, on ? R.attr.nxOnAccent : R.attr.nxText));
            }
        };
        for (int rv : rangeValues) {
            TextView chip = Ui.text(a, rv == 0 ? "Off" : rv + " m", 13, R.attr.nxText, true);
            chip.setTag(rv);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 14));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(Ui.dp(a, 3), Ui.dp(a, 4), Ui.dp(a, 3), Ui.dp(a, 4));
            chip.setOnClickListener(x -> { range[0] = rv; rangeRefresh.run(); });
            rangeChips.add(chip);
            ranges.addView(chip, lp);
        }
        rangeRefresh.run();

        TextView error = v.findViewById(R.id.error);
        View go = v.findViewById(R.id.start);
        go.setOnClickListener(x -> {
            if (allocations.isEmpty()) return;
            JsonObject alloc = allocations.get(lecture.getSelectedItemPosition());
            String allocId = J.str(alloc, "id");
            String r = roomInput.getText().toString().trim();
            JsonObject body = J.obj("allocation_id", allocId, "interval_seconds", interval[0],
                    "timetable_id", allocationId != null && allocationId.equals(allocId) ? timetableId : null,
                    "room", r.isEmpty() ? null : r, "range_meters", range[0]);
            go.setEnabled(false);
            error.setVisibility(View.GONE);
            Api.post("faculty/sessions", body, d -> {
                sheet.dismiss();
                started.run(J.str(d.getAsJsonObject(), "id"));
            }, e -> {
                go.setEnabled(true);
                error.setText(e.message);
                error.setVisibility(View.VISIBLE);
            });
        });

        sheet.setContentView(v);
        sheet.show();
    }
}

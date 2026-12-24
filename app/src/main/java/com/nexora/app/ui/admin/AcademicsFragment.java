package com.nexora.app.ui.admin;

import android.content.Context;
import android.content.Intent;

import com.nexora.app.core.Ui;
import com.nexora.app.ui.PageFragment;

public class AcademicsFragment extends PageFragment {
    @Override protected String overline() { return "Administrator"; }
    @Override protected String title() { return "Academics"; }

    @Override
    protected void load() {
        Context c = requireContext();
        body.removeAllViews();
        String[][] entries = {
                {"departments", "Departments", "Codes and names"},
                {"classes", "Classes", "Semesters and divisions"},
                {"subjects", "Subjects", "Subject catalogue"},
                {"allocations", "Subject allocation", "Assign subjects to faculty"},
                {"timetables", "Timetable", "Weekly lecture slots"},
        };
        for (String[] e : entries) {
            body.addView(Ui.row(body, e[1], e[2], null, v ->
                    startActivity(new Intent(c, ResourceListActivity.class).putExtra(ResourceListActivity.EXTRA_RESOURCE, e[0]))));
        }
        done();
    }
}

package com.nexora.app.ui;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import com.nexora.app.core.ThemeManager;
import com.nexora.app.core.Ui;

/** Applies the chosen NEXORA style before any view is created. */
public abstract class BaseActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        getWindow().setBackgroundDrawable(new com.nexora.app.core.AppBackground(this));
    }

    /** Runs right after setContentView: adapts the screen to the device width. */
    @Override
    public void onContentChanged() {
        super.onContentChanged();
        Ui.fitPage(findViewById(android.R.id.content));
    }
}

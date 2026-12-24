package com.nexora.app;

import android.app.Application;
import android.content.Intent;

import com.nexora.app.core.Api;
import com.nexora.app.core.CrashLog;
import com.nexora.app.core.Prefs;
import com.nexora.app.ui.LoginActivity;

public class NexoraApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
        Prefs.init(this);
        // Firebase keeps the sign-in; if it was lost (e.g. app data cleared), drop the saved session too.
        if (com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser() == null) Prefs.clearSession();
        Api.init(this, () -> {
            // Token expired or revoked: clear it and return to sign in.
            Prefs.clearSession();
            Intent i = new Intent(this, LoginActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
        });
    }
}

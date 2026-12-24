package com.nexora.app.ui.student;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonObject;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;
import com.nexora.app.R;
import com.nexora.app.ble.BleProximity;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.PageFragment;

/** Three ways to mark attendance: live camera, the 6-character code, or a screenshot / photo of the QR. */
public class ScanFragment extends PageFragment {

    private final ActivityResultLauncher<String[]> blePerms = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), r -> { if (alive()) load(); });

    private final ActivityResultLauncher<String> pickImage = registerForActivityResult(
            new ActivityResultContracts.GetContent(), this::scanImage);

    @Override protected String overline() { return "Attendance"; }
    @Override protected String title() { return "Mark attendance"; }

    @Override
    protected void load() {
        Context c = requireContext();
        body.removeAllViews();
        if (!com.nexora.app.ble.BleSupport.hasPermissions(c)) blePerms.launch(com.nexora.app.ble.BleSupport.permissions());
        LinearLayout card = Ui.card(c);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(Ui.dp(c, 24), Ui.dp(c, 24), Ui.dp(c, 26), Ui.dp(c, 26));

        ImageView icon = new ImageView(c);
        icon.setImageResource(R.drawable.ic_scan);
        icon.setBackgroundResource(R.drawable.neu_inset);
        int p = Ui.dp(c, 30);
        icon.setPadding(p, p, p, p);
        card.addView(icon, new LinearLayout.LayoutParams(Ui.dp(c, 150), Ui.dp(c, 150)));

        TextView t = Ui.text(c, "Scan the live QR on your faculty's screen, or type the 6-character code shown under it.", 15, R.attr.nxText, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(c, 20), 0, Ui.dp(c, 4));
        card.addView(t);
        TextView t2 = Ui.text(c, "Codes change on a timer, so use the one showing now.", 13, R.attr.nxMuted, false);
        t2.setGravity(Gravity.CENTER);
        card.addView(t2);
        card.addView(Ui.space(c, 14));
        card.addView(Ui.button(c, "Scan with camera", 1, v -> startActivity(new Intent(c, ScanActivity.class))));
        card.addView(Ui.button(c, "Enter code", 0, v -> enterCode()));
        card.addView(Ui.button(c, "Scan from photo or screenshot", 0, v -> pickImage.launch("image/*")));
        body.addView(card);
        body.addView(new NetworkStatusView(c));
        done();
    }

    private void enterCode() {
        Context c = requireContext();
        EditText input = new EditText(c);
        input.setHint("e.g. K7QP2M");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6), new InputFilter.AllCaps()});
        input.setTextSize(24);
        input.setLetterSpacing(0.3f);
        input.setGravity(Gravity.CENTER);
        FrameLayout wrap = new FrameLayout(c);
        wrap.setPadding(Ui.dp(c, 22), Ui.dp(c, 8), Ui.dp(c, 22), 0);
        wrap.addView(input);
        AlertDialog d = new MaterialAlertDialogBuilder(c).setTitle("Enter attendance code").setView(wrap)
                .setNegativeButton("Cancel", null).setPositiveButton("Mark present", null).create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String code = input.getText().toString().trim();
            if (code.length() != 6) {
                input.setError("Enter all 6 characters");
                return;
            }
            d.dismiss();
            submit(code);
        }));
        d.show();
    }

    private void scanImage(Uri uri) {
        if (uri == null || !alive()) return;
        Context c = requireContext();
        try {
            InputImage image = InputImage.fromFilePath(c, uri);
            BarcodeScanner scanner = BarcodeScanning.getClient(new BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build());
            scanner.process(image)
                    .addOnSuccessListener(codes -> {
                        String raw = null;
                        for (Barcode b : codes) if (b.getRawValue() != null) { raw = b.getRawValue(); break; }
                        if (raw == null) showResult(null, "No QR code found in that image. Try a clearer screenshot.");
                        else submit(raw);
                    })
                    .addOnFailureListener(e -> showResult(null, "Could not read that image."))
                    .addOnCompleteListener(x -> scanner.close());
        } catch (Exception e) {
            showResult(null, "Could not open that image.");
        }
    }

    /** Listens for the faculty's Bluetooth signal for a few seconds, then sends the scan with the reading. */
    private void submit(String payload) {
        if (!alive()) return;
        AlertDialog wait = new MaterialAlertDialogBuilder(requireContext()).setTitle("Checking distance")
                .setMessage("Looking for your faculty's Bluetooth signal…").setCancelable(false).show();
        BleProximity.scanFor(requireContext(), 6000, (reading, problem) -> {
            wait.dismiss();
            JsonObject body = J.obj("payload", payload);
            if (reading != null) body.add("ble", reading);
            Api.post("student/attendance/mark", body, d -> showResult(d.getAsJsonObject(), null), e -> showResult(null, e.message));
        });
    }

    private void showResult(JsonObject ok, String error) {
        if (!alive()) return;
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(ok != null ? "✓  Scan saved" : "Not marked")
                .setMessage(ok != null ? J.str(ok, "subject") + "\n" + Ui.fmt(J.str(ok, "marked_at"))
                        + "\n\nYour faculty's phone confirms it as Present (right away when online, or after syncing)." : error)
                .setPositiveButton("OK", null)
                .show();
    }
}

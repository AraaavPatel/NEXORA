package com.nexora.app.ui.student;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.OptIn;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExperimentalGetImage;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.gson.JsonObject;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;
import com.nexora.app.R;
import com.nexora.app.ble.BleProximity;
import com.nexora.app.ble.BleSupport;
import com.nexora.app.core.Api;
import com.nexora.app.core.J;
import com.nexora.app.core.Ui;
import com.nexora.app.ui.BaseActivity;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** CameraX preview + ML Kit QR detection. Sends the raw QR text to the server, which validates everything. */
public class ScanActivity extends BaseActivity {
    private PreviewView preview;
    private View progress;
    private TextView status;
    private Camera camera;
    private boolean torch = false;
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private ExecutorService executor;
    private BarcodeScanner scanner;

    private final BleProximity proximity = new BleProximity();

    private final ActivityResultLauncher<String[]> permission = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera();
                else status.setText("Camera permission is off. Allow camera access for NEXORA in Settings > Apps.");
                startBluetooth();
            });

    private void startBluetooth() {
        String problem = proximity.start(this);
        status.setText(problem == null ? "Hold the QR code inside the frame. Looking for your faculty's Bluetooth…" : "⚠ " + problem);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scan);
        // Scan line glides up and down inside the frame
        View line = findViewById(R.id.scanLine);
        android.animation.ObjectAnimator sweep = android.animation.ObjectAnimator.ofFloat(line, View.TRANSLATION_Y, 0f, Ui.dp(this, 208));
        sweep.setDuration(1600);
        sweep.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        sweep.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        sweep.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        sweep.start();
        preview = findViewById(R.id.preview);
        progress = findViewById(R.id.progress);
        status = findViewById(R.id.status);
        findViewById(R.id.close).setOnClickListener(v -> finish());
        findViewById(R.id.torch).setOnClickListener(v -> {
            if (camera != null && camera.getCameraInfo().hasFlashUnit()) {
                torch = !torch;
                camera.getCameraControl().enableTorch(torch);
            }
        });
        executor = Executors.newSingleThreadExecutor();
        scanner = BarcodeScanning.getClient(new BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build());

        boolean camera = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        if (camera && BleSupport.hasPermissions(this)) {
            startCamera();
            startBluetooth();
        } else {
            String[] ble = BleSupport.permissions();
            String[] all = new String[ble.length + 1];
            all[0] = Manifest.permission.CAMERA;
            System.arraycopy(ble, 0, all, 1, ble.length);
            permission.launch(all);
        }
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                ProcessCameraProvider provider = future.get();
                Preview p = new Preview.Builder().build();
                p.setSurfaceProvider(preview.getSurfaceProvider());
                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();
                analysis.setAnalyzer(executor, this::analyze);
                provider.unbindAll();
                camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, p, analysis);
            } catch (Exception e) {
                status.setText("The camera could not start: " + e.getMessage());
            }
        }, ContextCompat.getMainExecutor(this));
    }

    @OptIn(markerClass = ExperimentalGetImage.class)
    private void analyze(ImageProxy proxy) {
        if (busy.get() || proxy.getImage() == null) {
            proxy.close();
            return;
        }
        InputImage image = InputImage.fromMediaImage(proxy.getImage(), proxy.getImageInfo().getRotationDegrees());
        scanner.process(image)
                .addOnSuccessListener(codes -> {
                    for (Barcode b : codes) {
                        String raw = b.getRawValue();
                        if (raw != null && !raw.isEmpty() && busy.compareAndSet(false, true)) {
                            runOnUiThread(() -> submit(raw));
                            break;
                        }
                    }
                })
                .addOnCompleteListener(t -> proxy.close());
    }

    private void submit(String payload) {
        progress.setVisibility(View.VISIBLE);
        submitWhenNear(payload, 0);
    }

    /** Waits up to about 5 seconds for the faculty's Bluetooth signal, then sends the scan with the best reading. */
    private void submitWhenNear(String payload, int tries) {
        JsonObject ble = proximity.latest(15000);
        if (ble == null && tries < 16) {
            status.setText("QR read. Checking you're near your faculty…");
            preview.postDelayed(() -> submitWhenNear(payload, tries + 1), 300);
            return;
        }
        JsonObject body = J.obj("payload", payload);
        if (ble != null) body.add("ble", ble);
        Api.post("student/attendance/mark", body,
                d -> showResult(d.getAsJsonObject(), null),
                e -> showResult(null, e.message));
    }

    private void showResult(JsonObject ok, String error) {
        progress.setVisibility(View.GONE);
        if (isFinishing()) return;
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        View v = getLayoutInflater().inflate(R.layout.sheet_scan_result, null);
        TextView icon = v.findViewById(R.id.icon);
        TextView title = v.findViewById(R.id.title);
        TextView msg = v.findViewById(R.id.message);
        boolean flagged = ok != null && J.b(ok, "flagged");
        int color = Ui.attr(this, ok == null ? R.attr.nxDanger : flagged ? R.attr.nxWarning : R.attr.nxSuccess);
        icon.setText(ok == null ? "✕" : "✓");
        icon.setTextColor(color);
        com.nexora.app.ui.views.MascotView nexo = v.findViewById(R.id.nexo);
        nexo.setInteractive(false);
        nexo.postDelayed(() -> { if (ok == null) nexo.sad(); else nexo.celebrate(); }, 300);
        boolean pending = ok != null && "pending".equals(J.str(ok, "status"));
        title.setText(ok == null ? "Not marked" : pending ? "Scan saved" : "Marked present");
        msg.setText(ok == null ? error : J.str(ok, "subject") + "\n" + Ui.fmt(J.str(ok, "marked_at"))
                + (pending ? "\n\nYour faculty's phone confirms it within seconds when online (or later, after syncing). Check History for \"Present\"." : "")
                + (flagged ? "\n\nYour faculty will review this record." : ""));
        View again = v.findViewById(R.id.again);
        again.setVisibility(ok == null ? View.VISIBLE : View.GONE);
        again.setOnClickListener(x -> {
            sheet.dismiss();
            busy.set(false);
        });
        v.findViewById(R.id.done).setOnClickListener(x -> {
            sheet.dismiss();
            finish();
        });
        sheet.setCancelable(false);
        sheet.setContentView(v);
        sheet.show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        proximity.stop();
        if (executor != null) executor.shutdown();
        if (scanner != null) scanner.close();
    }
}

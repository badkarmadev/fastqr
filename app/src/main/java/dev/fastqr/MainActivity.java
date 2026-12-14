package dev.fastqr;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiNetworkSuggestion;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.Size;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.annotation.OptIn;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExperimentalGetImage;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.MeteringPoint;
import androidx.camera.core.Preview;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.ZoomSuggestionOptions;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;

import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends ComponentActivity {

    private static final int REQ_CAMERA = 1;

    private PreviewView previewView;
    private ImageButton torchButton;
    private TextView resultView;

    private final ExecutorService analysisExecutor = Executors.newSingleThreadExecutor();
    private ProcessCameraProvider cameraProvider;
    private Camera camera;
    private BarcodeScanner scanner;
    private boolean torchOn;

    /** Set once a code has been handled, so one code fires exactly one action. */
    private volatile boolean handled;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        previewView = findViewById(R.id.preview);
        torchButton = findViewById(R.id.torch);
        resultView = findViewById(R.id.result);

        torchButton.setOnClickListener(v -> toggleTorch());
        resultView.setOnClickListener(v -> searchText(resultView.getText().toString()));
        previewView.setOnTouchListener(this::onPreviewTouch);

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Coming back to the app: scan again.
        handled = false;
        resultView.setVisibility(View.GONE);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_CAMERA) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                startCamera();
            } else {
                Toast.makeText(this, R.string.need_camera, Toast.LENGTH_LONG).show();
                finish();
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (scanner != null) scanner.close();
        analysisExecutor.shutdown();
    }

    // ---------------------------------------------------------------- camera

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                cameraProvider = future.get();
                bindCamera();
            } catch (Exception e) {
                Toast.makeText(this, e.toString(), Toast.LENGTH_LONG).show();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void bindCamera() {
        // 720p analysis: enough detail for small codes, small enough for ~every frame.
        ResolutionSelector resolution = new ResolutionSelector.Builder()
                .setResolutionStrategy(new ResolutionStrategy(new Size(1280, 720),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build();

        Preview preview = new Preview.Builder().build();
        preview.setSurfaceProvider(previewView.getSurfaceProvider());

        ImageAnalysis analysis = new ImageAnalysis.Builder()
                .setResolutionSelector(resolution)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build();

        cameraProvider.unbindAll();
        camera = cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA,
                preview, analysis);

        torchButton.setVisibility(camera.getCameraInfo().hasFlashUnit() ? View.VISIBLE : View.GONE);

        scanner = createScanner();
        analysis.setAnalyzer(analysisExecutor, this::analyze);
    }

    private BarcodeScanner createScanner() {
        BarcodeScannerOptions.Builder options = new BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS);

        // Auto-zoom: ML Kit zooms in on its own when a code is detected but too small/far.
        Float maxZoom = camera.getCameraInfo().getZoomState().getValue() != null
                ? camera.getCameraInfo().getZoomState().getValue().getMaxZoomRatio() : null;
        if (maxZoom != null && maxZoom > 1f) {
            options.setZoomSuggestionOptions(new ZoomSuggestionOptions.Builder(zoom -> {
                camera.getCameraControl().setZoomRatio(zoom);
                return true;
            }).setMaxSupportedZoomRatio(Math.min(maxZoom, 5f)).build());
        }
        return BarcodeScanning.getClient(options.build());
    }

    @OptIn(markerClass = ExperimentalGetImage.class)
    private void analyze(ImageProxy proxy) {
        if (handled || proxy.getImage() == null) {
            proxy.close();
            return;
        }
        InputImage image = InputImage.fromMediaImage(proxy.getImage(),
                proxy.getImageInfo().getRotationDegrees());
        scanner.process(image)
                .addOnSuccessListener(analysisExecutor, barcodes -> {
                    if (!handled && !barcodes.isEmpty()) {
                        Barcode b = barcodes.get(0);
                        if (b.getRawValue() != null && !b.getRawValue().isEmpty()) {
                            handled = true;
                            runOnUiThread(() -> onBarcode(b));
                        }
                    }
                })
                .addOnCompleteListener(analysisExecutor, t -> proxy.close());
    }

    private void toggleTorch() {
        if (camera == null) return;
        torchOn = !torchOn;
        camera.getCameraControl().enableTorch(torchOn);
        torchButton.setImageResource(torchOn ? R.drawable.ic_torch_on : R.drawable.ic_torch_off);
    }

    private boolean onPreviewTouch(View v, MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP && camera != null) {
            MeteringPoint point = previewView.getMeteringPointFactory().createPoint(e.getX(), e.getY());
            camera.getCameraControl().startFocusAndMetering(
                    new FocusMeteringAction.Builder(point).build());
            v.performClick();
        }
        return true;
    }

    // ---------------------------------------------------------------- results

    private void onBarcode(Barcode b) {
        vibrate();
        String raw = b.getRawValue();

        switch (b.getValueType()) {
            case Barcode.TYPE_WIFI:
                connectWifi(raw, b.getWifi());
                return;
            case Barcode.TYPE_URL:
                String url = b.getUrl() != null && b.getUrl().getUrl() != null
                        ? b.getUrl().getUrl() : raw;
                openUrl(url);
                return;
            case Barcode.TYPE_PHONE:
                if (b.getPhone() != null && b.getPhone().getNumber() != null) {
                    launch(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + b.getPhone().getNumber())));
                    return;
                }
                break;
            case Barcode.TYPE_EMAIL:
            case Barcode.TYPE_SMS:
            case Barcode.TYPE_GEO:
                if (raw.contains(":") && tryView(raw)) return;
                break;
        }

        // Plain text, product barcode, anything else.
        String trimmed = raw.trim();
        if (looksLikeUrl(trimmed)) {
            openUrl(trimmed);
            return;
        }
        copy(raw);
        resultView.setText(raw);
        resultView.setVisibility(View.VISIBLE);
        Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
        // Allow scanning the next code after a short pause.
        resultView.postDelayed(() -> handled = false, 1500);
    }

    private static boolean looksLikeUrl(String s) {
        String l = s.toLowerCase(Locale.ROOT);
        return !s.contains(" ") && (l.startsWith("http://") || l.startsWith("https://")
                || l.startsWith("www."));
    }

    private void openUrl(String url) {
        String l = url.toLowerCase(Locale.ROOT);
        if (!l.matches("^[a-z][a-z0-9+.-]*:.*")) url = "https://" + url;
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        // App links (YouTube, Spotify...) are left to Android. Only when nothing but browsers
        // can open the link and Android would ask "which browser?", go straight to Chrome.
        PackageManager pm = getPackageManager();
        ResolveInfo ri = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
        boolean isChooser = ri == null || "android".equals(ri.activityInfo.packageName)
                || ri.activityInfo.name.contains("ResolverActivity");
        if (isChooser && isInstalled("com.android.chrome") && onlyBrowsersHandle(i)) {
            i.setPackage("com.android.chrome");
        }

        launch(i);
    }

    private boolean onlyBrowsersHandle(Intent link) {
        PackageManager pm = getPackageManager();
        java.util.Set<String> browsers = new java.util.HashSet<>();
        Intent generic = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/"))
                .addCategory(Intent.CATEGORY_BROWSABLE);
        for (ResolveInfo r : pm.queryIntentActivities(generic, PackageManager.MATCH_ALL)) {
            browsers.add(r.activityInfo.packageName);
        }
        for (ResolveInfo r : pm.queryIntentActivities(link, PackageManager.MATCH_DEFAULT_ONLY)) {
            if (!browsers.contains(r.activityInfo.packageName)) return false;
        }
        return true;
    }

    private boolean tryView(String uri) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(uri)));
            finish();
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        }
    }

    private void launch(Intent i) {
        try {
            startActivity(i);
            finish();
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show();
            handled = false;
        }
    }

    // ---------------------------------------------------------------- wi-fi

    private void connectWifi(String raw, Barcode.WiFi wifi) {
        String ssid = wifi != null ? wifi.getSsid() : field(raw, "S");
        String pass = wifi != null ? wifi.getPassword() : field(raw, "P");
        String type = field(raw, "T");
        if (type == null) type = "";
        type = type.toUpperCase(Locale.ROOT);
        boolean hidden = "true".equalsIgnoreCase(field(raw, "H"));
        if (ssid == null || ssid.isEmpty()) {
            Toast.makeText(this, R.string.bad_wifi, Toast.LENGTH_SHORT).show();
            handled = false;
            return;
        }
        boolean open = pass == null || pass.isEmpty() || type.equals("NOPASS");
        boolean wep = type.equals("WEP");

        Toast.makeText(this, getString(R.string.wifi_connecting, ssid), Toast.LENGTH_SHORT).show();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !wep) {
            WifiNetworkSuggestion.Builder sb = new WifiNetworkSuggestion.Builder().setSsid(ssid);
            if (!open) {
                if (type.equals("SAE") || type.equals("WPA3")) sb.setWpa3Passphrase(pass);
                else sb.setWpa2Passphrase(pass);
            }
            if (hidden) sb.setIsHiddenSsid(true);
            ArrayList<WifiNetworkSuggestion> list = new ArrayList<>();
            list.add(sb.build());
            Intent i = new Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
                    .putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, list);
            try {
                startActivity(i);
                finish();
                return;
            } catch (ActivityNotFoundException ignored) {
                // fall through to the manual path
            }
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && connectLegacy(ssid, pass, open, wep, hidden)) {
            finish();
            return;
        }

        // Last resort: password to clipboard and open Wi-Fi settings.
        if (!open) copy(pass);
        Toast.makeText(this, R.string.wifi_manual, Toast.LENGTH_LONG).show();
        launch(new Intent(Settings.ACTION_WIFI_SETTINGS));
    }

    @SuppressWarnings("deprecation")
    private boolean connectLegacy(String ssid, String pass, boolean open, boolean wep, boolean hidden) {
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        if (wm == null) return false;
        if (!wm.isWifiEnabled()) wm.setWifiEnabled(true);
        WifiConfiguration c = new WifiConfiguration();
        c.SSID = "\"" + ssid + "\"";
        c.hiddenSSID = hidden;
        if (open) {
            c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
        } else if (wep) {
            c.wepKeys[0] = "\"" + pass + "\"";
            c.wepTxKeyIndex = 0;
            c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
            c.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.SHARED);
        } else {
            c.preSharedKey = "\"" + pass + "\"";
        }
        int id = wm.addNetwork(c);
        if (id == -1) return false;
        wm.disconnect();
        wm.enableNetwork(id, true);
        wm.reconnect();
        return true;
    }

    /** Reads a field like S:, P:, T:, H: from a WIFI: payload (handles \; escapes). */
    private static String field(String raw, String key) {
        if (raw == null) return null;
        Matcher m = Pattern.compile("[:;]" + key + ":((?:\\\\.|[^;\\\\])*)").matcher(raw);
        if (!m.find()) return null;
        return m.group(1).replaceAll("\\\\(.)", "$1");
    }

    // ---------------------------------------------------------------- misc

    private void vibrate() {
        Vibrator v = getSystemService(Vibrator.class);
        if (v == null || !v.hasVibrator()) return;
        v.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    private void copy(String text) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("QR", text));
    }

    private void searchText(String text) {
        launch(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/search?q=" + Uri.encode(text))));
    }

    private boolean isInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }
}

package com.winlator;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

public class DeckLauncherActivity extends AppCompatActivity {
    private WebView webView;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUI();

        webView = new WebView(this);
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null); // Scroll smooth di HP low-end
        setContentView(webView);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setDatabaseEnabled(true);

        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new WinlatorDeckBridge(), "AndroidBridge");

        requestStoragePermissions();
        webView.loadUrl("file:///android_asset/index.html");
    }

    private void requestStoragePermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                try {
                    Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                    i.setData(Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                }
            }
        } else {
            String[] perms = {
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            };
            boolean need = false;
            for (String p : perms) {
                if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) need = true;
            }
            if (need) ActivityCompat.requestPermissions(this, perms, 101);
        }
    }

    private void hideSystemUI() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );
    }

    private class WinlatorDeckBridge {
        @JavascriptInterface
        public String scanGameFolder(String folderPath) {
            String[] req = {
                "BF1942.exe",
                "Mods/bf1942/init.con",
                "Mods/bf1942/Archives/standardMesh.rfa",
                "Mods/bf1942/Archives/texture.rfa",
                "Settings/VideoDefault.con",
                "BF1942.ico"
            };
            File root = new File(folderPath);
            JSONArray arr = new JSONArray();
            for (String rel : req) {
                File f = new File(root, rel);
                try {
                    JSONObject o = new JSONObject();
                    o.put("path", rel);
                    o.put("found", f.exists());
                    o.put("size", f.exists() ? Math.max(1, f.length() / 1024) + " KB" : "MISSING");
                    arr.put(o);
                } catch (Exception ignored) {}
            }
            return arr.toString();
        }

        @JavascriptInterface
        public boolean applyLowEndPreset(String folderPath, int width, int height, String quality, String api) {
            try {
                File settingsDir = new File(folderPath, "Settings");
                if (!settingsDir.exists()) settingsDir.mkdirs();

                int tex = 0, dist = 45, eff = 0, shd = 0, lm = 0;
                if ("MEDIUM".equalsIgnoreCase(quality)) {
                    tex = 1; dist = 75; eff = 1; shd = 1; lm = 1;
                } else if ("HIGHER".equalsIgnoreCase(quality)) {
                    tex = 2; dist = 100; eff = 2; shd = 2; lm = 1;
                }

                String videoCon = "rem === BF1942 Deck Auto-Config (" + quality + " / " + api + ") ===\n"
                    + "renderer.setFullScreen 1\n"
                    + "renderer.globalLodRadius 1\n"
                    + "renderer.setGameDisplayMode " + width + " " + height + " 16 0\n"
                    + "renderer.setTextureQuality " + tex + "\n"
                    + "renderer.setViewDistance " + dist + "\n"
                    + "renderer.setEffectsQuality " + eff + "\n"
                    + "renderer.setShadows " + shd + "\n"
                    + "renderer.setLightMaps " + lm + "\n";

                File out = new File(settingsDir, "VideoDefault.con");
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    fos.write(videoCon.getBytes(StandardCharsets.UTF_8));
                }
                return true;
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(
                    DeckLauncherActivity.this,
                    "Gagal menulis VideoDefault.con: " + e.getMessage(),
                    Toast.LENGTH_LONG
                ).show());
                return false;
            }
        }

        @JavascriptInterface
        public void launchGameDirect(String folderPath, String activeMod, String quality, String res, String api) {
            runOnUiThread(() -> {
                try {
                    String[] wh = res.split("x");
                    int w = Integer.parseInt(wh[0]);
                    int h = Integer.parseInt(wh[1]);
                    applyLowEndPreset(folderPath, w, h, quality, api);

                    // Coba lompat langsung ke layar in-game (Container 1)
                    Intent direct = new Intent(DeckLauncherActivity.this, XServerDisplayActivity.class);
                    direct.putExtra("container_id", 1);
                    startActivity(direct);
                } catch (Exception e) {
                    Toast.makeText(DeckLauncherActivity.this, "Container belum siap, membuka pengaturan mesin...", Toast.LENGTH_SHORT).show();
                    startActivity(new Intent(DeckLauncherActivity.this, MainActivity.class));
                }
            });
        }

        @JavascriptInterface
        public void openWinlatorEngine(String info) {
            runOnUiThread(() -> startActivity(new Intent(DeckLauncherActivity.this, MainActivity.class)));
        }
    }
  }
          

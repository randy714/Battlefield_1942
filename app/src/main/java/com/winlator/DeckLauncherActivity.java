package com.winlator;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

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
        webView.loadUrl("file:///android_asset/index.html");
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

                runOnUiThread(() -> Toast.makeText(
                    DeckLauncherActivity.this,
                    "Preset " + quality + " (" + width + "x" + height + ") tersimpan ke VideoDefault.con",
                    Toast.LENGTH_SHORT
                ).show());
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
        public void openWinlatorEngine(String info) {
            runOnUiThread(() -> {
                Toast.makeText(DeckLauncherActivity.this, "Membuka mesin Winlator...", Toast.LENGTH_SHORT).show();
                Intent intent = new Intent(DeckLauncherActivity.this, MainActivity.class);
                startActivity(intent);
            });
        }
    }
}

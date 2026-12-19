package com.winlator;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.res.AssetManager;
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

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

public class DeckLauncherActivity extends AppCompatActivity {
    private WebView webView;
    private volatile boolean extracting = false;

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

    private void reportProgress(int pct, String status, String detail, int step, boolean done) {
        final String js = "window.onSetupProgress && window.onSetupProgress("
            + pct + ","
            + quoteJs(status) + ","
            + quoteJs(detail) + ","
            + step + ","
            + done + ");";
        runOnUiThread(() -> webView.evaluateJavascript(js, null));
    }

    private String quoteJs(String s) {
        if (s == null) return "\"\"";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + "\"";
    }

    private String readText(File f) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        } catch (Exception ignored) {}
        return sb.toString();
    }

    private File getImageFsDir() {
        return new File(getFilesDir(), "imagefs");
    }

    private File getContainerDir(int id) {
        return new File(getImageFsDir(), "home/xuser-" + id);
    }

    private boolean isRootfsReady() {
        File img = getImageFsDir();
        return new File(img, "usr/bin/wine").exists()
            || new File(img, "opt/wine/bin/wine").exists()
            || new File(img, ".bf1942_rootfs_ok").exists();
    }

    private int countContainers() {
        File home = new File(getImageFsDir(), "home");
        File[] list = home.listFiles();
        if (list == null) return 0;
        int c = 0;
        for (File f : list) {
            if (f.isDirectory() && f.getName().startsWith("xuser-")) c++;
        }
        return c;
    }

    private boolean assetExists(String name) {
        try {
            String[] list = getAssets().list("");
            if (list == null) return false;
            for (String item : list) {
                if (item.equals(name)) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    /**
     * Ekstrak arsip .tzst / .tar.zst memakai ZstdInputStream + TarArchiveInputStream
     * bawaan Winlator via reflection agar selalu lolos compile di berbagai versi Winlator.
     */
    private boolean extractTarZstAsset(String assetName, File destDir, int startPct, int endPct, String label, int step) {
        if (!assetExists(assetName)) return false;
        destDir.mkdirs();
        try {
            AssetManager am = getAssets();
            InputStream raw = new BufferedInputStream(am.open(assetName));
            Class<?> zstdCls = Class.forName("com.github.luben.zstd.ZstdInputStream");
            Constructor<?> zstdCtor = zstdCls.getConstructor(InputStream.class);
            InputStream zstdIn = (InputStream) zstdCtor.newInstance(raw);

            Class<?> tarCls = Class.forName("org.apache.commons.compress.archivers.tar.TarArchiveInputStream");
            Constructor<?> tarCtor = tarCls.getConstructor(InputStream.class);
            Object tarIn = tarCtor.newInstance(zstdIn);

            Method getNext = tarCls.getMethod("getNextTarEntry");
            Method readBuf = tarCls.getMethod("read", byte[].class, int.class, int.class);
            Method closeTar = tarCls.getMethod("close");

            byte[] buf = new byte[65536];
            int count = 0;
            Object entry;
            while ((entry = getNext.invoke(tarIn)) != null) {
                Method getName = entry.getClass().getMethod("getName");
                Method isDir = entry.getClass().getMethod("isDirectory");
                Method isSym = entry.getClass().getMethod("isSymbolicLink");
                Method getMode = entry.getClass().getMethod("getMode");

                String name = (String) getName.invoke(entry);
                if (name == null || name.isEmpty()) continue;
                File out = new File(destDir, name);

                if (Boolean.TRUE.equals(isDir.invoke(entry))) {
                    out.mkdirs();
                } else if (Boolean.TRUE.equals(isSym.invoke(entry))) {
                    try {
                        Method getLinkName = entry.getClass().getMethod("getLinkName");
                        String target = (String) getLinkName.invoke(entry);
                        if (out.getParentFile() != null) out.getParentFile().mkdirs();
                        if (out.exists()) out.delete();
                        Class<?> osCls = Class.forName("android.system.Os");
                        Method sym = osCls.getMethod("symlink", String.class, String.class);
                        sym.invoke(null, target, out.getAbsolutePath());
                    } catch (Exception ignored) {}
                } else {
                    if (out.getParentFile() != null) out.getParentFile().mkdirs();
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        int n;
                        while ((n = (int) readBuf.invoke(tarIn, buf, 0, buf.length)) > 0) {
                            fos.write(buf, 0, n);
                        }
                    }
                    try {
                        int mode = (int) getMode.invoke(entry);
                        if ((mode & 0111) != 0) out.setExecutable(true, false);
                    } catch (Exception ignored) {}
                }

                count++;
                if (count % 40 == 0) {
                    int pct = Math.min(endPct, startPct + ((count / 40) % Math.max(1, endPct - startPct)));
                    reportProgress(pct, label, name, step, false);
                }
            }
            closeTar.invoke(tarIn);
            return true;
        } catch (Exception e) {
            reportProgress(startPct, label + " (fallback)", e.getMessage(), step, false);
            return false;
        }
    }

    private boolean writeContainerConfig(JSONObject j) {
        try {
            File cDir = getContainerDir(1);
            cDir.mkdirs();
            new File(cDir, "Desktop").mkdirs();

            int w = j.optInt("width", 854);
            int h = j.optInt("height", 480);
            String driver = j.optString("graphicsDriver", "virgl");
            String dxwrapper = j.optString("dxwrapper", "wined3d");
            String boxPreset = j.optString("box64Preset", "PERFORMANCE");
            int latency = j.optInt("audioLatency", 90);
            boolean fastMath = j.optBoolean("fastMath", true);
            boolean csmt = j.optBoolean("csmt", false);

            String envVars = "BOX64_DYNAREC=1 "
                + "BOX64_DYNAREC_FASTMATH=" + (fastMath ? "1" : "0") + " "
                + "BOX64_DYNAREC_BIGBLOCK=" + (fastMath ? "1" : "0") + " "
                + "MESA_EXTENSION_MAX_YEAR=2003 "
                + "MESA_GL_VERSION_OVERRIDE=3.3 "
                + "WINE_D3D_CONFIG=\"renderer=gl\" "
                + "WINE_CSMT=" + (csmt ? "enabled" : "disabled") + " "
                + "PULSE_LATENCY_MSEC=" + latency + " "
                + "AUDIODRIVER=opensles";

            JSONObject cfg = new JSONObject();
            cfg.put("id", 1);
            cfg.put("name", "Battlefield 1942");
            cfg.put("screenSize", w + "x" + h);
            cfg.put("envVars", envVars);
            cfg.put("graphicsDriver", driver);
            cfg.put("dxwrapper", dxwrapper);
            cfg.put("audioDriver", latency == 60 ? "pulseaudio" : "alsa");
            cfg.put("box64Preset", boxPreset);
            cfg.put("wincomponents", "direct3d=1,directsound=1,directmusic=1,directshow=0,directplay=1");
            cfg.put("drives", "D:/storage/emulated/0/DownloadE:/storage/emulated/0");
            cfg.put("showFPS", true);
            cfg.put("startupSelection", 1);

            File out = new File(cDir, ".container");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(cfg.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            // Write VideoDefault.con in game folder as well
            String folder = j.optString("gameFolder", "/storage/emulated/0/Games/BF1942");
            String quality = j.optString("quality", "LOWER");
            String api = j.optString("api", "OpenGL");
            writeVideoDefaultCon(folder, w, h, quality, api);
            // Ensure auto BF1942.desktop shortcut exists
            createAutoShortcut(new File(cDir, "Desktop"), folder, out, j.optBoolean("forceFullscreen", true));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean writeVideoDefaultCon(String folderPath, int width, int height, String quality, String api) {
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

            try (FileOutputStream fos = new FileOutputStream(new File(settingsDir, "VideoDefault.con"))) {
                fos.write(videoCon.getBytes(StandardCharsets.UTF_8));
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String mapPathToWineDrive(String gameFolder, File containerFile) {
        String cleanFolder = gameFolder == null ? "/storage/emulated/0/Games/BF1942" : gameFolder.replaceAll("/+$", "");
        try {
            if (containerFile != null && containerFile.exists()) {
                JSONObject json = new JSONObject(readText(containerFile));
                String drives = json.optString("drives", "");
                String[] tokens = drives.split("(?=[A-Z]:)");
                String bestDrive = null;
                String bestPrefix = "";
                for (String t : tokens) {
                    if (t.length() < 3 || t.charAt(1) != ':') continue;
                    String letter = t.substring(0, 1);
                    String target = t.substring(2).replaceAll("/+$", "");
                    if (!target.isEmpty() && cleanFolder.startsWith(target) && target.length() > bestPrefix.length()) {
                        bestDrive = letter;
                        bestPrefix = target;
                    }
                }
                if (bestDrive != null) {
                    String rel = cleanFolder.substring(bestPrefix.length()).replace('/', '\\');
                    return bestDrive + ":" + rel + "\\BF1942.exe";
                }
            }
        } catch (Exception ignored) {}
        return "Z:" + cleanFolder.replace('/', '\\') + "\\BF1942.exe";
    }

    private File createAutoShortcut(File desktopDir, String gameFolder, File containerFile, boolean forceFs) {
        try {
            if (!desktopDir.exists()) desktopDir.mkdirs();
            String wineExe = mapPathToWineDrive(gameFolder, containerFile);
            int lastSlash = wineExe.lastIndexOf('\\');
            String workDir = lastSlash > 0 ? wineExe.substring(0, lastSlash) : "Z:\\";

            String desktopContent = "[Desktop Entry]\n"
                + "Name=Battlefield 1942\n"
                + "Exec=env WINEPREFIX=\"/home/xuser/.wine\" wine \"" + wineExe + "\" +restart 1\n"
                + "Type=Application\n"
                + "StartupNotify=true\n"
                + "Path=" + workDir + "\n"
                + "\n"
                + "[Extra Data]\n"
                + "forceFullscreen=" + (forceFs ? "true" : "false") + "\n";

            File out = new File(desktopDir, "Battlefield 1942.desktop");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(desktopContent.getBytes(StandardCharsets.UTF_8));
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private boolean launchDirectInGame(String gameFolder) {
        File cDir = getContainerDir(1);
        File desktopDir = new File(cDir, "Desktop");
        File shortcut = new File(desktopDir, "Battlefield 1942.desktop");
        if (!shortcut.exists()) {
            File containerFile = new File(cDir, ".container");
            shortcut = createAutoShortcut(desktopDir, gameFolder, containerFile, true);
        }
        if (cDir.exists() && shortcut != null && shortcut.exists()) {
            Intent intent = new Intent(DeckLauncherActivity.this, XServerDisplayActivity.class);
            intent.putExtra("container_id", 1);
            intent.putExtra("shortcut_path", shortcut.getAbsolutePath());
            startActivity(intent);
            return true;
        }
        return false;
    }

    private class WinlatorDeckBridge {
        @JavascriptInterface
        public String getRuntimeState() {
            try {
                JSONObject o = new JSONObject();
                o.put("rootfsReady", isRootfsReady());
                o.put("containerReady", getContainerDir(1).exists() && new File(getContainerDir(1), ".container").exists());
                o.put("containerCount", countContainers());
                return o.toString();
            } catch (Exception e) {
                return "{\"rootfsReady\":false,\"containerReady\":false,\"containerCount\":0}";
            }
        }

        @JavascriptInterface
        public void startRootfsExtraction(String jsonConfig) {
            if (extracting) return;
            extracting = true;
            new Thread(() -> {
                try {
                    JSONObject cfg = new JSONObject(jsonConfig == null ? "{}" : jsonConfig);
                    File imgDir = getImageFsDir();
                    reportProgress(5, "Mengekstrak rootfs.tzst...", "Menyiapkan sistem Linux & Wine", 1, false);
                    boolean ok = extractTarZstAsset("rootfs.tzst", imgDir, 5, 55, "Mengekstrak rootfs.tzst...", 1);
                    if (assetExists("rootfs_patches.tzst")) {
                        extractTarZstAsset("rootfs_patches.tzst", imgDir, 56, 70, "Memasang patch Linux...", 1);
                    }
                    reportProgress(72, "Menyiapkan Audio & Box64...", "Mengekstrak pulseaudio.tzst", 2, false);
                    if (assetExists("pulseaudio.tzst")) {
                        extractTarZstAsset("pulseaudio.tzst", new File(getFilesDir(), "pulseaudio"), 72, 82, "Menyiapkan PulseAudio...", 2);
                    }
                    if (ok) {
                        new File(imgDir, ".bf1942_rootfs_ok").createNewFile();
                    }
                    reportProgress(85, "Membuat Container #1 Battlefield 1942...", "Menulis xuser-1/.container & VideoDefault.con", 3, false);
                    if (assetExists("container_pattern.tzst")) {
                        extractTarZstAsset("container_pattern.tzst", getContainerDir(1), 86, 95, "Mengekstrak pola container...", 3);
                    }
                    writeContainerConfig(cfg);
                    reportProgress(100, "Selesai! Engine siap dimainkan.", "Container #1 aktif & siap in-game.", 3, true);
                } catch (Exception e) {
                    reportProgress(0, "Gagal ekstrak: " + e.getMessage(), "Coba tekan Ekstrak Ulang Linux", 1, true);
                } finally {
                    extracting = false;
                }
            }).start();
        }

        @JavascriptInterface
        public boolean createOrUpdateContainer(String jsonConfig) {
            try {
                return writeContainerConfig(new JSONObject(jsonConfig == null ? "{}" : jsonConfig));
            } catch (Exception e) {
                return false;
            }
        }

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
            boolean ok = writeVideoDefaultCon(folderPath, width, height, quality, api);
            runOnUiThread(() -> Toast.makeText(
                DeckLauncherActivity.this,
                ok ? ("Preset " + quality + " (" + width + "x" + height + ") tersimpan") : "Gagal menulis VideoDefault.con",
                Toast.LENGTH_SHORT
            ).show());
            return ok;
        }

        @JavascriptInterface
        public void openWinlatorEngine(String gameFolder) {
            runOnUiThread(() -> {
                if (!isRootfsReady()) {
                    Toast.makeText(DeckLauncherActivity.this, "Menyiapkan Linux rootfs dulu di layar ini...", Toast.LENGTH_SHORT).show();
                    startRootfsExtraction("{}");
                    return;
                }
                if (launchDirectInGame(gameFolder)) {
                    Toast.makeText(DeckLauncherActivity.this, "Masuk ke Battlefield 1942...", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(DeckLauncherActivity.this, "Membuat Container #1 otomatis...", Toast.LENGTH_SHORT).show();
                    try {
                        JSONObject cfg = new JSONObject();
                        cfg.put("gameFolder", gameFolder);
                        writeContainerConfig(cfg);
                        launchDirectInGame(gameFolder);
                    } catch (Exception ignored) {}
                }
            });
        }
    }
}

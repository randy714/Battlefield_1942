package com.winlator;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.SharedPreferences;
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

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.winlator.core.TarCompressorUtils;
import com.winlator.xenvironment.RootFS;
import com.winlator.xenvironment.RootFSInstaller;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicLong;

public class DeckLauncherActivity extends AppCompatActivity {
    private static final int REQ_STORAGE = 1001;
    private static final int REQ_MANAGE_STORAGE = 1002;
    private static final String DEFAULT_GAME_FOLDER_NAME = "Games/BF1942";
    private static final String PREFS_NAME = "bf1942_launcher_prefs";
    private static final String KEY_ASKED_ALL_FILES = "asked_all_files";
    private static final String KEY_SAVED_GAME_FOLDER = "saved_game_folder";

    private WebView webView;
    private boolean extractionStarted = false;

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
        s.setCacheMode(WebSettings.LOAD_DEFAULT);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                checkAndRequestStoragePermission();
            }
        });
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new WinlatorDeckBridge(), "AndroidBridge");
        webView.loadUrl("file:///android_asset/index.html");
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUI();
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

    private boolean hasFullStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager()
                || ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
        } else {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
        }
    }

    private void checkAndRequestStoragePermission() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        if (hasFullStoragePermission()) {
            startLinuxSetupIfNeeded();
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!prefs.getBoolean(KEY_ASKED_ALL_FILES, false)) {
                prefs.edit().putBoolean(KEY_ASKED_ALL_FILES, true).apply();
                try {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                    intent.setData(Uri.parse("package:" + getPackageName()));
                    startActivityForResult(intent, REQ_MANAGE_STORAGE);
                    return;
                } catch (Exception e) {
                    try {
                        Intent intent = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                        startActivityForResult(intent, REQ_MANAGE_STORAGE);
                        return;
                    } catch (Exception ignored) {}
                }
            }
            startLinuxSetupIfNeeded();
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                }, REQ_STORAGE);
                return;
            }
            startLinuxSetupIfNeeded();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_MANAGE_STORAGE) {
            startLinuxSetupIfNeeded();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STORAGE) {
            startLinuxSetupIfNeeded();
        }
    }

    private void saveGameFolderPreference(String folderPath) {
        if (folderPath == null || folderPath.trim().isEmpty()) return;
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        prefs.edit().putString(KEY_SAVED_GAME_FOLDER, folderPath.trim()).apply();
    }

    private File getLauncherGameFolder() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String savedPath = prefs.getString(KEY_SAVED_GAME_FOLDER, null);
        if (savedPath != null && !savedPath.trim().isEmpty()) {
            File savedDir = new File(savedPath.trim());
            if (savedDir.exists() || savedDir.mkdirs()) {
                return savedDir;
            }
        }

        if (hasFullStoragePermission()) {
            File extRoot = Environment.getExternalStorageDirectory();
            File gameDir = new File(extRoot, DEFAULT_GAME_FOLDER_NAME);
            if (gameDir.exists() || gameDir.mkdirs()) {
                saveGameFolderPreference(gameDir.getAbsolutePath());
                return gameDir;
            }
        }
        File appExt = getExternalFilesDir(null);
        if (appExt != null) {
            File gameDir = new File(appExt, DEFAULT_GAME_FOLDER_NAME);
            if (!gameDir.exists()) gameDir.mkdirs();
            return gameDir;
        }
        File internal = new File(getFilesDir(), DEFAULT_GAME_FOLDER_NAME);
        if (!internal.exists()) internal.mkdirs();
        return internal;
    }

    private String getDriveDRootPath() {
        if (hasFullStoragePermission()) {
            return Environment.getExternalStorageDirectory().getAbsolutePath();
        }
        File appExt = getExternalFilesDir(null);
        return appExt != null ? appExt.getAbsolutePath() : getFilesDir().getAbsolutePath();
    }

    private void ensureGameFolderStructure(File gameDir) {
        if (!gameDir.exists()) gameDir.mkdirs();
        String[] subDirs = {
            "Mods/bf1942/Archives",
            "Settings",
            "Screenshots"
        };
        for (String sub : subDirs) {
            File d = new File(gameDir, sub);
            if (!d.exists()) d.mkdirs();
        }
    }

    private void startLinuxSetupIfNeeded() {
        if (extractionStarted) return;
        extractionStarted = true;

        File gameDir = getLauncherGameFolder();
        ensureGameFolderStructure(gameDir);

        new Thread(() -> {
            try {
                tryInstallRootFS();
                notifyUI("onSetupProgress", 92, "Preparing Container #1 Battlefield 1942...");

                tryCreateContainer1ByReflection();
                applyMasterServerPatch();
                ensureDriveMappingToGameFolder();
                notifyUI("onSetupProgress", 100, "Container #1 ready! Folder: " + gameDir.getAbsolutePath());
            } catch (Throwable e) {
                notifyUI("onSetupProgress", 0, "Setup failed: " + e.getMessage());
            }
        }).start();
    }

    private void tryInstallRootFS() {
        try {
            RootFS rootFS = RootFS.find(this);
            if (rootFS.isValid() && rootFS.getVersion() >= RootFSInstaller.LATEST_VERSION) {
                notifyUI("onSetupProgress", 90, "Linux RootFS is ready!");
                return;
            }

            File rootDir = rootFS.getRootDir();
            if (!rootDir.exists()) rootDir.mkdirs();

            notifyUI("onSetupProgress", 10, "Extracting rootfs.tzst...");
            final long contentLength = TarCompressorUtils.getContentLength(TarCompressorUtils.Type.ZSTD, this, RootFSInstaller.FILENAME, rootDir);
            final AtomicLong totalSizeRef = new AtomicLong();

            boolean success = TarCompressorUtils.extract(
                TarCompressorUtils.Type.ZSTD,
                this,
                RootFSInstaller.FILENAME,
                rootDir,
                (file, size) -> {
                    if (size > 0) {
                        long totalSize = totalSizeRef.addAndGet(size);
                        int progress = contentLength > 0
                            ? (int) (((float) totalSize / contentLength) * 80) + 10
                            : 50;
                        if (progress > 90) progress = 90;
                        notifyUI("onSetupProgress", progress, "Extracting Linux: " + progress + "%");
                    }
                    return file;
                }
            );

            if (success) {
                rootFS.createRFSVersionFile(RootFSInstaller.LATEST_VERSION);
                notifyUI("onSetupProgress", 90, "Linux extraction complete!");
            } else {
                notifyUI("onSetupProgress", 0, "FAILED: rootfs.tzst not found or corrupted.");
            }
        } catch (Throwable e) {
            notifyUI("onSetupProgress", 0, "Linux extraction error: " + e.getMessage());
        }
    }

    private void tryCreateContainer1ByReflection() {
        try {
            Class<?> cmClass = Class.forName("com.winlator.container.ContainerManager");
            Constructor<?> ctor = cmClass.getConstructor(android.content.Context.class);
            Object cm = ctor.newInstance(DeckLauncherActivity.this);

            Method getById = cmClass.getMethod("getContainerById", int.class);
            Object existing = getById.invoke(cm, 1);
            if (existing != null) return;

            boolean adreno = isAdreno();
            String renderer = adreno ? "vulkan" : "opengl";
            String driveD = getDriveDRootPath();
            String downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).getAbsolutePath();

            JSONObject data = new JSONObject();
            data.put("name", "BF1942");
            data.put("screenSize", "1280x720");
            data.put("envVars", getRendererEnvVars(renderer, adreno ? "60" : "90", true));
            data.put("graphicsDriver", adreno ? "turnip" : "virgl");
            data.put("dxwrapper", adreno ? "dxvk" : "wined3d");
            data.put("audioDriver", "pulseaudio");
            data.put("box64Preset", "PERFORMANCE");
            data.put("wincomponents", "direct3d=1,directsound=1,directmusic=0,directshow=0,directplay=1,vcrun2010=0,wmdecoder=0");
            data.put("drives", "D:" + driveD + "E:" + downloads);

            try {
                Method createSync = cmClass.getMethod("createContainer", JSONObject.class);
                createSync.invoke(cm, data);
                return;
            } catch (NoSuchMethodException ignored) {}

            File containerDir = new File(getFilesDir(), "imagefs/home/xuser-1");
            if (!containerDir.exists()) containerDir.mkdirs();
            File containerFile = new File(containerDir, ".container");
            try (FileOutputStream fos = new FileOutputStream(containerFile)) {
                fos.write(data.toString(2).getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {}
    }

    private void ensureDriveMappingToGameFolder() {
        try {
            File containerFile = new File(getFilesDir(), "imagefs/home/xuser-1/.container");
            if (!containerFile.exists()) return;

            String driveD = getDriveDRootPath();
            String downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).getAbsolutePath();

            byte[] bytes = Files.readAllBytes(containerFile.toPath());
            JSONObject json = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            json.put("drives", "D:" + driveD + "E:" + downloads);
            json.put("wincomponents", "direct3d=1,directsound=1,directmusic=0,directshow=0,directplay=1,vcrun2010=0,wmdecoder=0");

            try (FileOutputStream fos = new FileOutputStream(containerFile)) {
                fos.write(json.toString(2).getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {}
    }

    private void applyMasterServerPatch() {
        try {
            File hostsFile = new File(getFilesDir(), "imagefs/etc/hosts");
            if (!hostsFile.getParentFile().exists()) hostsFile.getParentFile().mkdirs();
            String existing = hostsFile.exists()
                ? new String(Files.readAllBytes(hostsFile.toPath()), StandardCharsets.UTF_8)
                : "127.0.0.1 localhost\n";
            if (!existing.contains("gamespy.com")) {
                String bf1942Hosts = "\n# BF1942 Community Master Server Redirect (OpenSpy / bflist)\n"
                    + "157.90.159.136 master.gamespy.com\n"
                    + "157.90.159.136 ms5.gamespy.com\n"
                    + "157.90.159.136 bfield1942.ms5.gamespy.com\n"
                    + "157.90.159.136 bfield1942.available.gamespy.com\n"
                    + "157.90.159.136 bfield1942.master.gamespy.com\n"
                    + "157.90.159.136 bfield1942.natneg1.gamespy.com\n"
                    + "157.90.159.136 bfield1942.natneg2.gamespy.com\n";
                try (FileOutputStream fos = new FileOutputStream(hostsFile)) {
                    fos.write((existing + bf1942Hosts).getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (Exception ignored) {}
    }

    private String getRendererEnvVars(String rendererMode, String audioLatency, boolean loweredRam) {
        String base = "BOX64_DYNAREC_FASTMATH=1 "
            + "BOX64_DYNAREC_SAFEFLAGS=0 "
            + "BOX64_DYNAREC_BIGBLOCK=2 "
            + "BOX64_DYNAREC_STRONGMEM=0 "
            + "WINEESYNC=0 "
            + "WINEDEBUG=-all "
            + "PULSE_LATENCY_MSEC=" + audioLatency + " ";

        if (loweredRam) {
            base += "BOX64_DYNAREC_FASTROUND=1 "
                + "BOX64_DYNAREC_CALLRET=1 "
                + "MALLOC_TRIM_THRESHOLD_=65536 "
                + "MALLOC_MMAP_THRESHOLD_=65536 "
                + "WINE_LARGE_ADDRESS_AWARE=0 "
                + "MESA_GLSL_CACHE_MAX_SIZE=64M "
                + "DXVK_STATE_CACHE=0 ";
        } else {
            base += "DXVK_STATE_CACHE=1 ";
        }

        if ("vulkan".equalsIgnoreCase(rendererMode) || "dxvk".equalsIgnoreCase(rendererMode) || "turnip".equalsIgnoreCase(rendererMode)) {
            return base
                + "DXVK_ASYNC=1 "
                + "DXVK_LOG_LEVEL=none "
                + "DXVK_HUD=0 "
                + "ZINK_DESCRIPTORS=lazy "
                + "ZINK_DEBUG=compact "
                + "MESA_SHADER_CACHE_DISABLE=false "
                + "TU_DEBUG=noconform "
                + "vblank_mode=0";
        } else {
            return base
                + "MESA_GL_VERSION_OVERRIDE=3.3COMPAT "
                + "MESA_EXTENSION_MAX_YEAR=2003 "
                + "MESA_NO_ERROR=1 "
                + "MESA_SHADER_CACHE_DISABLE=false "
                + "LIBGL_ALWAYS_SOFTWARE=0 "
                + "GALLIUM_THREAD=1 "
                + "vblank_mode=0";
        }
    }

    private boolean isAdreno() {
        String hw = (Build.HARDWARE + " " + Build.BOARD + " " + Build.MODEL).toLowerCase();
        return hw.contains("qcom") || hw.contains("snapdragon") || hw.contains("adreno");
    }

    private void notifyUI(String fn, int percent, String message) {
        String safe = message.replace("'", "\\'");
        int stepNum = percent >= 95 ? 3 : (percent >= 85 ? 2 : 1);
        boolean done = percent >= 100;
        String detail = done ? "All components installed." : (percent >= 92 ? "Preparing Container #1..." : "Extracting RootFS & Wine...");
        runOnUiThread(() -> webView.evaluateJavascript(
            "if (window." + fn + ") window." + fn + "(" + percent + ", '" + safe + "', '" + detail + "', " + stepNum + ", " + done + ");",
            null
        ));
    }

    private class WinlatorDeckBridge {
        @JavascriptInterface
        public String getDevicePreset() {
            return isAdreno() ? "SNAPDRAGON" : "LOWEND";
        }

        @JavascriptInterface
        public String getDefaultGameFolder() {
            return getLauncherGameFolder().getAbsolutePath();
        }

        @JavascriptInterface
        public void startSetupNow() {
            runOnUiThread(() -> {
                extractionStarted = false;
                startLinuxSetupIfNeeded();
            });
        }

        @JavascriptInterface
        public String scanGameFolder(String folderPath) {
            File root;
            if (folderPath == null || folderPath.trim().isEmpty()) {
                root = getLauncherGameFolder();
            } else {
                root = new File(folderPath.trim());
                saveGameFolderPreference(root.getAbsolutePath());
            }
            if (!root.canWrite()) {
                root = getLauncherGameFolder();
            }
            ensureGameFolderStructure(root);

            String[] req = {
                "BF1942.exe",
                "Mods/bf1942/init.con",
                "Mods/bf1942/Archives/standardMesh.rfa",
                "Mods/bf1942/Archives/texture.rfa",
                "Settings/VideoDefault.con",
                "BF1942.ico"
            };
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
                File root;
                if (folderPath == null || folderPath.trim().isEmpty()) {
                    root = getLauncherGameFolder();
                } else {
                    root = new File(folderPath.trim());
                    saveGameFolderPreference(root.getAbsolutePath());
                }
                if (!root.exists() && !root.mkdirs()) {
                    root = getLauncherGameFolder();
                }
                File settingsDir = new File(root, "Settings");
                if (!settingsDir.exists() && !settingsDir.mkdirs()) {
                    root = getLauncherGameFolder();
                    settingsDir = new File(root, "Settings");
                    settingsDir.mkdirs();
                }

                int tex = 0, dist = 40, eff = 0, shd = 0, lm = 0, envMap = 0, detailTex = 0;
                if ("MEDIUM".equalsIgnoreCase(quality)) {
                    tex = 1; dist = 70; eff = 1; shd = 1; lm = 1; envMap = 1; detailTex = 1;
                } else if ("HIGHER".equalsIgnoreCase(quality)) {
                    tex = 2; dist = 100; eff = 2; shd = 2; lm = 1; envMap = 1; detailTex = 1;
                }

                String videoCon = "rem === BF1942 Deck Config: Native Res + Low Graphics + Lowerd-RAM (" + quality + " / " + api + ") ===\n"
                    + "renderer.setFullScreen 1\n"
                    + "renderer.globalLodRadius 0.65\n"
                    + "renderer.setGameDisplayMode " + width + " " + height + " 16 0\n"
                    + "renderer.setTextureQuality " + tex + "\n"
                    + "renderer.setViewDistance " + dist + "\n"
                    + "renderer.setEffectsQuality " + eff + "\n"
                    + "renderer.setShadows " + shd + "\n"
                    + "renderer.setLightMaps " + lm + "\n"
                    + "renderer.setEnvironmentMapping " + envMap + "\n"
                    + "renderer.setDetailTexture " + detailTex + "\n"
                    + "renderer.setMipMapBias 2\n"
                    + "renderer.setAllowAllRefreshRates 1\n";

                try (FileOutputStream fos = new FileOutputStream(new File(settingsDir, "VideoDefault.con"))) {
                    fos.write(videoCon.getBytes(StandardCharsets.UTF_8));
                }

                File netCon = new File(settingsDir, "Network.con");
                if (!netCon.exists()) {
                    String netCfg = "game.setServerPort 14567\n"
                        + "game.setConnectionType 4\n";
                    try (FileOutputStream fos = new FileOutputStream(netCon)) {
                        fos.write(netCfg.getBytes(StandardCharsets.UTF_8));
                    }
                }
                return true;
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(
                    DeckLauncherActivity.this,
                    "Failed to write VideoDefault.con: " + e.getMessage(),
                    Toast.LENGTH_LONG
                ).show());
                return false;
            }
        }

        @JavascriptInterface
        public boolean saveContainerSettings(String screenSize, String graphicsDriver, String dxWrapper, String audioLatency, String box64Preset, boolean loweredRam) {
            try {
                File containerFile = new File(getFilesDir(), "imagefs/home/xuser-1/.container");
                if (!containerFile.getParentFile().exists()) containerFile.getParentFile().mkdirs();

                JSONObject json;
                if (containerFile.exists()) {
                    byte[] bytes = Files.readAllBytes(containerFile.toPath());
                    json = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
                } else {
                    json = new JSONObject();
                    json.put("name", "BF1942");
                }

                String driveD = getDriveDRootPath();
                String downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).getAbsolutePath();

                json.put("screenSize", screenSize);
                json.put("graphicsDriver", graphicsDriver);
                json.put("dxwrapper", dxWrapper);
                json.put("box64Preset", box64Preset);
                json.put("drives", "D:" + driveD + "E:" + downloads);
                json.put("wincomponents", "direct3d=1,directsound=1,directmusic=0,directshow=0,directplay=1,vcrun2010=0,wmdecoder=0");

                String mode = ("turnip".equalsIgnoreCase(graphicsDriver) || "dxvk".equalsIgnoreCase(dxWrapper)) ? "vulkan" : "opengl";
                json.put("envVars", getRendererEnvVars(mode, audioLatency, loweredRam));

                try (FileOutputStream fos = new FileOutputStream(containerFile)) {
                    fos.write(json.toString(2).getBytes(StandardCharsets.UTF_8));
                }
                applyMasterServerPatch();
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public void openWinlatorEngine(String gameFolder) {
            runOnUiThread(() -> {
                try {
                    applyMasterServerPatch();
                    ensureDriveMappingToGameFolder();

                    File targetDir;
                    if (gameFolder == null || gameFolder.trim().isEmpty()) {
                        targetDir = getLauncherGameFolder();
                    } else {
                        targetDir = new File(gameFolder.trim());
                        saveGameFolderPreference(targetDir.getAbsolutePath());
                    }
                    if (!targetDir.exists()) {
                        targetDir = getLauncherGameFolder();
                    }
                    ensureGameFolderStructure(targetDir);

                    File exeFile = new File(targetDir, "BF1942.exe");
                    if (!exeFile.exists()) {
                        Toast.makeText(
                            DeckLauncherActivity.this,
                            "Copy BF1942.exe into folder: " + targetDir.getAbsolutePath(),
                            Toast.LENGTH_LONG
                        ).show();
                        return;
                    }

                    // Test mode: launch Container #1 directly without shortcut_path
                    Intent intent = new Intent(DeckLauncherActivity.this, XServerDisplayActivity.class);
                    intent.putExtra("container_id", 1);
                    Toast.makeText(DeckLauncherActivity.this, "Launching Container #1 (no shortcut_path test)...", Toast.LENGTH_SHORT).show();
                    startActivity(intent);
                } catch (Exception e) {
                    Toast.makeText(
                        DeckLauncherActivity.this,
                        "Failed to open game engine: " + e.getMessage(),
                        Toast.LENGTH_LONG
                    ).show();
                }
            });
        }
    }
}

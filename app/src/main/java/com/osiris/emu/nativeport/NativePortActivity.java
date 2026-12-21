package com.osiris.emu.nativeport;

import com.osiris.emu.R;

import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.TextView;

import org.libsdl.app.SDLActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Runs Resident Evil 3 / Biohazard RE:3 via Clean-Room Cranelift Lazy JIT:
 * SDL3 hosts the Vulkan surface, input and audio; libre3main.so hosts the Win64 runtime,
 * Cranelift ARM64 JIT, WASAPI audio sink, libadrenotools Vulkan loader, and Direct3D 11 via DXVK Native.
 */
public class NativePortActivity extends SDLActivity {
    public static final String EXTRA_PORT = "port";
    /** Settings of the native ports, kept apart from the rest of Osiris's. */
    public static final String PREFS = "osiris_native_port";
    public static final String PREF_RES = "res_mode";       // 540 | 720 | 900 | 1080 | native
    public static final String PREF_PRESET = "gfx_preset";  // low | balanced | high
    public static final String PREF_FPS = "fps_cap";         // 30 | 60
    public static final String PREF_TOUCH = "touch_mode";    // auto | on | off
    public static final String PREF_HUD = "hud_mask";
    public static final String PREF_STEAMID = "steam_id64"; // SteamID64 of the PC account the saves belong to
    public static final String PREF_DRIVER = "vk_driver";    // auto | turnip | system

    private PadView padView;
    private String touchMode = "auto";
    private LinearLayout bootOverlay;
    private HudOverlay hud;
    private long sessionStart;
    private TextView bootTitleView, bootSubView;
    private final Handler bootHandler = new Handler(Looper.getMainLooper());
    private final Runnable bootPoll = new Runnable() {
        @Override public void run() {
            if (bootOverlay == null) return;
            long[] st = null;
            try { st = nativeBootStats(); } catch (Throwable ignored) { }
            if (st != null && st.length >= 3) {
                if (st[2] > 0) {
                    bootOverlay.setVisibility(View.GONE);
                    return;
                }
                long comp = st[0], cached = st[1];
                if (comp > 0) {
                    bootSubView.setText(getString(R.string.boot_jit_compiling, comp, cached));
                } else if (cached > 0) {
                    bootSubView.setText(getString(R.string.boot_jit_cached, cached));
                }
            }
            bootHandler.postDelayed(this, 400);
        }
    };

    @Override protected String[] getLibraries() {
        return new String[] { "SDL3", "re3main" };
    }

    /** The port to run: its id comes in the intent ("port"), Resident Evil 3 when absent. */
    private NativePort port() {
        String id = getIntent() != null ? getIntent().getStringExtra(EXTRA_PORT) : null;
        NativePort p = id != null ? NativePort.byId(id) : null;
        return p != null ? p : NativePort.RE3;
    }

    @Override protected String[] getArguments() {
        NativePort p = port();
        String g = getIntent() != null ? getIntent().getStringExtra("game_dir") : null;
        String u = getIntent() != null ? getIntent().getStringExtra("user_dir") : null;
        return new String[] {
            g != null ? g : p.gameDir(this).getAbsolutePath(),
            u != null ? u : p.userDir(this).getAbsolutePath()
        };
    }

    static native void nativeSetPad(int buttons, int lt, int rt, int lx, int ly, int rx, int ry);
    static native void nativeTap(float x, float y);
    static native void nativeLook(float dx, float dy);
    static native void nativeKey(int vk, boolean down);
    static native long[] nativeBootStats();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (mSurface == null) return;
        android.content.Intent in = getIntent();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        touchMode = (in != null && in.hasExtra("touch_mode")) ? in.getStringExtra("touch_mode") : prefs.getString(PREF_TOUCH, "auto");
        if (mLayout != null) {
            float[] positions = in == null ? null : in.getFloatArrayExtra(PadView.POSITION_KEY);
            padView = new PadView(this, touchMode,
                    positions != null ? positions : PadView.loadPositions(prefs), false);
            mLayout.addView(padView,
                    new RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            /* Non-blocking first-boot JIT compilation indicator; hides automatically on first Vulkan Present */
            bootOverlay = new LinearLayout(this);
            bootOverlay.setOrientation(LinearLayout.HORIZONTAL);
            bootOverlay.setGravity(Gravity.CENTER_VERTICAL);
            bootOverlay.setClickable(false);
            bootOverlay.setFocusable(false);
            int padH = Math.round(18 * getResources().getDisplayMetrics().density);
            int padV = Math.round(12 * getResources().getDisplayMetrics().density);
            bootOverlay.setPadding(padH, padV, padH, padV);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.argb(205, 14, 16, 22));
            bg.setCornerRadius(14 * getResources().getDisplayMetrics().density);
            bg.setStroke(2, Color.argb(120, 218, 56, 58));
            bootOverlay.setBackground(bg);

            ProgressBar spinner = new ProgressBar(this);
            int spSize = Math.round(28 * getResources().getDisplayMetrics().density);
            LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(spSize, spSize);
            spLp.rightMargin = Math.round(14 * getResources().getDisplayMetrics().density);
            bootOverlay.addView(spinner, spLp);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            bootTitleView = new TextView(this);
            bootTitleView.setText(R.string.boot_jit_title);
            bootTitleView.setTextColor(Color.WHITE);
            bootTitleView.setTextSize(14f);
            bootSubView = new TextView(this);
            bootSubView.setText(R.string.boot_jit_init);
            bootSubView.setTextColor(Color.argb(210, 200, 205, 215));
            bootSubView.setTextSize(12f);
            col.addView(bootTitleView);
            col.addView(bootSubView);
            bootOverlay.addView(col);

            RelativeLayout.LayoutParams olp = new RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            olp.addRule(RelativeLayout.CENTER_IN_PARENT);
            mLayout.addView(bootOverlay, olp);
            bootHandler.postDelayed(bootPoll, 500);

            /* Optional performance HUD (Launcher > Settings > Performance HUD) */
            int hudMask = (in != null && in.hasExtra("hud_mask")) ? in.getIntExtra("hud_mask", 0) : prefs.getInt(PREF_HUD, 0);
            if (hudMask != 0) {
                hud = new HudOverlay(this, hudMask);
                RelativeLayout.LayoutParams hlp = new RelativeLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                hlp.addRule(RelativeLayout.ALIGN_PARENT_TOP);
                hlp.addRule(RelativeLayout.ALIGN_PARENT_LEFT);
                float dn = getResources().getDisplayMetrics().density;
                hlp.setMargins(Math.round(12 * dn), Math.round(10 * dn), 0, 0);
                mLayout.addView(hud.view(), hlp);
                hud.start();
            }
        }

        /* Play-time bookkeeping: the launcher reads this file when the player comes back */
        sessionStart = System.currentTimeMillis();
        PlayStats.write(port().userDir(this), sessionStart, sessionStart);

        /* Saves in Android/media/<pkg>/saves/<port id>, reachable from a file manager */
        String saveDir = (in != null && in.hasExtra("save_dir")) ? in.getStringExtra("save_dir") : port().saveDir(this).getAbsolutePath();
        nativeSetenv("W64_SAVEDIR", saveDir);
        String steamId = (in != null && in.hasExtra("steam_id")) ? in.getStringExtra("steam_id") : prefs.getString(PREF_STEAMID, "");
        if (steamId != null && !steamId.isEmpty()) nativeSetenv("W64_STEAMID", steamId);

        /* Graphics preset & FPS cap */
        String preset = (in != null && in.hasExtra("gfx_preset")) ? in.getStringExtra("gfx_preset") : prefs.getString(PREF_PRESET, "balanced");
        int fpsCap = (in != null && in.hasExtra("fps_cap")) ? in.getIntExtra("fps_cap", 60) : prefs.getInt(PREF_FPS, 60);
        nativeSetenv("W64_GFX_PRESET", preset);
        nativeSetenv("W64_FPS_CAP", String.valueOf(fpsCap));
        android.view.WindowManager.LayoutParams lp = getWindow().getAttributes();
        /* Most 120 Hz OLED panels reject 30 Hz and fall back to 120 Hz; request 60 Hz (exact 2x divider) for 30 FPS. */
        lp.preferredRefreshRate = (fpsCap <= 30) ? 60f : (float) fpsCap;
        getWindow().setAttributes(lp);

        /* Vulkan driver selection (Auto / Bundled Turnip / System / Custom .zip/.so) */
        File vkTmp = new File(getCacheDir(), "adrenotools");
        vkTmp.mkdirs();
        nativeSetenv("RE2_VK_TEMP_DIR", vkTmp.getAbsolutePath());
        File mesaCache = new File(getCacheDir(), "mesa_cache");
        mesaCache.mkdirs();
        nativeSetenv("RE2_MESA_CACHE_DIR", mesaCache.getAbsolutePath());
        String vkMode = (in != null && in.hasExtra("vk_driver")) ? in.getStringExtra("vk_driver") : prefs.getString(PREF_DRIVER, "auto");
        nativeSetenv("RE2_VK_DRIVER", vkMode != null ? vkMode : "auto");

        /* Internal render resolution scaling (preserving exact device aspect ratio) */
        String resMode = (in != null && in.hasExtra("res_mode")) ? in.getStringExtra("res_mode") : prefs.getString(PREF_RES, "720");
        if (!"native".equals(resMode)) {
            int maxW = "540".equals(resMode) ? 960 : "900".equals(resMode) ? 1600 : "1080".equals(resMode) ? 1920 : 1280;
            DisplayMetrics dm = new DisplayMetrics();
            getWindowManager().getDefaultDisplay().getRealMetrics(dm);
            int w = Math.max(dm.widthPixels, dm.heightPixels), h = Math.min(dm.widthPixels, dm.heightPixels);
            if (w > maxW) {
                int sw = maxW, sh = Math.round((float) h * maxW / w / 16f) * 16;
                Log.i("RE2Recomp", "render surface " + sw + "x" + sh + " (display " + w + "x" + h + ")");
                mSurface.setLayoutParams(new RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                mSurface.getHolder().setFixedSize(sw, sh);
                nativeSetenv("W64_RENDER_SIZE", sw + "x" + sh);
            }
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int kc = event.getKeyCode();
        if (kc == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) nativeKey(0x1B /* VK_ESCAPE */, true);
            else if (event.getAction() == KeyEvent.ACTION_UP) nativeKey(0x1B /* VK_ESCAPE */, false);
            return true;
        }
        if ("auto".equals(touchMode) && padView != null && event.getDeviceId() > 0
                && kc != KeyEvent.KEYCODE_VOLUME_UP && kc != KeyEvent.KEYCODE_VOLUME_DOWN && kc != KeyEvent.KEYCODE_VOLUME_MUTE) {
            if (PadView.isRealGamepad(event.getDevice())) {
                padView.hideForGamepad();
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if ("auto".equals(touchMode) && padView != null && event.getDeviceId() > 0
                && (event.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                && PadView.isRealGamepad(event.getDevice())) {
            padView.hideForGamepad();
        }
        return super.dispatchGenericMotionEvent(event);
    }

    @Override protected void onPause() {
        super.onPause();
        if (sessionStart > 0) PlayStats.write(port().userDir(this), sessionStart, System.currentTimeMillis());
    }

    @Override protected void onDestroy() {
        if (sessionStart > 0) PlayStats.write(port().userDir(this), sessionStart, System.currentTimeMillis());
        if (hud != null) hud.stop();
        bootHandler.removeCallbacks(bootPoll);
        super.onDestroy();
        /* Clean native process teardown so relaunch never hits SDL single-window state */
        Process.killProcess(Process.myPid());
    }
}

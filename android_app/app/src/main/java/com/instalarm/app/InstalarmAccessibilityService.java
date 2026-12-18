package com.instalarm.app;

import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.net.Uri;
import android.os.Build;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Vibrator;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class InstalarmAccessibilityService extends AccessibilityService {

    private static final String TAG = "InstalarmAccessibility";
    private static InstalarmAccessibilityService instance;

    // Mission State
    private static volatile boolean sMissionActive = false;
    private static volatile int sTargetReels = 10;
    private static volatile int sWatchedReels = 0;
    private static volatile long sCurrentAlarmId = -1;
    private static volatile String sAlarmLabel = "Alarm";
    private static volatile String sSoundUri = "";
    private static volatile boolean sVibrate = true;
    private static volatile int sSnoozeDuration = 5;
    private static volatile String sRemainingTasks = "";
    private static volatile long sNextReelAllowedTime = 0;
    private static volatile long sLastCountTime = 0;

    private SharedPreferences prefs;
    private long lastBlockToastTime = 0;

    // Daily Instagram Usage & Lock Tracking
    private boolean isInInstagram = false;
    private final Handler usageHandler = new Handler(Looper.getMainLooper());
    private final Runnable usageTicker = new Runnable() {
        @Override
        public void run() {
            if (!isInInstagram || prefs == null) return;
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            boolean screenOn = pm == null || pm.isInteractive();
            if (screenOn && !sMissionActive) {
                int usedSeconds = incrementTodayUsageSecond(prefs);
                if (isInstagramBlocked(prefs, usedSeconds)) {
                    blockInstagramNow();
                    return;
                }
            }
            usageHandler.postDelayed(this, 1000);
        }
    };

    public static int getTodayUsageSeconds(SharedPreferences prefs) {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        String savedDate = prefs.getString("insta_usage_date", "");
        if (!today.equals(savedDate)) {
            prefs.edit().putString("insta_usage_date", today).putInt("insta_usage_seconds", 0).apply();
            return 0;
        }
        return prefs.getInt("insta_usage_seconds", 0);
    }

    private static int incrementTodayUsageSecond(SharedPreferences prefs) {
        int current = getTodayUsageSeconds(prefs) + 1;
        prefs.edit().putInt("insta_usage_seconds", current).apply();
        return current;
    }

    public static boolean isInstagramBlocked(SharedPreferences prefs, int usedSeconds) {
        if (prefs.getBoolean("insta_lock_now", false)) {
            return true;
        }
        int limitMins = prefs.getInt("insta_daily_limit_mins", 0);
        return limitMins > 0 && usedSeconds >= limitMins * 60;
    }

    private void blockInstagramNow() {
        isInInstagram = false;
        usageHandler.removeCallbacks(usageTicker);
        performGlobalAction(GLOBAL_ACTION_HOME);
        boolean lockedNow = prefs.getBoolean("insta_lock_now", false);
        notifyBlockAction(lockedNow
                ? "Instagram is locked in Instalarm."
                : "Daily Instagram limit reached. Locked until tomorrow.");
    }

    // Overlay Window Elements
    private WindowManager windowManager;
    private View overlayView;
    private WindowManager.LayoutParams overlayParams;
    private TextView tvOverlayCount;
    private TextView tvOverlayPercent;
    private TextView tvOverlayStatus;
    private TextView tvOverlayAudioLevel;
    private ProgressBar pbOverlayProgress;
    private CountDownTimer countdownTimer;

    private final java.util.concurrent.ExecutorService logExecutor = java.util.concurrent.Executors.newSingleThreadExecutor();
    private long lastContentLogTime = 0;

    public static java.io.File getDebugLogFile(Context context) {
        java.io.File dir = new java.io.File(context.getFilesDir(), "logs");
        if (!dir.exists()) dir.mkdirs();
        return new java.io.File(dir, "instalarm_debug_log.txt");
    }

    public static void clearDebugLog(Context context) {
        try {
            java.io.File f = getDebugLogFile(context);
            if (f.exists()) f.delete();
        } catch (Exception ignored) {}
    }

    public static boolean isServiceRunning() {
        return instance != null;
    }

    public static boolean isMissionActive() {
        return sMissionActive;
    }

    public static void startReelsMission(Context context, int targetReels, long alarmId) {
        startReelsMission(context, targetReels, alarmId, "Alarm", "", true, 5, "", true);
    }

    public static void startReelsMission(Context context, int targetReels, long alarmId,
                                         String label, String soundUri, boolean vibrate,
                                         int snoozeDuration, String remainingTasks) {
        startReelsMission(context, targetReels, alarmId, label, soundUri, vibrate, snoozeDuration, remainingTasks, false);
    }

    public static void startReelsMission(Context context, int targetReels, long alarmId,
                                         String label, String soundUri, boolean vibrate,
                                         int snoozeDuration, String remainingTasks, boolean openInstagramNow) {
        sMissionActive = true;
        sTargetReels = targetReels > 0 ? targetReels : 10;
        sWatchedReels = 0;
        sCurrentAlarmId = alarmId;
        sAlarmLabel = label != null ? label : "Alarm";
        sSoundUri = soundUri != null ? soundUri : "";
        sVibrate = vibrate;
        sSnoozeDuration = snoozeDuration > 0 ? snoozeDuration : 5;
        sRemainingTasks = remainingTasks != null ? remainingTasks : "";
        sLastCountTime = 0;
        sNextReelAllowedTime = System.currentTimeMillis() + 5000L;

        if (instance != null) {
            new Handler(Looper.getMainLooper()).post(() -> {
                instance.showOverlay();
                instance.startAudioMonitor();
                if (openInstagramNow) {
                    instance.startCountdownTicker();
                } else if (instance.tvOverlayStatus != null) {
                    instance.tvOverlayStatus.setText("Tap to open Instagram");
                    instance.tvOverlayStatus.setTextColor(Color.parseColor("#38BDF8"));
                }
            });
        }

        if (openInstagramNow) {
            openInstagramReels(context);
        }
    }

    public static void openInstagramReels(Context context) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/reels/"));
        intent.setPackage("com.instagram.android");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            Intent launchIntent = context.getPackageManager().getLaunchIntentForPackage("com.instagram.android");
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(launchIntent);
            }
        }
    }

    private final Handler audioMonitorHandler = new Handler(Looper.getMainLooper());
    private long audioStopTimestamp = 0;
    private static final long SILENCE_WAIT_MS = 3000L;
    private volatile boolean sInstagramUiMarkedMuted = false;
    private volatile boolean sMutedByNoAudioLabel = false;
    private final Runnable audioMonitorRunnable = new Runnable() {
        @Override
        public void run() {
            if (!sMissionActive) return;
            evaluateInstagramVsAlarmAudio();
            audioMonitorHandler.postDelayed(this, 300);
        }
    };

    private boolean isMediaStreamMutedOrZero(AudioManager am) {
        if (am == null) return true;
        if (am.getStreamVolume(AudioManager.STREAM_MUSIC) <= 0) return true;
        if (am.isStreamMute(AudioManager.STREAM_MUSIC)) return true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                AudioAttributes mediaAttrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build();
                int groupId = am.getVolumeGroupIdForAttributes(mediaAttrs);
                if (groupId >= 0 && am.isVolumeGroupMuted(groupId)) {
                    return true;
                }
            } catch (Exception ignored) {}
        }
        return false;
    }

    private void refreshInstagramUiMuteState() {
        try {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int screenW = dm.widthPixels;
            int screenH = dm.heightPixels;

            AccessibilityNodeInfo activeRoot = getRootInActiveWindow();
            if (activeRoot != null && activeRoot.getPackageName() != null
                    && "com.instagram.android".equalsIgnoreCase(activeRoot.getPackageName().toString())) {
                Boolean detected = scanOnScreenAudioControls(activeRoot, screenW, screenH, 0);
                if (detected == null) {
                    detected = detectVisibleMuteState(activeRoot);
                }
                if (detected != null) {
                    sInstagramUiMarkedMuted = detected;
                    if (!detected) sMutedByNoAudioLabel = false;
                    return;
                }
            }
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows == null) return;
            for (AccessibilityWindowInfo w : windows) {
                if (w == null) continue;
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null || root.getPackageName() == null) continue;
                if (!"com.instagram.android".equalsIgnoreCase(root.getPackageName().toString())) continue;

                Boolean detected = scanOnScreenAudioControls(root, screenW, screenH, 0);
                if (detected == null) {
                    detected = detectVisibleMuteState(root);
                }
                if (detected != null) {
                    sInstagramUiMarkedMuted = detected;
                    if (!detected) sMutedByNoAudioLabel = false;
                }
                return;
            }
        } catch (Exception ignored) {}
    }

    private Boolean scanOnScreenAudioControls(AccessibilityNodeInfo node, int screenW, int screenH, int depth) {
        if (node == null || depth > 28) return null;
        if (node.isVisibleToUser()) {
            android.graphics.Rect rect = new android.graphics.Rect();
            node.getBoundsInScreen(rect);
            boolean onScreen = rect.width() > 0 && rect.height() > 0
                    && rect.right > 0 && rect.bottom > 0
                    && rect.left < screenW && rect.top < screenH;
            if (onScreen) {
                Boolean matched = matchAudioControlNode(node);
                if (matched != null) return matched;
            }
        }
        int count = Math.min(node.getChildCount(), 35);
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                Boolean res = scanOnScreenAudioControls(child, screenW, screenH, depth + 1);
                if (res != null) return res;
            }
        }
        return null;
    }

    private Boolean matchAudioControlNode(AccessibilityNodeInfo node) {
        CharSequence cd = node.getContentDescription();
        CharSequence txt = node.getText();
        String cls = node.getClassName() != null ? node.getClassName().toString() : "";
        boolean isButtonOrIcon = node.isClickable() || cls.contains("ImageView") || cls.contains("Button");

        String candidate = "";
        if (cd != null && cd.length() > 0 && cd.length() <= 45) {
            candidate = cd.toString().trim().toLowerCase(Locale.US);
        } else if (isButtonOrIcon && txt != null && txt.length() > 0 && txt.length() <= 35) {
            candidate = txt.toString().trim().toLowerCase(Locale.US);
        }
        if (candidate.isEmpty()) return null;

        // Check unmuted controls first (sound playing -> pause alarm)
        if (candidate.contains("sound is on") || candidate.contains("sound on")
                || candidate.contains("turn off sound") || candidate.contains("turn sound off")
                || candidate.contains("turn off audio") || candidate.contains("turn audio off")
                || candidate.contains("tap to mute") || candidate.contains("audio is on")
                || candidate.contains("audio on") || candidate.contains("mute sound")
                || candidate.contains("mute audio") || "mute".equals(candidate)) {
            return Boolean.FALSE;
        }
        // Check muted controls / no-audio states (muted -> ring alarm after 3s)
        if (candidate.contains("sound is off") || candidate.contains("sound off")
                || candidate.contains("sound muted") || candidate.contains("audio is muted")
                || candidate.contains("audio muted") || candidate.contains("audio off")
                || candidate.contains("audio is off") || candidate.contains("turn on sound")
                || candidate.contains("turn sound on") || candidate.contains("turn on audio")
                || candidate.contains("turn audio on") || candidate.contains("tap to unmute")
                || candidate.contains("unmute sound") || candidate.contains("unmute audio")
                || "unmute".equals(candidate) || "muted".equals(candidate)) {
            sMutedByNoAudioLabel = false;
            return Boolean.TRUE;
        }
        if (candidate.contains("video has no sound")) {
            sMutedByNoAudioLabel = true;
            return Boolean.TRUE;
        }
        return null;
    }

    private Boolean detectVisibleMuteState(AccessibilityNodeInfo root) {
        String[] unmutedLabels = new String[]{
                "Sound is on", "Sound on", "Turn off sound", "Turn sound off", "Tap to mute", "Mute"
        };
        for (String label : unmutedLabels) {
            List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(label);
            if (nodes != null) {
                for (AccessibilityNodeInfo n : nodes) {
                    if (n != null && n.isVisibleToUser()) {
                        return Boolean.FALSE;
                    }
                }
            }
        }
        String[] mutedLabels = new String[]{
                "Sound is off", "Sound off", "Audio is muted", "Turn on sound",
                "Turn sound on", "Audio off", "Video has no sound", "Tap to unmute", "Unmute"
        };
        for (String label : mutedLabels) {
            List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(label);
            if (nodes != null) {
                for (AccessibilityNodeInfo n : nodes) {
                    if (n != null && n.isVisibleToUser()) {
                        if ("Video has no sound".equalsIgnoreCase(label)) {
                            sMutedByNoAudioLabel = true;
                        } else {
                            sMutedByNoAudioLabel = false;
                        }
                        return Boolean.TRUE;
                    }
                }
            }
        }
        return null;
    }

    private void evaluateInstagramVsAlarmAudio() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) {
            AlarmService.unmuteSoundAndVibration();
            return;
        }

        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;

        boolean mutedOrZero = isMediaStreamMutedOrZero(am);
        boolean isCaptureRunning = MediaAudioMonitorService.isCaptureActive();
        float rms = MediaAudioMonitorService.getCurrentRms();
        boolean captureTrusted = isCaptureRunning && (
                MediaAudioMonitorService.hasMeasuredNonZeroAudio()
                || (prefs != null && prefs.getBoolean("force_rms_capture_mode", false))
        );

        boolean mediaChannelPlaying;
        if (captureTrusted) {
            mediaChannelPlaying = !mutedOrZero && (rms >= MediaAudioMonitorService.RMS_THRESHOLD);
        } else {
            boolean mediaActive = am.isMusicActive();
            if (!mediaActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                for (AudioPlaybackConfiguration cfg : am.getActivePlaybackConfigurations()) {
                    if (cfg.getAudioAttributes().getUsage() == AudioAttributes.USAGE_MEDIA) {
                        String desc = cfg.toString().toLowerCase(Locale.US);
                        boolean explicitlyInactive = desc.contains("paused")
                                || desc.contains("stopped")
                                || desc.contains("idle")
                                || desc.contains("released");
                        if (!explicitlyInactive) {
                            mediaActive = true;
                            break;
                        }
                    }
                }
            }
            refreshInstagramUiMuteState();
            mediaChannelPlaying = !mutedOrZero && mediaActive && !sInstagramUiMarkedMuted;
        }

        if (tvOverlayAudioLevel != null) {
            if (isCaptureRunning) {
                String suffix = captureTrusted ? "" : "*";
                tvOverlayAudioLevel.setText(String.format(Locale.US, "CAP %.3f%s", rms, suffix));
                tvOverlayAudioLevel.setTextColor(Color.parseColor(
                        rms >= MediaAudioMonitorService.RMS_THRESHOLD ? "#30D158" : "#FF9F0A"));
            } else {
                tvOverlayAudioLevel.setText("FALLBACK");
                tvOverlayAudioLevel.setTextColor(Color.parseColor("#8E8E93"));
            }
        }

        long now = System.currentTimeMillis();

        if (mediaChannelPlaying) {
            // Instagram sound is actively playing: stop alarm immediately
            AlarmService.muteSoundAndVibration();
            audioStopTimestamp = 0;
        } else {
            // No Instagram sound coming: wait 3 seconds then start alarm sound
            if (audioStopTimestamp == 0) {
                audioStopTimestamp = now;
            } else if (now - audioStopTimestamp >= SILENCE_WAIT_MS) {
                AlarmService.unmuteSoundAndVibration();
            }
        }
    }

    private void startAudioMonitor() {
        audioStopTimestamp = 0;
        sInstagramUiMarkedMuted = false;
        sMutedByNoAudioLabel = false;
        audioMonitorHandler.removeCallbacks(audioMonitorRunnable);
        evaluateInstagramVsAlarmAudio();
        audioMonitorHandler.postDelayed(audioMonitorRunnable, 300);
    }

    public static void cancelActiveMission() {
        sMissionActive = false;
        sRemainingTasks = "";
        if (instance != null) {
            MediaAudioMonitorService.stopMonitoring(instance.getApplicationContext());
            new Handler(Looper.getMainLooper()).post(() -> instance.hideOverlay());
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        prefs = getSharedPreferences("alarm_settings", Context.MODE_PRIVATE);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Log.d(TAG, "InstalarmAccessibilityService connected and ready.");
        if (sMissionActive) {
            showOverlay();
            startAudioMonitor();
            startCountdownTicker();
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || prefs == null) return;

        CharSequence packageName = event.getPackageName();
        CharSequence className = event.getClassName();

        String pkg = packageName != null ? packageName.toString().toLowerCase() : "";
        String cls = className != null ? className.toString().toLowerCase() : "";
        int eventType = event.getEventType();

        if ("com.instagram.android".equals(pkg) && prefs.getBoolean("debug_insta_log", false)) {
            maybeLogInstagramEvent(event, eventType, cls);
        }

        // 1. REELS MISSION TRACKING (Native Instagram App)
        if (sMissionActive) {
            handleReelsMissionEvent(event, eventType, pkg);
        } else {
            // 1b. DAILY INSTAGRAM LIMIT & LOCK ENFORCEMENT
            handleInstagramUsageAndLock(eventType, pkg);
        }

        // 2. DETECT POWER-OFF / SHUTDOWN DIALOGS (Samsung One UI & stock Android)
        boolean preventPowerOff = prefs.getBoolean("prevent_power_off", false);
        if (preventPowerOff && !"com.android.settings".equals(pkg)) {
            boolean isPowerMenu = pkg.contains("globalactions") ||
                                  cls.contains("globalactions") ||
                                  cls.contains("powerdialog") ||
                                  cls.contains("shutdown") ||
                                  cls.contains("poweroff") ||
                                  (pkg.contains("systemui") && cls.contains("actionsdialog"));

            if (!isPowerMenu && (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    || eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
                    || (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                    && (pkg.contains("systemui") || pkg.contains("samsung") || "android".equals(pkg))))) {
                if (hasPowerMenuInWindow(getRootInActiveWindow())) {
                    isPowerMenu = true;
                } else {
                    List<AccessibilityWindowInfo> windows = getWindows();
                    if (windows != null) {
                        for (AccessibilityWindowInfo w : windows) {
                            if (w != null && hasPowerMenuInWindow(w.getRoot())) {
                                isPowerMenu = true;
                                break;
                            }
                        }
                    }
                }
            }

            if (isPowerMenu) {
                performGlobalAction(GLOBAL_ACTION_BACK);
                new Handler(Looper.getMainLooper()).postDelayed(() ->
                        performGlobalAction(GLOBAL_ACTION_BACK), 150);
                notifyBlockAction("Power-off action blocked by InstaClock!");

                int blocks = prefs.getInt("power_off_block_count", 0) + 1;
                prefs.edit().putInt("power_off_block_count", blocks).apply();
                return;
            }
        }

        // 3. DETECT UNINSTALL / FORCE STOP ATTEMPTS
        boolean preventUninstall = prefs.getBoolean("prevent_uninstall", false);
        if (preventUninstall) {
            boolean isPackageManagement = pkg.contains("packageinstaller") ||
                                          (pkg.contains("settings") && cls.contains("appdetail"));

            if (isPackageManagement) {
                AccessibilityNodeInfo rootNode = getRootInActiveWindow();
                if (rootNode != null) {
                    List<AccessibilityNodeInfo> nodes = rootNode.findAccessibilityNodeInfosByText("Instalarm");
                    if (nodes != null && !nodes.isEmpty()) {
                        List<AccessibilityNodeInfo> uninstallButtons = rootNode.findAccessibilityNodeInfosByText("Uninstall");
                        if (uninstallButtons == null || uninstallButtons.isEmpty()) {
                            uninstallButtons = rootNode.findAccessibilityNodeInfosByText("Force stop");
                        }

                        if (uninstallButtons != null && !uninstallButtons.isEmpty()) {
                            performGlobalAction(GLOBAL_ACTION_BACK);
                            notifyBlockAction("App uninstall is locked by Instalarm!");

                            Intent intent = new Intent(this, MainActivity.class);
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                            startActivity(intent);
                        }
                    }
                }
            }
        }
    }

    private boolean hasPowerMenuInWindow(AccessibilityNodeInfo root) {
        if (root == null) return false;
        String rootPkg = root.getPackageName() != null ? root.getPackageName().toString().toLowerCase(Locale.US) : "";
        if ("com.android.settings".equals(rootPkg) || "com.instalarm.app".equals(rootPkg)) return false;

        List<AccessibilityNodeInfo> powerNodes = root.findAccessibilityNodeInfosByText("Power off");
        List<AccessibilityNodeInfo> restartNodes = root.findAccessibilityNodeInfosByText("Restart");
        List<AccessibilityNodeInfo> sideBtnNodes = root.findAccessibilityNodeInfosByText("Side button settings");
        boolean hasPowerAndRestart = powerNodes != null && !powerNodes.isEmpty() && restartNodes != null && !restartNodes.isEmpty();
        boolean hasSideBtnAndPower = powerNodes != null && !powerNodes.isEmpty() && sideBtnNodes != null && !sideBtnNodes.isEmpty();
        return hasPowerAndRestart || hasSideBtnAndPower;
    }

    private void handleInstagramUsageAndLock(int eventType, String pkg) {
        if (pkg.equals("com.instagram.android")) {
            int usedSeconds = getTodayUsageSeconds(prefs);
            if (isInstagramBlocked(prefs, usedSeconds)) {
                blockInstagramNow();
                return;
            }
            if (!isInInstagram) {
                isInInstagram = true;
                usageHandler.removeCallbacks(usageTicker);
                usageHandler.postDelayed(usageTicker, 1000);
            }
        } else if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && !pkg.isEmpty()
                && !pkg.contains("systemui")
                && !pkg.contains("inputmethod")) {
            if (isInInstagram) {
                isInInstagram = false;
                usageHandler.removeCallbacks(usageTicker);
            }
        }
    }

    private synchronized void handleReelsMissionEvent(AccessibilityEvent event, int eventType, String pkg) {
        if ("com.instagram.android".equals(pkg) && event != null
                && (eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
                || eventType == AccessibilityEvent.TYPE_ANNOUNCEMENT
                || eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)) {
            StringBuilder evText = new StringBuilder();
            if (event.getContentDescription() != null) {
                evText.append(event.getContentDescription()).append(' ');
            }
            if (event.getText() != null) {
                for (CharSequence t : event.getText()) {
                    if (t != null) evText.append(t).append(' ');
                }
            }
            String s = evText.toString().trim().toLowerCase(Locale.US);
            if (!s.isEmpty() && s.length() <= 45) {
                if (s.contains("sound is off") || s.contains("sound off") || s.contains("sound muted")
                        || s.contains("audio is muted") || s.contains("audio muted") || s.contains("audio off")
                        || s.contains("turn on sound") || s.contains("turn sound on")
                        || s.contains("tap to unmute")) {
                    sMutedByNoAudioLabel = false;
                    sInstagramUiMarkedMuted = true;
                } else if (s.contains("video has no sound")) {
                    sMutedByNoAudioLabel = true;
                    sInstagramUiMarkedMuted = true;
                } else if (s.contains("sound is on") || s.contains("sound on")
                        || s.contains("turn off sound") || s.contains("turn sound off")
                        || s.contains("tap to mute")) {
                    sMutedByNoAudioLabel = false;
                    sInstagramUiMarkedMuted = false;
                }
            }
        }
        // App switch detection (ignore transient overlays, systemui & inputmethod)
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if ("com.instagram.android".equals(pkg)) {
                isInInstagram = true;
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (tvOverlayStatus != null && sMissionActive) {
                        if (System.currentTimeMillis() >= sNextReelAllowedTime) {
                            tvOverlayStatus.setText("Scroll next");
                            tvOverlayStatus.setTextColor(Color.parseColor("#00E676"));
                        } else {
                            startCountdownTicker();
                        }
                    }
                });
            } else if (!pkg.isEmpty()
                    && !pkg.contains("instalarm")
                    && !pkg.contains("systemui")
                    && !pkg.contains("inputmethod")) {
                isInInstagram = false;
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (tvOverlayStatus != null && sMissionActive) {
                        tvOverlayStatus.setText("Tap to open Instagram");
                        tvOverlayStatus.setTextColor(Color.parseColor("#FF5252"));
                    }
                });
            }
        }

        // Scroll / Click events in Instagram
        if (eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && "com.instagram.android".equals(pkg)) {
            refreshInstagramUiMuteState();
            audioMonitorHandler.postDelayed(this::refreshInstagramUiMuteState, 120);
            audioMonitorHandler.postDelayed(this::refreshInstagramUiMuteState, 350);
            audioMonitorHandler.postDelayed(this::refreshInstagramUiMuteState, 700);
        }

        if (eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED && pkg.contains("instagram")) {
            if (sMutedByNoAudioLabel) {
                sInstagramUiMarkedMuted = false;
                sMutedByNoAudioLabel = false;
            }
            audioMonitorHandler.postDelayed(this::refreshInstagramUiMuteState, 250);
            long now = System.currentTimeMillis();
            if (now >= sNextReelAllowedTime) {
                sNextReelAllowedTime = now + 5000L; // 5-second anti-cheat gap
                sWatchedReels++;
                sLastCountTime = now;

                new Handler(Looper.getMainLooper()).post(() -> {
                    updateOverlayUI();
                    triggerHapticFeedback();

                    if (sWatchedReels >= sTargetReels) {
                        completeMission();
                    } else {
                        startCountdownTicker();
                    }
                });
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private void showOverlay() {
        if (overlayView != null) return;

        try {
            LayoutInflater inflater = LayoutInflater.from(this);
            overlayView = inflater.inflate(R.layout.layout_reels_mission_overlay, null);

            tvOverlayCount = overlayView.findViewById(R.id.tvOverlayCount);
            tvOverlayPercent = overlayView.findViewById(R.id.tvOverlayPercent);
            tvOverlayStatus = overlayView.findViewById(R.id.tvOverlayStatus);
            tvOverlayAudioLevel = overlayView.findViewById(R.id.tvOverlayAudioLevel);
            pbOverlayProgress = overlayView.findViewById(R.id.pbOverlayProgress);

            pbOverlayProgress.setMax(sTargetReels);
            updateOverlayUI();

            int layoutType;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                layoutType = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
            } else {
                layoutType = WindowManager.LayoutParams.TYPE_PHONE;
            }

            overlayParams = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    layoutType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
            );

            overlayParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            overlayParams.y = 120; // Position below status bar

            // Draggable touch listener
            overlayView.setOnTouchListener(new View.OnTouchListener() {
                private int initialX, initialY;
                private float initialTouchX, initialTouchY;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            initialX = overlayParams.x;
                            initialY = overlayParams.y;
                            initialTouchX = event.getRawX();
                            initialTouchY = event.getRawY();
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            overlayParams.x = initialX + (int) (event.getRawX() - initialTouchX);
                            overlayParams.y = initialY + (int) (event.getRawY() - initialTouchY);
                            if (windowManager != null && overlayView != null) {
                                windowManager.updateViewLayout(overlayView, overlayParams);
                            }
                            return true;
                        case MotionEvent.ACTION_UP:
                            float dx = Math.abs(event.getRawX() - initialTouchX);
                            float dy = Math.abs(event.getRawY() - initialTouchY);
                            if (dx < 12 && dy < 12) {
                                openInstagramReels(getApplicationContext());
                            }
                            return true;
                    }
                    return false;
                }
            });

            windowManager.addView(overlayView, overlayParams);
        } catch (Exception e) {
            Log.e(TAG, "Error adding overlay: " + e.getMessage(), e);
        }
    }

    private void updateOverlayUI() {
        if (overlayView == null) return;

        tvOverlayCount.setText(String.format(Locale.getDefault(), "%d / %d Reels", sWatchedReels, sTargetReels));
        int percent = (int) (((float) sWatchedReels / (float) sTargetReels) * 100);
        if (percent > 100) percent = 100;
        tvOverlayPercent.setText(percent + "%");
        pbOverlayProgress.setProgress(sWatchedReels);
    }

    private void startCountdownTicker() {
        if (countdownTimer != null) {
            countdownTimer.cancel();
        }

        countdownTimer = new CountDownTimer(5000, 1000) {
            @Override
            public void onTick(long millisUntilFinished) {
                if (tvOverlayStatus != null && sMissionActive) {
                    long sec = (millisUntilFinished / 1000) + 1;
                    tvOverlayStatus.setText(String.format(Locale.getDefault(), "Watch (%ds)", sec));
                    tvOverlayStatus.setTextColor(Color.parseColor("#CBD5E1"));
                }
            }

            @Override
            public void onFinish() {
                if (tvOverlayStatus != null && sMissionActive) {
                    tvOverlayStatus.setText("Scroll next");
                    tvOverlayStatus.setTextColor(Color.parseColor("#00E676"));
                }
            }
        }.start();
    }

    private void triggerHapticFeedback() {
        try {
            Vibrator vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator != null) {
                vibrator.vibrate(80);
            }
        } catch (Exception ignored) {}
    }

    private void completeMission() {
        sMissionActive = false;
        if (countdownTimer != null) countdownTimer.cancel();
        MediaAudioMonitorService.stopMonitoring(getApplicationContext());

        // Check if there are remaining missions in the chain
        if (sRemainingTasks != null && !sRemainingTasks.trim().isEmpty()) {
            final String nextChain = sRemainingTasks.trim();
            sRemainingTasks = "";
            if (tvOverlayStatus != null) {
                tvOverlayStatus.setText("Reels done. Starting next mission...");
                tvOverlayStatus.setTextColor(Color.parseColor("#00E676"));
            }
            AlarmService.unmuteSoundAndVibration();
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                hideOverlay();
                AlarmReceiver.launchNextMission(
                        getApplicationContext(),
                        sCurrentAlarmId,
                        sAlarmLabel,
                        sSoundUri,
                        sVibrate,
                        sSnoozeDuration,
                        nextChain
                );
            }, 900);
            return;
        }

        // Stop alarm sound and vibration completely
        AlarmService.stopAlarm(getApplicationContext());

        // Update database if repeating or one-time
        if (sCurrentAlarmId > 0) {
            AlarmDatabase db = AlarmDatabase.getInstance(getApplicationContext());
            AlarmModel alarm = db.getAlarmById(sCurrentAlarmId);
            if (alarm != null) {
                if ("Once".equalsIgnoreCase(alarm.getDays()) || alarm.getDays().isEmpty()) {
                    alarm.setEnabled(false);
                    db.updateAlarm(alarm);
                } else {
                    AlarmScheduler.scheduleAlarm(getApplicationContext(), alarm);
                }
            }
        }

        // Show completion status in HUD (dynamic target count)
        if (tvOverlayStatus != null) {
            tvOverlayStatus.setText(String.format(Locale.getDefault(), "%d/%d complete. Alarm off.", sWatchedReels, sTargetReels));
            tvOverlayStatus.setTextColor(Color.parseColor("#00E676"));
        }

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            hideOverlay();

            // Return user to Instalarm with victory celebration
            Intent victoryIntent = new Intent(this, MainActivity.class);
            victoryIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            victoryIntent.putExtra("mission_accomplished", true);
            startActivity(victoryIntent);
        }, 1800);
    }

    private void hideOverlay() {
        audioMonitorHandler.removeCallbacks(audioMonitorRunnable);
        if (countdownTimer != null) {
            countdownTimer.cancel();
            countdownTimer = null;
        }
        if (overlayView != null && windowManager != null) {
            try {
                windowManager.removeView(overlayView);
            } catch (Exception ignored) {}
            overlayView = null;
            tvOverlayCount = null;
            tvOverlayPercent = null;
            tvOverlayStatus = null;
            tvOverlayAudioLevel = null;
            pbOverlayProgress = null;
        }
    }

    private void maybeLogInstagramEvent(AccessibilityEvent event, int eventType, String cls) {
        boolean isClick = eventType == AccessibilityEvent.TYPE_VIEW_CLICKED;
        boolean isWindowState = eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        boolean isAnnouncement = eventType == AccessibilityEvent.TYPE_ANNOUNCEMENT;
        boolean isContentChanged = eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
        if (!isClick && !isWindowState && !isAnnouncement && !isContentChanged) return;

        long now = System.currentTimeMillis();
        if (isContentChanged && now - lastContentLogTime < 350L) return;
        if (isContentChanged) lastContentLogTime = now;

        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        boolean musicActive = am != null && am.isMusicActive();
        int musicVol = am != null ? am.getStreamVolume(AudioManager.STREAM_MUSIC) : -1;

        StringBuilder sb = new StringBuilder();
        String ts = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date(now));
        sb.append("=== ").append(ts)
                .append(" | type=").append(AccessibilityEvent.eventTypeToString(eventType))
                .append(" | cls=").append(cls)
                .append(" | musicActive=").append(musicActive)
                .append(" | mediaVol=").append(musicVol)
                .append(" | capRun=").append(MediaAudioMonitorService.isCaptureActive())
                .append(" | rms=").append(String.format(Locale.US, "%.4f", MediaAudioMonitorService.getCurrentRms()))
                .append(" | uiMuted=").append(sInstagramUiMarkedMuted)
                .append(" ===\n");

        if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            for (AudioPlaybackConfiguration cfg : am.getActivePlaybackConfigurations()) {
                sb.append("  playback: ").append(cfg.toString()).append("\n");
            }
        }

        AccessibilityNodeInfo src = event.getSource();
        if (src != null) {
            appendNodeLine(sb, "SRC", src);
        }
        AccessibilityNodeInfo activeRoot = getRootInActiveWindow();
        if (activeRoot != null && activeRoot.getPackageName() != null
                && "com.instagram.android".equalsIgnoreCase(activeRoot.getPackageName().toString())) {
            int[] budget = new int[]{35};
            collectLogNodes(sb, activeRoot, 0, budget);
        }
        sb.append("\n");

        final String entry = sb.toString();
        final java.io.File logFile = getDebugLogFile(getApplicationContext());
        logExecutor.execute(() -> {
            try {
                if (logFile.exists() && logFile.length() > 300_000L) {
                    logFile.delete();
                }
                try (java.io.FileWriter fw = new java.io.FileWriter(logFile, true)) {
                    fw.write(entry);
                }
            } catch (Exception ignored) {}
        });
    }

    private void appendNodeLine(StringBuilder sb, String tag, AccessibilityNodeInfo n) {
        if (n == null) return;
        android.graphics.Rect r = new android.graphics.Rect();
        n.getBoundsInScreen(r);
        String c = n.getClassName() != null ? n.getClassName().toString() : "";
        String id = n.getViewIdResourceName() != null ? n.getViewIdResourceName() : "";
        String cd = n.getContentDescription() != null ? n.getContentDescription().toString().replace('\n', ' ') : "";
        String tx = n.getText() != null ? n.getText().toString().replace('\n', ' ') : "";
        if (cd.length() > 60) cd = cd.substring(0, 60);
        if (tx.length() > 60) tx = tx.substring(0, 60);
        sb.append("  [").append(tag).append("] cls=").append(c)
                .append(" id=").append(id)
                .append(" cd=\"").append(cd).append("\"")
                .append(" txt=\"").append(tx).append("\"")
                .append(" click=").append(n.isClickable())
                .append(" vis=").append(n.isVisibleToUser())
                .append(" b=").append(r.toShortString()).append("\n");
    }

    private void collectLogNodes(StringBuilder sb, AccessibilityNodeInfo n, int depth, int[] budget) {
        if (n == null || depth > 26 || budget[0] <= 0) return;
        boolean interesting = (n.getContentDescription() != null && n.getContentDescription().length() > 0)
                || (n.getViewIdResourceName() != null)
                || n.isClickable();
        if (n.isVisibleToUser() && interesting) {
            appendNodeLine(sb, "d" + depth, n);
            budget[0]--;
        }
        int childCount = Math.min(n.getChildCount(), 30);
        for (int i = 0; i < childCount && budget[0] > 0; i++) {
            collectLogNodes(sb, n.getChild(i), depth + 1, budget);
        }
    }

    private void notifyBlockAction(String message) {
        long now = System.currentTimeMillis();
        if (now - lastBlockToastTime > 2500) {
            lastBlockToastTime = now;
            new Handler(Looper.getMainLooper()).post(() ->
                    Toast.makeText(getApplicationContext(), "🛡️ " + message, Toast.LENGTH_SHORT).show()
            );
        }
    }

    @Override
    public void onInterrupt() {
        Log.d(TAG, "Accessibility service interrupted");
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        usageHandler.removeCallbacks(usageTicker);
        MediaAudioMonitorService.stopMonitoring(getApplicationContext());
        hideOverlay();
        logExecutor.shutdownNow();
        instance = null;
    }
}

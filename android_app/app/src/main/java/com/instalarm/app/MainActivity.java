package com.instalarm.app;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.Dialog;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;
import android.widget.ToggleButton;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends AppCompatActivity implements AlarmsAdapter.OnAlarmActionListener {

    private static final int REQUEST_RINGTONE_PICKER = 777;
    private static final int REQUEST_AUDIO_FILE_PICKER = 778;
    private static final int REQUEST_QUESTION_JSON_PICKER = 779;
    private static final int REQUEST_RECORD_AUDIO_CAPTURE = 780;
    private static final int REQUEST_MEDIA_PROJECTION_CAPTURE = 781;
    private static final int REQUEST_DEVICE_ADMIN = 888;

    // View containers
    private View tabAlarmsView;
    private View tabSettingsView;
    private MaterialToolbar topAppBar;
    private FloatingActionButton fabAddAlarm;
    private View fabMenuOverlay;
    private boolean isFabMenuOpen = false;

    // Top upcoming alarm ticker
    private LinearLayout layoutNextAlarmCountdown;
    private TextView tvNextAlarmCountdown;

    // Bottom Navigation
    private View navBtnAlarms, navBtnSettings;
    private TextView navTextAlarms, navTextSettings;

    // Alarms Tab Views
    private RecyclerView rvAlarms;
    private AlarmsAdapter alarmsAdapter;
    private final List<AlarmModel> alarmList = new ArrayList<>();
    private AlarmDatabase alarmDatabase;
    private TextView tvEmptyAlarms;
    private View cardExactAlarmPermission;

    // Settings Views
    private SharedPreferences settingsPrefs;
    private TextView tvSettingSnoozeValue;
    private TextView tvSettingSoundValue;
    private TextView tvSettingExactAlarmStatus;
    private SwitchMaterial switchSettingPreventPowerOff;
    private SwitchMaterial switchSettingPreventUninstall;
    private TextView tvSettingPowerOffStatus;
    private TextView tvSettingUninstallStatus;
    private TextView tvSettingInstaLimitStatus;
    private TextView tvSettingInstaLockStatus;
    private SwitchMaterial switchSettingInstaLockNow;
    private View layoutDeveloperSection;
    private TextView tvDeveloperChevron;
    private boolean isDeveloperExpanded = false;

    // Coding Practice & Sync Views
    private TextView tvAccountAvatar;
    private TextView tvAccountEmail;
    private TextView tvAccountSyncState;
    private View layoutLoggedOutActions;
    private View layoutLoggedInActions;
    private TextView tvStatBankCount;
    private TextView tvStatPracticedCount;
    private TextView tvStatWeakCount;
    private LinearLayout llCodingLanguagesContainer;

    // Device Admin component
    private ComponentName deviceAdminComponent;
    private DevicePolicyManager devicePolicyManager;

    // State for sound picker & Play/Pause preview
    private TextView currentDialogSoundTextView;
    private String currentSelectedSoundUri = "";
    private String currentSelectedSoundName = "Default alarm";
    private MediaPlayer previewPlayer;
    private TextView activePreviewButton;
    private String previewActiveUri = null;
    private String previewActiveTitle = "Default alarm";
    private boolean isPreviewPaused = false;
    private final Handler audioUiHandler = new Handler(Looper.getMainLooper());
    private AudioManager previewAudioManager;
    private AudioFocusRequest previewFocusRequest;
    private View activeNowPlayingLayout;
    private TextView activeNowPlayingTitle;
    private TextView activeNowPlayingTime;
    private TextView activeNowPlayingToggleBtn;
    private SeekBar activeNowPlayingSeekBar;
    private boolean isUserSeekingAudio = false;

    private boolean isTabletDevice() {
        return getResources().getConfiguration().smallestScreenWidthDp >= 600;
    }

    private void applyTabletMaxWidth(@Nullable View view, int maxDp) {
        if (view == null || !isTabletDevice()) return;
        float density = getResources().getDisplayMetrics().density;
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int targetWidth = Math.min(screenWidth, (int) (maxDp * density));
        android.view.ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp != null) {
            lp.width = targetWidth;
            view.setLayoutParams(lp);
        }
    }

    private void applyTabletBottomSheetWidth(BottomSheetDialog sheet) {
        if (sheet == null || !isTabletDevice()) return;
        sheet.setOnShowListener(d -> {
            View sheetView = sheet.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheetView != null) {
                float density = getResources().getDisplayMetrics().density;
                int screenWidth = getResources().getDisplayMetrics().widthPixels;
                android.view.ViewGroup.LayoutParams lp = sheetView.getLayoutParams();
                if (lp != null) {
                    lp.width = Math.min(screenWidth, (int) (560 * density));
                    sheetView.setLayoutParams(lp);
                }
            }
        });
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        alarmDatabase = AlarmDatabase.getInstance(this);
        settingsPrefs = getSharedPreferences("alarm_settings", MODE_PRIVATE);
        devicePolicyManager = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        deviceAdminComponent = new ComponentName(this, InstalarmDeviceAdminReceiver.class);

        SyntaxQuestionManager.ensureQuestionsSeeded(this);

        initViews();
        setupBottomNav();
        setupSettingsTab();
        checkPermissions();
        loadAlarms();
        handleIncomingIntent(getIntent());
        AppUpdater.checkForUpdate(this, false, settingsPrefs);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        checkVictoryCelebration(intent);
        Uri data = intent.getData();
        if (data != null && "instaclock".equalsIgnoreCase(data.getScheme()) && "auth".equalsIgnoreCase(data.getHost())) {
            boolean handled = BackendSyncManager.handleAuthDeepLink(this, data, (ok, msg) -> {
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                updateSettingsDisplay();
            });
            if (handled) {
                setIntent(new Intent());
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkExactAlarmBanner();
        updateSettingsDisplay();
        loadAlarms();
        checkVictoryCelebration(getIntent());
        BackendSyncManager.syncIfOnline(this);
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopSoundPreview();
    }

    private void checkVictoryCelebration(Intent intent) {
        if (intent != null && intent.getBooleanExtra("mission_accomplished", false)) {
            intent.removeExtra("mission_accomplished");
            new AlertDialog.Builder(this)
                    .setTitle("Mission Complete")
                    .setMessage("Your wake-up mission is complete and the alarm has been turned off.")
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    private void initViews() {
        topAppBar = findViewById(R.id.topAppBar);
        tabAlarmsView = findViewById(R.id.tabAlarmsView);
        tabSettingsView = findViewById(R.id.tabSettingsView);
        fabAddAlarm = findViewById(R.id.fabAddAlarm);
        fabMenuOverlay = findViewById(R.id.fabMenuOverlay);

        applyTabletMaxWidth(findViewById(R.id.alarmsContentContainer), 680);
        applyTabletMaxWidth(findViewById(R.id.settingsContentContainer), 680);

        layoutNextAlarmCountdown = findViewById(R.id.layoutNextAlarmCountdown);
        tvNextAlarmCountdown = findViewById(R.id.tvNextAlarmCountdown);

        rvAlarms = findViewById(R.id.rvAlarms);
        rvAlarms.setLayoutManager(new LinearLayoutManager(this));
        alarmsAdapter = new AlarmsAdapter(this, alarmList, this);
        rvAlarms.setAdapter(alarmsAdapter);

        tvEmptyAlarms = findViewById(R.id.tvEmptyAlarms);
        cardExactAlarmPermission = findViewById(R.id.cardExactAlarmPermission);

        View btnFixPermission = findViewById(R.id.btnFixExactAlarmPermission);
        if (btnFixPermission != null) {
            btnFixPermission.setOnClickListener(v -> openExactAlarmSettings());
        }

        fabAddAlarm.setOnClickListener(v -> toggleFabMenu(!isFabMenuOpen));
        if (fabMenuOverlay != null) {
            fabMenuOverlay.setOnClickListener(v -> toggleFabMenu(false));
        }
        View btnQuick = findViewById(R.id.btnFabQuickAlarm);
        if (btnQuick != null) {
            btnQuick.setOnClickListener(v -> {
                toggleFabMenu(false);
                showQuickAlarmDialog();
            });
        }
        View btnRegular = findViewById(R.id.btnFabRegularAlarm);
        if (btnRegular != null) {
            btnRegular.setOnClickListener(v -> {
                toggleFabMenu(false);
                showAlarmEditDialog(null);
            });
        }
        setupSwipeToDelete();
    }

    private void toggleFabMenu(boolean open) {
        isFabMenuOpen = open;
        if (fabMenuOverlay != null) {
            fabMenuOverlay.setVisibility(open ? View.VISIBLE : View.GONE);
        }
        if (fabAddAlarm != null) {
            fabAddAlarm.setImageResource(open
                    ? android.R.drawable.ic_menu_close_clear_cancel
                    : android.R.drawable.ic_input_add);
        }
    }

    private void setupBottomNav() {
        navBtnAlarms = findViewById(R.id.navBtnAlarms);
        navBtnSettings = findViewById(R.id.navBtnSettings);

        navTextAlarms = findViewById(R.id.navTextAlarms);
        navTextSettings = findViewById(R.id.navTextSettings);

        navBtnAlarms.setOnClickListener(v -> switchTab(0));
        navBtnSettings.setOnClickListener(v -> switchTab(1));
    }

    private void switchTab(int tabIndex) {
        tabAlarmsView.setVisibility(tabIndex == 0 ? View.VISIBLE : View.GONE);
        tabSettingsView.setVisibility(tabIndex == 1 ? View.VISIBLE : View.GONE);

        fabAddAlarm.setVisibility(tabIndex == 0 ? View.VISIBLE : View.GONE);

        int activeColor = ContextCompat.getColor(this, R.color.accent_insta);
        int inactiveColor = ContextCompat.getColor(this, R.color.text_muted);

        navTextAlarms.setTextColor(tabIndex == 0 ? activeColor : inactiveColor);
        navTextSettings.setTextColor(tabIndex == 1 ? activeColor : inactiveColor);

        if (tabIndex == 0) {
            topAppBar.setTitle("Alarms");
            updateUpcomingAlarmTicker();
        } else {
            topAppBar.setTitle("Settings");
            updateSettingsDisplay();
        }
    }

    private void setupSettingsTab() {
        tvSettingSnoozeValue = findViewById(R.id.tvSettingSnoozeValue);
        tvSettingSoundValue = findViewById(R.id.tvSettingSoundValue);
        tvSettingExactAlarmStatus = findViewById(R.id.tvSettingExactAlarmStatus);

        tvSettingPowerOffStatus = findViewById(R.id.tvSettingPowerOffStatus);
        tvSettingUninstallStatus = findViewById(R.id.tvSettingUninstallStatus);

        tvSettingInstaLimitStatus = findViewById(R.id.tvSettingInstaLimitStatus);
        tvSettingInstaLockStatus = findViewById(R.id.tvSettingInstaLockStatus);
        switchSettingInstaLockNow = findViewById(R.id.switchSettingInstaLockNow);

        layoutDeveloperSection = findViewById(R.id.layoutDeveloperSection);
        tvDeveloperChevron = findViewById(R.id.tvDeveloperChevron);

        tvAccountAvatar = findViewById(R.id.tvAccountAvatar);
        tvAccountEmail = findViewById(R.id.tvAccountEmail);
        tvAccountSyncState = findViewById(R.id.tvAccountSyncState);
        layoutLoggedOutActions = findViewById(R.id.layoutLoggedOutActions);
        layoutLoggedInActions = findViewById(R.id.layoutLoggedInActions);
        tvStatBankCount = findViewById(R.id.tvStatBankCount);
        tvStatPracticedCount = findViewById(R.id.tvStatPracticedCount);
        tvStatWeakCount = findViewById(R.id.tvStatWeakCount);
        llCodingLanguagesContainer = findViewById(R.id.llCodingLanguagesContainer);

        switchSettingPreventPowerOff = findViewById(R.id.switchSettingPreventPowerOff);
        switchSettingPreventUninstall = findViewById(R.id.switchSettingPreventUninstall);

        // Developer section toggle (hidden by default)
        View rowDeveloperToggle = findViewById(R.id.rowSettingDeveloperToggle);
        if (rowDeveloperToggle != null) {
            rowDeveloperToggle.setOnClickListener(v -> {
                isDeveloperExpanded = !isDeveloperExpanded;
                if (layoutDeveloperSection != null) {
                    layoutDeveloperSection.setVisibility(isDeveloperExpanded ? View.VISIBLE : View.GONE);
                }
                if (tvDeveloperChevron != null) {
                    tvDeveloperChevron.setText(isDeveloperExpanded ? "Hide ⌄" : "Show ›");
                }
            });
        }

        // Instagram status row tap (opens Accessibility setup if needed)
        View rowInstaStatus = findViewById(R.id.rowSettingInstagramStatus);
        if (rowInstaStatus != null) {
            rowInstaStatus.setOnClickListener(v -> {
                if (isInstagramInstalled() && !isAccessibilityServiceEnabled(this, InstalarmAccessibilityService.class)) {
                    requestPreventPowerOffActivation();
                }
            });
        }

        // Daily Instagram Limit picker
        View rowInstaLimit = findViewById(R.id.rowSettingInstaLimit);
        if (rowInstaLimit != null) {
            rowInstaLimit.setOnClickListener(v -> showInstagramLimitPicker());
        }

        // Prevent power-off toggle
        switchSettingPreventPowerOff.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                requestPreventPowerOffActivation();
            } else {
                settingsPrefs.edit().putBoolean("prevent_power_off", false).apply();
                updateSettingsDisplay();
            }
        });

        // Prevent uninstall toggle
        switchSettingPreventUninstall.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                requestDeviceAdminActivation();
            } else {
                if (devicePolicyManager != null && devicePolicyManager.isAdminActive(deviceAdminComponent)) {
                    devicePolicyManager.removeActiveAdmin(deviceAdminComponent);
                }
                settingsPrefs.edit().putBoolean("prevent_uninstall", false).apply();
                updateSettingsDisplay();
            }
        });

        findViewById(R.id.rowSettingSnooze).setOnClickListener(v -> showSnoozePicker(null));
        findViewById(R.id.rowSettingSound).setOnClickListener(v -> {
            currentDialogSoundTextView = null;
            openRingtonePicker(null);
        });
        View btnPreviewDefault = findViewById(R.id.btnPreviewDefaultSound);
        if (btnPreviewDefault instanceof TextView) {
            btnPreviewDefault.setOnClickListener(v -> {
                String uri = settingsPrefs.getString("default_sound_uri", "");
                toggleSoundPreview(uri, (TextView) btnPreviewDefault);
            });
        }

        SeekBar seekBarVolume = findViewById(R.id.seekBarAlarmVolume);
        TextView tvSettingVolumeValue = findViewById(R.id.tvSettingVolumeValue);
        if (seekBarVolume != null && tvSettingVolumeValue != null) {
            int savedVol = Math.max(40, Math.min(100, settingsPrefs.getInt("alarm_volume_percent", 80)));
            seekBarVolume.setProgress(savedVol - 40);
            tvSettingVolumeValue.setText(savedVol + "%");
            seekBarVolume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    int pct = 40 + progress;
                    tvSettingVolumeValue.setText(pct + "%");
                    if (fromUser) {
                        settingsPrefs.edit().putInt("alarm_volume_percent", pct).apply();
                    }
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {}
            });
        }
        findViewById(R.id.rowSettingExactAlarm).setOnClickListener(v -> openExactAlarmSettings());

        View rowAppUpdate = findViewById(R.id.rowSettingAppUpdate);
        if (rowAppUpdate != null) {
            rowAppUpdate.setOnClickListener(v -> AppUpdater.checkForUpdate(this, true, settingsPrefs));
        }

        // Open native Instagram App (only if detected)
        View btnOpenInsta = findViewById(R.id.btnOpenNativeInstaApp);
        if (btnOpenInsta != null) {
            btnOpenInsta.setOnClickListener(v -> {
                if (!isInstagramInstalled()) {
                    Toast.makeText(this, "Instagram is not installed", Toast.LENGTH_SHORT).show();
                    return;
                }
                Intent intent = getPackageManager().getLaunchIntentForPackage("com.instagram.android");
                if (intent != null) {
                    startActivity(intent);
                }
            });
        }

        // Coding Practice & Sync listeners
        View btnConfigBackendUrl = findViewById(R.id.btnConfigBackendUrl);
        if (btnConfigBackendUrl != null) {
            btnConfigBackendUrl.setOnClickListener(v -> showBackendUrlDialog());
        }

        View btnGoogleSignIn = findViewById(R.id.btnGoogleSignIn);
        if (btnGoogleSignIn != null) {
            btnGoogleSignIn.setOnClickListener(v -> BackendSyncManager.openGoogleSignIn(this));
        }

        View btnEmailSignIn = findViewById(R.id.btnEmailSignIn);
        if (btnEmailSignIn != null) {
            btnEmailSignIn.setOnClickListener(v -> showEmailSignInDialog());
        }

        View btnSyncNow = findViewById(R.id.btnSyncNow);
        if (btnSyncNow != null) {
            btnSyncNow.setOnClickListener(v -> {
                Toast.makeText(this, "Syncing with server...", Toast.LENGTH_SHORT).show();
                BackendSyncManager.syncNow(this, true, (ok, msg) -> {
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                    updateSettingsDisplay();
                });
            });
        }

        View btnSignOut = findViewById(R.id.btnSignOut);
        if (btnSignOut != null) {
            btnSignOut.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("Sign out")
                    .setMessage("Your progress stays saved on the server for your email and cached locally.")
                    .setPositiveButton("Sign out", (d, w) -> {
                        BackendSyncManager.signOut(this);
                        updateSettingsDisplay();
                    })
                    .setNegativeButton("Cancel", null)
                    .show());
        }

        View btnImportQuestionJson = findViewById(R.id.btnImportQuestionJson);
        if (btnImportQuestionJson != null) {
            btnImportQuestionJson.setOnClickListener(v -> {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain"});
                startActivityForResult(intent, REQUEST_QUESTION_JSON_PICKER);
            });
        }

        View btnTestCodingMission = findViewById(R.id.btnTestCodingMission);
        if (btnTestCodingMission != null) {
            btnTestCodingMission.setOnClickListener(v -> {
                String soundUri = settingsPrefs.getString("default_sound_uri", "");
                Intent serviceIntent = new Intent(this, AlarmService.class);
                serviceIntent.putExtra("alarm_id", -1L);
                serviceIntent.putExtra("alarm_label", "Test Coding Mission");
                serviceIntent.putExtra("sound_uri", soundUri);
                serviceIntent.putExtra("vibrate", true);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent);
                } else {
                    startService(serviceIntent);
                }
                AlarmReceiver.launchNextMission(this, -1L, "Test Coding Mission", soundUri, true, 5, "coding_3");
            });
        }

        // Diagnostics: Audio Capture Test, Force RMS Mode, & Shareable Event Logger
        View btnTestAudioCapture = findViewById(R.id.btnTestAudioCapture);
        if (btnTestAudioCapture != null) {
            btnTestAudioCapture.setOnClickListener(v -> {
                if (MediaAudioMonitorService.isCaptureActive()) {
                    MediaAudioMonitorService.stopMonitoring(this);
                    updateCaptureDebugUi();
                } else {
                    startCaptureTestFlow();
                }
            });
        }

        SwitchMaterial switchForceRms = findViewById(R.id.switchForceRmsCapture);
        if (switchForceRms != null) {
            switchForceRms.setChecked(settingsPrefs.getBoolean("force_rms_capture_mode", false));
            switchForceRms.setOnCheckedChangeListener((b, checked) ->
                    settingsPrefs.edit().putBoolean("force_rms_capture_mode", checked).apply());
        }

        SwitchMaterial switchDebugLog = findViewById(R.id.switchDebugInstaLog);
        if (switchDebugLog != null) {
            switchDebugLog.setChecked(settingsPrefs.getBoolean("debug_insta_log", false));
            switchDebugLog.setOnCheckedChangeListener((b, checked) -> {
                settingsPrefs.edit().putBoolean("debug_insta_log", checked).apply();
                if (checked && !isAccessibilityServiceEnabled(this, InstalarmAccessibilityService.class)) {
                    Toast.makeText(this, "Enable Accessibility to record Instagram events", Toast.LENGTH_SHORT).show();
                }
            });
        }

        View btnShareLog = findViewById(R.id.btnShareInstaLog);
        if (btnShareLog != null) {
            btnShareLog.setOnClickListener(v -> shareDebugLogFile());
        }

        View btnClearLog = findViewById(R.id.btnClearInstaLog);
        if (btnClearLog != null) {
            btnClearLog.setOnClickListener(v -> {
                InstalarmAccessibilityService.clearDebugLog(this);
                Toast.makeText(this, "Debug log cleared", Toast.LENGTH_SHORT).show();
            });
        }

        audioUiHandler.removeCallbacks(captureDebugTicker);
        audioUiHandler.post(captureDebugTicker);

        // Test Native App Mission (inside Developer section - starts real alarm sound + HUD)
        findViewById(R.id.btnTestReelsMission).setOnClickListener(v -> {
            if (!isInstagramInstalled()) {
                Toast.makeText(this, "Instagram is not installed", Toast.LENGTH_SHORT).show();
                return;
            }
            boolean isAccessOn = isAccessibilityServiceEnabled(this, InstalarmAccessibilityService.class);
            if (!isAccessOn) {
                requestPreventPowerOffActivation();
                return;
            }
            String soundUri = settingsPrefs.getString("default_sound_uri", "");
            Intent serviceIntent = new Intent(this, AlarmService.class);
            serviceIntent.putExtra("alarm_id", -1L);
            serviceIntent.putExtra("alarm_label", "Test Mission");
            serviceIntent.putExtra("sound_uri", soundUri);
            serviceIntent.putExtra("vibrate", true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
            AlarmReceiver.launchNextMission(this, -1L, "Test Mission", soundUri, true, 5, "reels_5");
        });

        updateSettingsDisplay();
    }

    private void showBackendUrlDialog() {
        EditText input = new EditText(this);
        input.setText(BackendSyncManager.getBackendUrl(this));
        input.setHint("https://instaclock-backend.onrender.com");
        input.setPadding(48, 32, 48, 24);
        input.setSingleLine(true);

        new AlertDialog.Builder(this)
                .setTitle("Backend Server URL")
                .setMessage("Default is https://instaclock-backend.onrender.com. Override only if self-hosting.")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    String val = input.getText().toString().trim();
                    if (!val.isEmpty()) {
                        BackendSyncManager.setBackendUrl(this, val);
                        Toast.makeText(this, "Server URL updated", Toast.LENGTH_SHORT).show();
                        updateSettingsDisplay();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showEmailSignInDialog() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(48, 24, 48, 12);

        EditText etEmail = new EditText(this);
        etEmail.setHint("Email address");
        etEmail.setInputType(android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        container.addView(etEmail);

        EditText etPass = new EditText(this);
        etPass.setHint("Password (min 6 chars)");
        etPass.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        container.addView(etPass);

        new AlertDialog.Builder(this)
                .setTitle("Sign in / Register")
                .setMessage("Progress will be synced to your email in MongoDB.")
                .setView(container)
                .setPositiveButton("Continue", (d, w) -> {
                    String email = etEmail.getText().toString().trim();
                    String pass = etPass.getText().toString();
                    BackendSyncManager.signInWithEmail(this, email, pass, (ok, msg) -> {
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                        updateSettingsDisplay();
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private boolean isInstagramInstalled() {
        try {
            getPackageManager().getPackageInfo("com.instagram.android", 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isMorningEditWindow() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return hour >= 6 && hour < 10;
    }

    private void showMorningLockDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Locked Until Morning")
                .setMessage("To protect your focus, Instagram limits can only be relaxed or turned off between 6:00 AM and 10:00 AM.")
                .setPositiveButton("OK", null)
                .show();
    }

    private void showInstagramLimitPicker() {
        String[] options = new String[]{"Off", "15 min / day", "30 min / day", "45 min / day", "60 min / day"};
        int[] values = new int[]{0, 15, 30, 45, 60};
        int currentLimit = settingsPrefs.getInt("insta_daily_limit_mins", 0);

        new AlertDialog.Builder(this)
                .setTitle("Daily Instagram Limit")
                .setItems(options, (dialog, which) -> {
                    int chosen = values[which];
                    boolean isWeakening = currentLimit > 0 && (chosen == 0 || chosen > currentLimit);
                    if (isWeakening && !isMorningEditWindow()) {
                        showMorningLockDialog();
                        return;
                    }
                    if (chosen > 0 && !isAccessibilityServiceEnabled(this, InstalarmAccessibilityService.class)) {
                        requestPreventPowerOffActivation();
                    }
                    settingsPrefs.edit().putInt("insta_daily_limit_mins", chosen).apply();
                    updateSettingsDisplay();
                })
                .show();
    }

    private void requestPreventPowerOffActivation() {
        // 1. Check Accessibility Service
        boolean isAccessibilityEnabled = isAccessibilityServiceEnabled(this, InstalarmAccessibilityService.class);
        // 2. Check Overlay Permission
        boolean hasOverlay = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            hasOverlay = Settings.canDrawOverlays(this);
        }

        if (!hasOverlay) {
            new AlertDialog.Builder(this)
                    .setTitle("Display Over Apps Permission")
                    .setMessage("To detect and display the warning screen over the power menu, please grant 'Display over other apps'.")
                    .setPositiveButton("Allow", (dialog, which) -> {
                        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName()));
                        startActivity(intent);
                    })
                    .setNegativeButton("Cancel", (dialog, which) -> {
                        switchSettingPreventPowerOff.setChecked(false);
                    })
                    .show();
            return;
        }

        if (!isAccessibilityEnabled) {
            new AlertDialog.Builder(this)
                    .setTitle("Accessibility Permission Required")
                    .setMessage("Enable InstaClock under Accessibility > Installed apps.\n\nOn Samsung tablets (One UI) or Android 13+:\n1. Tap InstaClock in Accessibility once if it shows Restricted setting.\n2. Open Settings > Apps > InstaClock.\n3. Tap the 3-dot menu at the top right and select Allow restricted settings.\n4. Return to Accessibility > Installed apps > InstaClock and turn it on.")
                    .setPositiveButton("Open Accessibility", (dialog, which) -> {
                        Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                        startActivity(intent);
                    })
                    .setNegativeButton("Cancel", (dialog, which) -> {
                        switchSettingPreventPowerOff.setChecked(false);
                    })
                    .setOnCancelListener(dialog -> switchSettingPreventPowerOff.setChecked(false))
                    .show();
            return;
        }

        settingsPrefs.edit().putBoolean("prevent_power_off", true).apply();
        updateSettingsDisplay();
        Toast.makeText(this, "Prevent power-off enabled", Toast.LENGTH_SHORT).show();
    }

    private void requestDeviceAdminActivation() {
        if (devicePolicyManager != null && !devicePolicyManager.isAdminActive(deviceAdminComponent)) {
            Intent intent = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
            intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, deviceAdminComponent);
            intent.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Activate Device Administrator to prevent Instalarm from being uninstalled while alarms and missions are active.");
            startActivityForResult(intent, REQUEST_DEVICE_ADMIN);
        } else {
            settingsPrefs.edit().putBoolean("prevent_uninstall", true).apply();
            updateSettingsDisplay();
            Toast.makeText(this, "🔒 Prevent Uninstall is Active", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean isAccessibilityServiceEnabled(Context context, Class<?> serviceClass) {
        AccessibilityManager am = (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (am == null) return false;
        List<AccessibilityServiceInfo> enabledServices = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_GENERIC);
        for (AccessibilityServiceInfo enabledService : enabledServices) {
            ComponentName enabledServiceComponentName = ComponentName.unflattenFromString(enabledService.getId());
            if (enabledServiceComponentName != null &&
                    enabledServiceComponentName.getClassName().equals(serviceClass.getName())) {
                return true;
            }
        }
        return false;
    }

    private void updateSettingsDisplay() {
        int snooze = settingsPrefs.getInt("default_snooze", 5);
        if (tvSettingSnoozeValue != null) {
            tvSettingSnoozeValue.setText(snooze + " min");
        }

        String soundName = settingsPrefs.getString("default_sound_name", "Default alarm");
        if (tvSettingSoundValue != null) {
            tvSettingSoundValue.setText(soundName);
        }

        boolean hasExact = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            hasExact = am != null && am.canScheduleExactAlarms();
        }
        if (tvSettingExactAlarmStatus != null) {
            tvSettingExactAlarmStatus.setText(hasExact ? "Granted" : "Required");
            tvSettingExactAlarmStatus.setTextColor(ContextCompat.getColor(this, hasExact ? R.color.success : R.color.primary));
        }

        // Prevent power-off status (strictly requires Overlay + Accessibility permissions)
        boolean hasOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
        boolean hasAccess = isAccessibilityServiceEnabled(this, InstalarmAccessibilityService.class);
        boolean isPowerOffEnabled = settingsPrefs.getBoolean("prevent_power_off", false) && hasOverlay && hasAccess;
        if (settingsPrefs.getBoolean("prevent_power_off", false) && (!hasOverlay || !hasAccess)) {
            settingsPrefs.edit().putBoolean("prevent_power_off", false).apply();
        }
        int blockCount = settingsPrefs.getInt("power_off_block_count", 0);
        if (switchSettingPreventPowerOff != null) {
            switchSettingPreventPowerOff.setOnCheckedChangeListener(null);
            switchSettingPreventPowerOff.setChecked(isPowerOffEnabled);
            switchSettingPreventPowerOff.setOnCheckedChangeListener((btn, isChecked) -> {
                if (isChecked) requestPreventPowerOffActivation();
                else {
                    settingsPrefs.edit().putBoolean("prevent_power_off", false).apply();
                    updateSettingsDisplay();
                }
            });
        }
        if (tvSettingPowerOffStatus != null) {
            tvSettingPowerOffStatus.setText(isPowerOffEnabled ? "Enabled" : "Disabled");
            tvSettingPowerOffStatus.setTextColor(ContextCompat.getColor(this, isPowerOffEnabled ? R.color.success : R.color.text_secondary));
        }

        // Prevent uninstall status (strictly requires active Device Admin)
        boolean isAdminActive = devicePolicyManager != null && devicePolicyManager.isAdminActive(deviceAdminComponent);
        if (settingsPrefs.getBoolean("prevent_uninstall", false) != isAdminActive) {
            settingsPrefs.edit().putBoolean("prevent_uninstall", isAdminActive).apply();
        }
        boolean isUninstallEnabled = isAdminActive;
        if (switchSettingPreventUninstall != null) {
            switchSettingPreventUninstall.setOnCheckedChangeListener(null);
            switchSettingPreventUninstall.setChecked(isUninstallEnabled);
            switchSettingPreventUninstall.setOnCheckedChangeListener((btn, isChecked) -> {
                if (isChecked) requestDeviceAdminActivation();
                else {
                    if (devicePolicyManager != null && devicePolicyManager.isAdminActive(deviceAdminComponent)) {
                        devicePolicyManager.removeActiveAdmin(deviceAdminComponent);
                    }
                    settingsPrefs.edit().putBoolean("prevent_uninstall", false).apply();
                    updateSettingsDisplay();
                }
            });
        }
        if (tvSettingUninstallStatus != null) {
            tvSettingUninstallStatus.setText(isUninstallEnabled ? "Enabled" : "Disabled");
            tvSettingUninstallStatus.setTextColor(ContextCompat.getColor(this, isUninstallEnabled ? R.color.success : R.color.text_secondary));
        }

        TextView tvSettingAppVersion = findViewById(R.id.tvSettingAppVersion);
        if (tvSettingAppVersion != null) {
            tvSettingAppVersion.setText("v" + AppUpdater.getCurrentVersion(this));
        }

        // Instagram Native App Status (minimal)
        boolean isInstaInstalled = isInstagramInstalled();
        boolean isAccessOn = isAccessibilityServiceEnabled(this, InstalarmAccessibilityService.class);

        TextView tvSettingInstaAppStatus = findViewById(R.id.tvSettingInstaAppStatus);
        View btnOpenInsta = findViewById(R.id.btnOpenNativeInstaApp);
        if (tvSettingInstaAppStatus != null) {
            if (isInstaInstalled && isAccessOn) {
                tvSettingInstaAppStatus.setText("Connected");
                tvSettingInstaAppStatus.setTextColor(ContextCompat.getColor(this, R.color.success));
            } else if (isInstaInstalled) {
                tvSettingInstaAppStatus.setText("Needs Accessibility");
                tvSettingInstaAppStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_insta));
            } else {
                tvSettingInstaAppStatus.setText("Not installed");
                tvSettingInstaAppStatus.setTextColor(ContextCompat.getColor(this, R.color.text_muted));
            }
        }
        if (btnOpenInsta != null) {
            btnOpenInsta.setVisibility(isInstaInstalled ? View.VISIBLE : View.GONE);
            btnOpenInsta.setEnabled(isInstaInstalled);
        }

        // Daily Usage Limit display
        int limitMins = settingsPrefs.getInt("insta_daily_limit_mins", 0);
        int usedMins = InstalarmAccessibilityService.getTodayUsageSeconds(settingsPrefs) / 60;
        if (tvSettingInstaLimitStatus != null) {
            if (limitMins <= 0) {
                tvSettingInstaLimitStatus.setText("Off");
                tvSettingInstaLimitStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            } else if (usedMins >= limitMins) {
                tvSettingInstaLimitStatus.setText(String.format(Locale.getDefault(), "%dm / %dm", usedMins, limitMins));
                tvSettingInstaLimitStatus.setTextColor(ContextCompat.getColor(this, R.color.primary));
            } else {
                tvSettingInstaLimitStatus.setText(String.format(Locale.getDefault(), "%dm / %dm", usedMins, limitMins));
                tvSettingInstaLimitStatus.setTextColor(ContextCompat.getColor(this, R.color.success));
            }
        }

        // Lock Instagram Now switch
        boolean isInstaLocked = settingsPrefs.getBoolean("insta_lock_now", false);
        if (switchSettingInstaLockNow != null) {
            switchSettingInstaLockNow.setOnCheckedChangeListener(null);
            switchSettingInstaLockNow.setChecked(isInstaLocked);
            switchSettingInstaLockNow.setOnCheckedChangeListener((btn, isChecked) -> {
                if (isChecked) {
                    if (!isAccessibilityServiceEnabled(this, InstalarmAccessibilityService.class)) {
                        requestPreventPowerOffActivation();
                    }
                    settingsPrefs.edit().putBoolean("insta_lock_now", true).apply();
                    updateSettingsDisplay();
                } else {
                    if (!isMorningEditWindow()) {
                        switchSettingInstaLockNow.setOnCheckedChangeListener(null);
                        switchSettingInstaLockNow.setChecked(true);
                        updateSettingsDisplay();
                        showMorningLockDialog();
                        return;
                    }
                    settingsPrefs.edit().putBoolean("insta_lock_now", false).apply();
                    updateSettingsDisplay();
                }
            });
        }
        if (tvSettingInstaLockStatus != null) {
            tvSettingInstaLockStatus.setText(isInstaLocked ? "Locked (6–10 AM unlock)" : "Off");
            tvSettingInstaLockStatus.setTextColor(ContextCompat.getColor(this,
                    isInstaLocked ? R.color.primary : R.color.text_secondary));
        }

        updateCodingSettingsDisplay();
    }

    private void updateCodingSettingsDisplay() {
        if (tvAccountEmail == null) return;

        SyntaxQuestionManager.ProgressSummary summary = SyntaxQuestionManager.getProgressSummary(this);
        if (tvStatBankCount != null) {
            tvStatBankCount.setText(String.valueOf(summary.totalEnabledQuestions));
        }
        if (tvStatPracticedCount != null) {
            tvStatPracticedCount.setText(String.valueOf(summary.practicedQuestions));
        }
        if (tvStatWeakCount != null) {
            tvStatWeakCount.setText(String.valueOf(summary.weakQuestions));
        }

        boolean loggedIn = BackendSyncManager.isLoggedIn(this);
        if (loggedIn) {
            String email = BackendSyncManager.getUserEmail(this);
            String initial = email.isEmpty() ? "U" : email.substring(0, 1).toUpperCase(Locale.ROOT);
            if (tvAccountAvatar != null) tvAccountAvatar.setText(initial);
            tvAccountEmail.setText(email);
            if (tvAccountSyncState != null) {
                tvAccountSyncState.setText(summary.pendingSyncCount > 0
                        ? summary.pendingSyncCount + " queued"
                        : "Synced");
            }
            if (layoutLoggedOutActions != null) layoutLoggedOutActions.setVisibility(View.GONE);
            if (layoutLoggedInActions != null) layoutLoggedInActions.setVisibility(View.VISIBLE);
        } else {
            if (tvAccountAvatar != null) tvAccountAvatar.setText("G");
            tvAccountEmail.setText("Offline Mode");
            if (tvAccountSyncState != null) {
                tvAccountSyncState.setText(summary.pendingSyncCount > 0
                        ? summary.pendingSyncCount + " local attempts"
                        : "Not signed in");
            }
            if (layoutLoggedOutActions != null) layoutLoggedOutActions.setVisibility(View.VISIBLE);
            if (layoutLoggedInActions != null) layoutLoggedInActions.setVisibility(View.GONE);
        }

        if (llCodingLanguagesContainer != null) {
            llCodingLanguagesContainer.removeAllViews();
            List<SyntaxQuestionManager.LanguageOption> langs = SyntaxQuestionManager.getAvailableLanguages(this);
            Set<String> enabled = SyntaxQuestionManager.getEnabledLanguages(this);
            float density = getResources().getDisplayMetrics().density;
            int pad = getResources().getDimensionPixelSize(R.dimen.card_padding);
            float titleSp = isTabletDevice() ? 18f : 15f;
            float subSp = isTabletDevice() ? 14f : 12f;

            for (int idx = 0; idx < langs.size(); idx++) {
                SyntaxQuestionManager.LanguageOption lang = langs.get(idx);
                if (idx > 0) {
                    View divider = new View(this);
                    LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, (int) Math.max(1, density));
                    divLp.setMarginStart(pad);
                    divider.setLayoutParams(divLp);
                    divider.setBackgroundColor(0xFF2C2C2E);
                    llCodingLanguagesContainer.addView(divider);
                }

                LinearLayout row = new LinearLayout(this);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                row.setLayoutParams(rowParams);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                row.setPadding(pad, (int) (10 * density), pad, (int) (10 * density));

                TextView tvName = new TextView(this);
                LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                tvName.setLayoutParams(nameLp);
                tvName.setText(lang.label);
                tvName.setTextColor(0xFFFFFFFF);
                tvName.setTextSize(titleSp);

                TextView tvCount = new TextView(this);
                tvCount.setText(String.valueOf(lang.count));
                tvCount.setTextColor(0xFF8E8E93);
                tvCount.setTextSize(subSp);
                tvCount.setTypeface(android.graphics.Typeface.MONOSPACE);
                tvCount.setPadding(0, 0, (int) (12 * density), 0);

                SwitchMaterial sw = new SwitchMaterial(this);
                sw.setThumbTintList(ContextCompat.getColorStateList(this, R.color.switch_thumb_selector));
                sw.setTrackTintList(ContextCompat.getColorStateList(this, R.color.switch_track_selector));
                boolean isChecked = enabled.contains(lang.key);
                sw.setChecked(isChecked);
                sw.setOnCheckedChangeListener((btn, checked) -> {
                    Set<String> updated = new LinkedHashSet<>(SyntaxQuestionManager.getEnabledLanguages(this));
                    if (checked) {
                        updated.add(lang.key);
                    } else {
                        if (updated.size() <= 1 && updated.contains(lang.key)) {
                            Toast.makeText(this, "Keep at least 1 language enabled", Toast.LENGTH_SHORT).show();
                            updateCodingSettingsDisplay();
                            return;
                        }
                        updated.remove(lang.key);
                    }
                    SyntaxQuestionManager.setEnabledLanguages(this, updated);
                    BackendSyncManager.syncIfOnline(this);
                    updateCodingSettingsDisplay();
                });

                row.addView(tvName);
                row.addView(tvCount);
                row.addView(sw);
                llCodingLanguagesContainer.addView(row);
            }
        }
    }

    private void updateUpcomingAlarmTicker() {
        if (layoutNextAlarmCountdown == null || tvNextAlarmCountdown == null) return;

        AlarmModel nextAlarm = null;
        long earliestTrigger = Long.MAX_VALUE;

        for (AlarmModel a : alarmList) {
            if (a.isEnabled()) {
                long trigger = AlarmScheduler.calculateNextTriggerTime(a.getHour(), a.getMinute(), a.getDays());
                if (trigger < earliestTrigger) {
                    earliestTrigger = trigger;
                    nextAlarm = a;
                }
            }
        }

        if (nextAlarm != null && earliestTrigger != Long.MAX_VALUE) {
            long diffMillis = earliestTrigger - System.currentTimeMillis();
            if (diffMillis > 0) {
                long totalMins = diffMillis / (1000 * 60);
                long hours = totalMins / 60;
                long mins = totalMins % 60;

                String text;
                if (hours == 0) {
                    text = "Ring in " + mins + " min";
                } else if (mins == 0) {
                    text = "Ring in " + hours + " hr";
                } else {
                    text = "Ring in " + hours + " hr. " + mins + " min";
                }

                tvNextAlarmCountdown.setText(text);
                layoutNextAlarmCountdown.setVisibility(View.VISIBLE);
                return;
            }
        }

        layoutNextAlarmCountdown.setVisibility(View.GONE);
    }

    private void setupSwipeToDelete() {
        ItemTouchHelper.SimpleCallback swipeCallback = new ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT) {
            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, @NonNull RecyclerView.ViewHolder target) {
                return false;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                int position = viewHolder.getAdapterPosition();
                if (position >= 0 && position < alarmList.size()) {
                    AlarmModel alarm = alarmList.get(position);
                    confirmAndDeleteAlarm(alarm, position);
                }
            }
        };

        new ItemTouchHelper(swipeCallback).attachToRecyclerView(rvAlarms);
    }

    private void checkExactAlarmBanner() {
        boolean hasExactAlarm = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            hasExactAlarm = am != null && am.canScheduleExactAlarms();
        }
        cardExactAlarmPermission.setVisibility(hasExactAlarm ? View.GONE : View.VISIBLE);
    }

    private void openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
            intent.setData(Uri.parse("package:" + getPackageName()));
            try {
                startActivity(intent);
            } catch (Exception ignored) {}
        }
    }

    private void checkPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.POST_NOTIFICATIONS}, 101);
            }
        }
    }

    private void loadAlarms() {
        alarmList.clear();
        alarmList.addAll(alarmDatabase.getAllAlarms());
        Collections.sort(alarmList, (a, b) -> {
            int comp = Integer.compare(a.getHour(), b.getHour());
            if (comp != 0) return comp;
            return Integer.compare(a.getMinute(), b.getMinute());
        });

        if (alarmsAdapter != null) {
            alarmsAdapter.notifyDataSetChanged();
        }

        tvEmptyAlarms.setVisibility(alarmList.isEmpty() ? View.VISIBLE : View.GONE);
        updateUpcomingAlarmTicker();
        UpcomingAlarmNotificationManager.updateUpcomingAlarmNotification(this);
    }

    @Override
    public void onToggle(AlarmModel alarm, boolean isEnabled) {
        alarm.setEnabled(isEnabled);
        alarmDatabase.updateAlarm(alarm);

        if (isEnabled) {
            AlarmScheduler.scheduleAlarm(this, alarm);
            Toast.makeText(this, "Alarm set for " + alarm.getFormattedTime() + " " + alarm.getAmPm(), Toast.LENGTH_SHORT).show();
        } else {
            AlarmScheduler.cancelAlarm(this, alarm.getId());
            if (AlarmService.isAlarmRunning() && (AlarmService.getCurrentAlarmId() == alarm.getId() || AlarmService.getCurrentAlarmId() <= 0)) {
                AlarmService.stopAlarm(this);
                InstalarmAccessibilityService.cancelActiveMission();
            }
            Toast.makeText(this, "Alarm disabled", Toast.LENGTH_SHORT).show();
        }

        updateUpcomingAlarmTicker();
        UpcomingAlarmNotificationManager.updateUpcomingAlarmNotification(this);
        if (rvAlarms != null) {
            rvAlarms.post(() -> {
                if (alarmsAdapter != null) alarmsAdapter.notifyDataSetChanged();
            });
        }
    }

    @Override
    public void onDelete(AlarmModel alarm, int position) {
        confirmAndDeleteAlarm(alarm, position);
    }

    @Override
    public void onEdit(AlarmModel alarm) {
        showAlarmEditDialog(alarm);
    }

    @Override
    public void onPreview(AlarmModel alarm) {
        Intent previewIntent = new Intent(this, RingingActivity.class);
        previewIntent.putExtra("alarm_id", alarm.getId());
        previewIntent.putExtra("alarm_label", alarm.getLabel());
        previewIntent.putExtra("dismiss_task", "none");
        previewIntent.putExtra("sound_uri", alarm.getSoundUri());
        previewIntent.putExtra("vibrate", alarm.isVibrate());
        previewIntent.putExtra("snooze_duration", alarm.getSnoozeDuration());
        startActivity(previewIntent);
    }

    @Override
    public void onSkipOnce(AlarmModel alarm) {
        alarm.setEnabled(false);
        alarmDatabase.updateAlarm(alarm);
        AlarmScheduler.cancelAlarm(this, alarm.getId());
        if (AlarmService.isAlarmRunning() && (AlarmService.getCurrentAlarmId() == alarm.getId() || AlarmService.getCurrentAlarmId() <= 0)) {
            AlarmService.stopAlarm(this);
            InstalarmAccessibilityService.cancelActiveMission();
        }
        Toast.makeText(this, "Alarm skipped", Toast.LENGTH_SHORT).show();
        loadAlarms();
    }

    @Override
    public void onDuplicate(AlarmModel alarm) {
        AlarmModel copy = new AlarmModel(
                System.currentTimeMillis(),
                alarm.getHour(),
                alarm.getMinute(),
                true,
                alarm.getDays(),
                alarm.getLabel(),
                alarm.getDismissTask(),
                alarm.isVibrate(),
                alarm.getSoundUri(),
                alarm.getSoundName(),
                alarm.getSnoozeDuration()
        );
        alarmDatabase.insertAlarm(copy);
        AlarmScheduler.scheduleAlarm(this, copy);
        Toast.makeText(this, "Alarm duplicated", Toast.LENGTH_SHORT).show();
        loadAlarms();
    }

    private void confirmAndDeleteAlarm(AlarmModel alarm, int position) {
        new AlertDialog.Builder(this)
                .setTitle("Delete Alarm")
                .setMessage("Are you sure you want to delete this alarm?")
                .setPositiveButton("Delete", (dialog, which) -> {
                    AlarmScheduler.cancelAlarm(this, alarm.getId());
                    if (AlarmService.isAlarmRunning() && (AlarmService.getCurrentAlarmId() == alarm.getId() || AlarmService.getCurrentAlarmId() <= 0)) {
                        AlarmService.stopAlarm(this);
                        InstalarmAccessibilityService.cancelActiveMission();
                    }
                    alarmDatabase.deleteAlarm(alarm.getId());
                    alarmList.remove(position);
                    alarmsAdapter.notifyItemRemoved(position);
                    tvEmptyAlarms.setVisibility(alarmList.isEmpty() ? View.VISIBLE : View.GONE);
                    updateUpcomingAlarmTicker();
                    Toast.makeText(this, "Alarm deleted", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", (dialog, which) -> {
                    alarmsAdapter.notifyItemChanged(position);
                })
                .setCancelable(false)
                .show();
    }

    private void showQuickAlarmDialog() {
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        sheet.setContentView(R.layout.dialog_quick_alarm);
        applyTabletBottomSheetWidth(sheet);

        TextView tvQuickMinutes = sheet.findViewById(R.id.tvQuickMinutes);
        TextView tvQuickRingAt = sheet.findViewById(R.id.tvQuickRingAt);
        TextView tvQuickSoundName = sheet.findViewById(R.id.tvQuickSoundName);
        SwitchMaterial switchQuickVibrate = sheet.findViewById(R.id.switchQuickVibrate);

        final int[] addedMinutes = {5};
        currentDialogSoundTextView = tvQuickSoundName;
        currentSelectedSoundUri = settingsPrefs.getString("default_sound_uri", "");
        currentSelectedSoundName = settingsPrefs.getString("default_sound_name", "Default alarm");
        if (tvQuickSoundName != null) {
            tvQuickSoundName.setText(currentSelectedSoundName);
        }

        Runnable updateQuickDisplay = () -> {
            if (tvQuickMinutes != null) {
                tvQuickMinutes.setText(String.valueOf(addedMinutes[0]));
            }
            Calendar cal = Calendar.getInstance();
            cal.add(Calendar.MINUTE, addedMinutes[0]);
            SimpleDateFormat fmt = new SimpleDateFormat("hh:mm a", Locale.getDefault());
            if (tvQuickRingAt != null) {
                tvQuickRingAt.setText("Ring at " + fmt.format(cal.getTime()).toLowerCase(Locale.getDefault()));
            }
        };
        updateQuickDisplay.run();

        View.OnClickListener addPreset = v -> {
            int delta = 0;
            int id = v.getId();
            if (id == R.id.btnQuick1m) delta = 1;
            else if (id == R.id.btnQuick5m) delta = 5;
            else if (id == R.id.btnQuick10m) delta = 10;
            else if (id == R.id.btnQuick15m) delta = 15;
            else if (id == R.id.btnQuick30m) delta = 30;
            else if (id == R.id.btnQuick60m) delta = 60;
            addedMinutes[0] += delta;
            updateQuickDisplay.run();
        };

        sheet.findViewById(R.id.btnQuick1m).setOnClickListener(addPreset);
        sheet.findViewById(R.id.btnQuick5m).setOnClickListener(addPreset);
        sheet.findViewById(R.id.btnQuick10m).setOnClickListener(addPreset);
        sheet.findViewById(R.id.btnQuick15m).setOnClickListener(addPreset);
        sheet.findViewById(R.id.btnQuick30m).setOnClickListener(addPreset);
        sheet.findViewById(R.id.btnQuick60m).setOnClickListener(addPreset);

        sheet.findViewById(R.id.btnQuickReset).setOnClickListener(v -> {
            addedMinutes[0] = 0;
            updateQuickDisplay.run();
        });

        sheet.findViewById(R.id.rowQuickSound).setOnClickListener(v -> openRingtonePicker(currentSelectedSoundUri));
        TextView btnPreviewQuick = sheet.findViewById(R.id.btnPreviewQuickSound);
        if (btnPreviewQuick != null) {
            btnPreviewQuick.setOnClickListener(v -> toggleSoundPreview(currentSelectedSoundUri, btnPreviewQuick));
        }
        sheet.setOnDismissListener(d -> stopSoundPreview());
        sheet.findViewById(R.id.btnQuickAlarmClose).setOnClickListener(v -> sheet.dismiss());

        sheet.findViewById(R.id.btnQuickSave).setOnClickListener(v -> {
            int mins = Math.max(1, addedMinutes[0]);
            Calendar cal = Calendar.getInstance();
            cal.add(Calendar.MINUTE, mins);
            int hour = cal.get(Calendar.HOUR_OF_DAY);
            int minute = cal.get(Calendar.MINUTE);
            boolean vibrate = switchQuickVibrate != null && switchQuickVibrate.isChecked();

            AlarmModel alarm = new AlarmModel(
                    System.currentTimeMillis(),
                    hour,
                    minute,
                    true,
                    "Once",
                    "Quick alarm",
                    "none",
                    vibrate,
                    currentSelectedSoundUri,
                    currentSelectedSoundName,
                    settingsPrefs.getInt("default_snooze", 5)
            );
            alarmDatabase.insertAlarm(alarm);
            AlarmScheduler.scheduleAlarm(this, alarm);
            Toast.makeText(this, "Quick alarm in " + mins + " min", Toast.LENGTH_SHORT).show();
            sheet.dismiss();
            loadAlarms();
        });

        sheet.show();
    }

    private void styleWheelPicker(NumberPicker picker) {
        if (picker == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            picker.setSelectionDividerHeight(0);
            picker.setTextColor(android.graphics.Color.WHITE);
            picker.setTextSize(isTabletDevice() ? 86f : 68f);
        }
    }

    private void showAlarmEditDialog(@Nullable AlarmModel alarmToEdit) {
        Dialog dialog = new Dialog(this, R.style.Theme_Instalarm_Dialog);
        dialog.setContentView(R.layout.dialog_alarm_edit);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setStatusBarColor(0xFF000000);
            dialog.getWindow().setNavigationBarColor(0xFF000000);
            dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        applyTabletMaxWidth(dialog.findViewById(R.id.editContentContainer), 680);
        applyTabletMaxWidth(dialog.findViewById(R.id.btnSaveAlarmBottom), 680);

        TextView tvTitle = dialog.findViewById(R.id.tvEditDialogTitle);
        TextView tvEditRingCountdown = dialog.findViewById(R.id.tvEditRingCountdown);
        NumberPicker npHour = dialog.findViewById(R.id.npHour);
        NumberPicker npMinute = dialog.findViewById(R.id.npMinute);
        NumberPicker npAmPm = dialog.findViewById(R.id.npAmPm);

        npHour.setMinValue(1);
        npHour.setMaxValue(12);
        npHour.setFormatter(i -> String.format(Locale.getDefault(), "%02d", i));

        npMinute.setMinValue(0);
        npMinute.setMaxValue(59);
        npMinute.setFormatter(i -> String.format(Locale.getDefault(), "%02d", i));

        npAmPm.setMinValue(0);
        npAmPm.setMaxValue(1);
        npAmPm.setDisplayedValues(new String[]{"a.m.", "p.m."});
        npAmPm.setWrapSelectorWheel(false);

        styleWheelPicker(npHour);
        styleWheelPicker(npMinute);
        styleWheelPicker(npAmPm);

        EditText etLabel = dialog.findViewById(R.id.etAlarmLabel);
        CheckBox cbDaily = dialog.findViewById(R.id.cbDaily);
        SwitchMaterial switchVibrate = dialog.findViewById(R.id.switchVibrate);

        ToggleButton btnSun = dialog.findViewById(R.id.btnDaySun);
        ToggleButton btnMon = dialog.findViewById(R.id.btnDayMon);
        ToggleButton btnTue = dialog.findViewById(R.id.btnDayTue);
        ToggleButton btnWed = dialog.findViewById(R.id.btnDayWed);
        ToggleButton btnThu = dialog.findViewById(R.id.btnDayThu);
        ToggleButton btnFri = dialog.findViewById(R.id.btnDayFri);
        ToggleButton btnSat = dialog.findViewById(R.id.btnDaySat);

        final String[] missionSlots = new String[]{"reels_10", "", ""};
        TextView tvMissionCountBadge = dialog.findViewById(R.id.tvMissionCountBadge);
        TextView[] slotIcons = new TextView[]{
                dialog.findViewById(R.id.tvMissionSlot1Icon),
                dialog.findViewById(R.id.tvMissionSlot2Icon),
                dialog.findViewById(R.id.tvMissionSlot3Icon)
        };
        TextView[] slotLabels = new TextView[]{
                dialog.findViewById(R.id.tvMissionSlot1Label),
                dialog.findViewById(R.id.tvMissionSlot2Label),
                dialog.findViewById(R.id.tvMissionSlot3Label)
        };

        Runnable updateMissionSlotUI = () -> {
            int activeCount = 0;
            for (int i = 0; i < 3; i++) {
                String t = missionSlots[i] != null ? missionSlots[i].trim() : "";
                if (t.isEmpty() || "none".equalsIgnoreCase(t)) {
                    slotIcons[i].setText("+");
                    slotIcons[i].setTextColor(0xFF64748B);
                    slotLabels[i].setText("");
                } else {
                    activeCount++;
                    slotIcons[i].setTextColor(0xFFFFFFFF);
                    if (t.startsWith("coding")) {
                        String count = t.contains("_") ? t.split("_")[1] : "5";
                        slotIcons[i].setText("</>");
                        slotIcons[i].setTextColor(0xFF38BDF8);
                        slotLabels[i].setText(count + " Code");
                    } else if (t.startsWith("reels")) {
                        String count = t.contains("_") ? t.split("_")[1] : "10";
                        slotIcons[i].setText("IG");
                        slotIcons[i].setTextColor(0xFFFF453A);
                        slotLabels[i].setText(count + " Reels");
                    } else if ("math".equalsIgnoreCase(t)) {
                        slotIcons[i].setText("+");
                        slotIcons[i].setTextColor(0xFF30D158);
                        slotLabels[i].setText("Math");
                    } else if ("shake".equalsIgnoreCase(t)) {
                        slotIcons[i].setText("~");
                        slotIcons[i].setTextColor(0xFFFF9F0A);
                        slotLabels[i].setText("Shake");
                    }
                }
            }
            tvMissionCountBadge.setText(activeCount + "/3");
        };

        dialog.findViewById(R.id.cardMissionSlot1).setOnClickListener(v ->
                showMissionPickerSheet(0, missionSlots, updateMissionSlotUI));
        dialog.findViewById(R.id.cardMissionSlot2).setOnClickListener(v ->
                showMissionPickerSheet(1, missionSlots, updateMissionSlotUI));
        dialog.findViewById(R.id.cardMissionSlot3).setOnClickListener(v ->
                showMissionPickerSheet(2, missionSlots, updateMissionSlotUI));

        TextView tvSelectedSound = dialog.findViewById(R.id.tvSelectedSound);
        TextView tvSelectedSnooze = dialog.findViewById(R.id.tvSelectedSnooze);

        final int[] chosenSnooze = {alarmToEdit != null ? alarmToEdit.getSnoozeDuration() : settingsPrefs.getInt("default_snooze", 5)};
        tvSelectedSnooze.setText(chosenSnooze[0] + " minutes");

        dialog.findViewById(R.id.btnSelectSnoozeDuration).setOnClickListener(v -> {
            showSnoozePicker(mins -> {
                chosenSnooze[0] = mins;
                tvSelectedSnooze.setText(mins + " minutes");
            });
        });

        currentDialogSoundTextView = tvSelectedSound;
        if (alarmToEdit != null) {
            currentSelectedSoundUri = alarmToEdit.getSoundUri();
            currentSelectedSoundName = alarmToEdit.getSoundName();
        } else {
            currentSelectedSoundUri = settingsPrefs.getString("default_sound_uri", "");
            currentSelectedSoundName = settingsPrefs.getString("default_sound_name", "Default alarm");
        }
        tvSelectedSound.setText(currentSelectedSoundName);

        dialog.findViewById(R.id.btnSelectSound).setOnClickListener(v -> openRingtonePicker(currentSelectedSoundUri));
        TextView btnPreviewDialog = dialog.findViewById(R.id.btnPreviewDialogSound);
        if (btnPreviewDialog != null) {
            btnPreviewDialog.setOnClickListener(v -> toggleSoundPreview(currentSelectedSoundUri, btnPreviewDialog));
        }
        dialog.setOnDismissListener(d -> stopSoundPreview());

        // Runnable to recalculate "Ring in X hr Y min" ticker inside dialog
        Runnable recalculateCountdown = () -> {
            int h12 = npHour.getValue();
            boolean isPm = npAmPm.getValue() == 1;
            int h = (h12 == 12) ? (isPm ? 12 : 0) : (isPm ? h12 + 12 : h12);
            int m = npMinute.getValue();

            List<String> activeDays = new ArrayList<>();
            if (btnSun.isChecked()) activeDays.add("Sun");
            if (btnMon.isChecked()) activeDays.add("Mon");
            if (btnTue.isChecked()) activeDays.add("Tue");
            if (btnWed.isChecked()) activeDays.add("Wed");
            if (btnThu.isChecked()) activeDays.add("Thu");
            if (btnFri.isChecked()) activeDays.add("Fri");
            if (btnSat.isChecked()) activeDays.add("Sat");

            String daysFormatted = activeDays.isEmpty() ? "Once" : (activeDays.size() == 7 ? "Daily" : String.join(",", activeDays));
            long nextTime = AlarmScheduler.calculateNextTriggerTime(h, m, daysFormatted);
            long diff = nextTime - System.currentTimeMillis();

            if (diff > 0) {
                long totalMins = diff / (1000 * 60);
                long hours = totalMins / 60;
                long mins = totalMins % 60;
                tvEditRingCountdown.setText("Ring in " + (hours > 0 ? hours + " hr. " : "") + mins + " min");
            }
        };

        NumberPicker.OnValueChangeListener wheelListener = (picker, oldVal, newVal) -> recalculateCountdown.run();
        npHour.setOnValueChangedListener(wheelListener);
        npMinute.setOnValueChangedListener(wheelListener);
        npAmPm.setOnValueChangedListener(wheelListener);

        // Daily CheckBox Listener
        cbDaily.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) {
                btnSun.setChecked(isChecked);
                btnMon.setChecked(isChecked);
                btnTue.setChecked(isChecked);
                btnWed.setChecked(isChecked);
                btnThu.setChecked(isChecked);
                btnFri.setChecked(isChecked);
                btnSat.setChecked(isChecked);
                recalculateCountdown.run();
            }
        });

        // Day Buttons Listeners with visual sync
        View.OnClickListener dayClickListener = v -> {
            boolean allChecked = btnSun.isChecked() && btnMon.isChecked() && btnTue.isChecked()
                    && btnWed.isChecked() && btnThu.isChecked() && btnFri.isChecked() && btnSat.isChecked();
            cbDaily.setChecked(allChecked);
            recalculateCountdown.run();
        };

        btnSun.setOnClickListener(dayClickListener);
        btnMon.setOnClickListener(dayClickListener);
        btnTue.setOnClickListener(dayClickListener);
        btnWed.setOnClickListener(dayClickListener);
        btnThu.setOnClickListener(dayClickListener);
        btnFri.setOnClickListener(dayClickListener);
        btnSat.setOnClickListener(dayClickListener);

        if (alarmToEdit != null) {
            tvTitle.setText("Edit Alarm");
            int h24 = alarmToEdit.getHour();
            npAmPm.setValue(h24 >= 12 ? 1 : 0);
            int h12 = h24 % 12;
            npHour.setValue(h12 == 0 ? 12 : h12);
            npMinute.setValue(alarmToEdit.getMinute());
            etLabel.setText(alarmToEdit.getLabel());
            switchVibrate.setChecked(alarmToEdit.isVibrate());

            String days = alarmToEdit.getDays();
            boolean isDaily = "Daily".equals(days);
            btnSun.setChecked(days.contains("Sun") || isDaily);
            btnMon.setChecked(days.contains("Mon") || isDaily);
            btnTue.setChecked(days.contains("Tue") || isDaily);
            btnWed.setChecked(days.contains("Wed") || isDaily);
            btnThu.setChecked(days.contains("Thu") || isDaily);
            btnFri.setChecked(days.contains("Fri") || isDaily);
            btnSat.setChecked(days.contains("Sat") || isDaily);

            cbDaily.setChecked(isDaily || (btnSun.isChecked() && btnMon.isChecked() && btnTue.isChecked()
                    && btnWed.isChecked() && btnThu.isChecked() && btnFri.isChecked() && btnSat.isChecked()));

            String rawTask = alarmToEdit.getDismissTask();
            missionSlots[0] = "";
            missionSlots[1] = "";
            missionSlots[2] = "";
            if (rawTask != null && !"none".equalsIgnoreCase(rawTask)) {
                String[] parts = rawTask.split("\\|");
                for (int i = 0; i < Math.min(3, parts.length); i++) {
                    String p = parts[i].trim();
                    if (!p.isEmpty() && !"none".equalsIgnoreCase(p)) {
                        missionSlots[i] = p;
                    }
                }
            }
        } else {
            tvTitle.setText("Wake-up alarm");
            npAmPm.setValue(0);
            npHour.setValue(7);
            npMinute.setValue(0);
            etLabel.setText("Wake up early");
            switchVibrate.setChecked(true);
            missionSlots[0] = "reels_10";
            missionSlots[1] = "";
            missionSlots[2] = "";

            // Default to Weekdays checked
            btnMon.setChecked(true);
            btnTue.setChecked(true);
            btnWed.setChecked(true);
            btnThu.setChecked(true);
            btnFri.setChecked(true);
            btnSun.setChecked(false);
            btnSat.setChecked(false);
            cbDaily.setChecked(false);
        }

        updateMissionSlotUI.run();
        recalculateCountdown.run();

        View.OnClickListener saveAction = v -> {
            int h12Val = npHour.getValue();
            boolean isPmVal = npAmPm.getValue() == 1;
            int hour = (h12Val == 12) ? (isPmVal ? 12 : 0) : (isPmVal ? h12Val + 12 : h12Val);
            int minute = npMinute.getValue();
            String label = etLabel.getText().toString().trim();
            if (label.isEmpty()) label = "Wake up early";

            List<String> activeDays = new ArrayList<>();
            if (btnSun.isChecked()) activeDays.add("Sun");
            if (btnMon.isChecked()) activeDays.add("Mon");
            if (btnTue.isChecked()) activeDays.add("Tue");
            if (btnWed.isChecked()) activeDays.add("Wed");
            if (btnThu.isChecked()) activeDays.add("Thu");
            if (btnFri.isChecked()) activeDays.add("Fri");
            if (btnSat.isChecked()) activeDays.add("Sat");

            String daysFormatted;
            if (activeDays.isEmpty()) {
                daysFormatted = "Once";
            } else if (activeDays.size() == 7) {
                daysFormatted = "Daily";
            } else {
                daysFormatted = String.join(",", activeDays);
            }

            List<String> chosenTasks = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                String t = missionSlots[i] != null ? missionSlots[i].trim() : "";
                if (!t.isEmpty() && !"none".equalsIgnoreCase(t)) {
                    chosenTasks.add(t);
                }
            }
            String dismissTask = chosenTasks.isEmpty() ? "none" : String.join("|", chosenTasks);
            boolean vibrate = switchVibrate.isChecked();

            AlarmModel alarm;
            if (alarmToEdit != null) {
                alarm = alarmToEdit;
                alarm.setHour(hour);
                alarm.setMinute(minute);
                alarm.setLabel(label);
                alarm.setDays(daysFormatted);
                alarm.setDismissTask(dismissTask);
                alarm.setVibrate(vibrate);
                alarm.setSoundUri(currentSelectedSoundUri);
                alarm.setSoundName(currentSelectedSoundName);
                alarm.setSnoozeDuration(chosenSnooze[0]);
                alarm.setEnabled(true);
                alarmDatabase.updateAlarm(alarm);
            } else {
                alarm = new AlarmModel(
                        System.currentTimeMillis(),
                        hour,
                        minute,
                        true,
                        daysFormatted,
                        label,
                        dismissTask,
                        vibrate,
                        currentSelectedSoundUri,
                        currentSelectedSoundName,
                        chosenSnooze[0]
                );
                alarmDatabase.insertAlarm(alarm);
            }

            AlarmScheduler.scheduleAlarm(this, alarm);
            Toast.makeText(this, "Alarm set for " + alarm.getFormattedTime() + " " + alarm.getAmPm(), Toast.LENGTH_SHORT).show();

            dialog.dismiss();
            loadAlarms();
        };

        dialog.findViewById(R.id.btnCancelAlarm).setOnClickListener(v -> dialog.dismiss());
        dialog.findViewById(R.id.btnSaveAlarmBottom).setOnClickListener(saveAction);

        dialog.show();
    }

    private void showMissionPickerSheet(int slotIndex, String[] missionSlots, Runnable onUpdated) {
        BottomSheetDialog picker = new BottomSheetDialog(this);
        picker.setContentView(R.layout.dialog_mission_picker);
        applyTabletBottomSheetWidth(picker);

        picker.findViewById(R.id.btnMissionPickerClose).setOnClickListener(v -> picker.dismiss());

        View rowCoding = picker.findViewById(R.id.rowMissionCoding);
        if (rowCoding != null) {
            rowCoding.setOnClickListener(v -> {
                picker.dismiss();
                showCodingConfigDrawer(slotIndex, missionSlots, onUpdated);
            });
        }

        picker.findViewById(R.id.rowMissionReels).setOnClickListener(v -> {
            picker.dismiss();
            showReelsCountDrawer(slotIndex, missionSlots, onUpdated);
        });

        picker.findViewById(R.id.rowMissionMath).setOnClickListener(v -> {
            missionSlots[slotIndex] = "math";
            onUpdated.run();
            picker.dismiss();
        });

        picker.findViewById(R.id.rowMissionShake).setOnClickListener(v -> {
            missionSlots[slotIndex] = "shake";
            onUpdated.run();
            picker.dismiss();
        });

        picker.findViewById(R.id.rowMissionNone).setOnClickListener(v -> {
            missionSlots[slotIndex] = "";
            onUpdated.run();
            picker.dismiss();
        });

        picker.show();
    }

    private void showCodingConfigDrawer(int slotIndex, String[] missionSlots, Runnable onUpdated) {
        BottomSheetDialog drawer = new BottomSheetDialog(this);
        drawer.setContentView(R.layout.dialog_mission_coding_config);
        applyTabletBottomSheetWidth(drawer);

        TextView tvLangSummary = drawer.findViewById(R.id.tvCodingConfigLangSummary);
        if (tvLangSummary != null) {
            Set<String> enabled = SyntaxQuestionManager.getEnabledLanguages(this);
            List<SyntaxQuestionManager.LanguageOption> avail = SyntaxQuestionManager.getAvailableLanguages(this);
            List<String> activeLabels = new ArrayList<>();
            for (SyntaxQuestionManager.LanguageOption opt : avail) {
                if (enabled.contains(opt.key)) {
                    activeLabels.add(opt.label);
                }
            }
            tvLangSummary.setText(activeLabels.isEmpty()
                    ? "All languages active"
                    : "Active: " + android.text.TextUtils.join(" • ", activeLabels));
        }

        NumberPicker npCodingCount = drawer.findViewById(R.id.npCodingCount);
        int currentCount = 5;
        if (missionSlots[slotIndex] != null && missionSlots[slotIndex].startsWith("coding_")) {
            try {
                currentCount = Integer.parseInt(missionSlots[slotIndex].split("_")[1]);
            } catch (Exception ignored) {}
        }
        if (npCodingCount != null) {
            npCodingCount.setMinValue(1);
            npCodingCount.setMaxValue(20);
            npCodingCount.setValue(Math.max(1, Math.min(20, currentCount)));
            npCodingCount.setWrapSelectorWheel(false);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                npCodingCount.setSelectionDividerHeight(0);
                npCodingCount.setTextColor(android.graphics.Color.WHITE);
                npCodingCount.setTextSize(54f);
            }
        }

        int[] presetIds = {R.id.btnCodingPreset3, R.id.btnCodingPreset5, R.id.btnCodingPreset10, R.id.btnCodingPreset15};
        int[] presetVals = {3, 5, 10, 15};
        for (int i = 0; i < presetIds.length; i++) {
            int val = presetVals[i];
            View btn = drawer.findViewById(presetIds[i]);
            if (btn != null && npCodingCount != null) {
                btn.setOnClickListener(v -> npCodingCount.setValue(val));
            }
        }

        drawer.findViewById(R.id.btnCodingConfigBack).setOnClickListener(v -> {
            drawer.dismiss();
            showMissionPickerSheet(slotIndex, missionSlots, onUpdated);
        });
        drawer.findViewById(R.id.btnCodingConfigClose).setOnClickListener(v -> drawer.dismiss());
        drawer.findViewById(R.id.btnCodingConfigComplete).setOnClickListener(v -> {
            int count = npCodingCount != null ? npCodingCount.getValue() : 5;
            missionSlots[slotIndex] = "coding_" + count;
            onUpdated.run();
            drawer.dismiss();
        });

        drawer.show();
    }

    private void showReelsCountDrawer(int slotIndex, String[] missionSlots, Runnable onUpdated) {
        BottomSheetDialog drawer = new BottomSheetDialog(this);
        drawer.setContentView(R.layout.dialog_mission_reels_config);
        applyTabletBottomSheetWidth(drawer);

        NumberPicker npReelCount = drawer.findViewById(R.id.npReelCount);
        int currentCount = 10;
        if (missionSlots[slotIndex] != null && missionSlots[slotIndex].startsWith("reels_")) {
            try {
                currentCount = Integer.parseInt(missionSlots[slotIndex].split("_")[1]);
            } catch (Exception ignored) {}
        }
        if (npReelCount != null) {
            npReelCount.setMinValue(1);
            npReelCount.setMaxValue(100);
            npReelCount.setValue(Math.max(1, Math.min(100, currentCount)));
            npReelCount.setWrapSelectorWheel(false);
        }

        drawer.findViewById(R.id.btnReelsConfigBack).setOnClickListener(v -> {
            drawer.dismiss();
            showMissionPickerSheet(slotIndex, missionSlots, onUpdated);
        });
        drawer.findViewById(R.id.btnReelsConfigClose).setOnClickListener(v -> drawer.dismiss());
        drawer.findViewById(R.id.btnReelsConfigComplete).setOnClickListener(v -> {
            int count = npReelCount != null ? npReelCount.getValue() : 10;
            missionSlots[slotIndex] = "reels_" + count;
            onUpdated.run();
            drawer.dismiss();
        });

        drawer.show();
    }

    interface OnSnoozeSelectedListener {
        void onSelected(int minutes);
    }

    private void showSnoozePicker(@Nullable OnSnoozeSelectedListener callback) {
        String[] options = new String[]{"3 minutes", "5 minutes", "10 minutes", "15 minutes", "20 minutes"};
        int[] values = new int[]{3, 5, 10, 15, 20};

        new AlertDialog.Builder(this)
                .setTitle("Select Snooze Duration")
                .setItems(options, (dialog, which) -> {
                    int chosen = values[which];
                    if (callback != null) {
                        callback.onSelected(chosen);
                    } else {
                        settingsPrefs.edit().putInt("default_snooze", chosen).apply();
                        updateSettingsDisplay();
                    }
                })
                .show();
    }

    private void openRingtonePicker(String currentUriStr) {
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        sheet.setContentView(R.layout.dialog_sound_picker);
        applyTabletBottomSheetWidth(sheet);

        LinearLayout listContainer = sheet.findViewById(R.id.llSoundPickerList);
        activeNowPlayingLayout = sheet.findViewById(R.id.layoutSoundNowPlaying);
        activeNowPlayingTitle = sheet.findViewById(R.id.tvNowPlayingTitle);
        activeNowPlayingTime = sheet.findViewById(R.id.tvNowPlayingTime);
        activeNowPlayingToggleBtn = sheet.findViewById(R.id.btnNowPlayingToggle);
        activeNowPlayingSeekBar = sheet.findViewById(R.id.sbNowPlayingProgress);

        String initialUri = currentUriStr != null
                ? currentUriStr
                : settingsPrefs.getString("default_sound_uri", "");

        final String[] pendingUri = {initialUri};
        final String[] pendingName = {resolveSoundDisplayName(initialUri)};

        if (activeNowPlayingSeekBar != null) {
            activeNowPlayingSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser && previewPlayer != null) {
                        try {
                            previewPlayer.seekTo(progress);
                            updateNowPlayingProgressUi();
                        } catch (Exception ignored) {}
                    }
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) { isUserSeekingAudio = true; }
                @Override public void onStopTrackingTouch(SeekBar seekBar) { isUserSeekingAudio = false; }
            });
        }

        if (activeNowPlayingToggleBtn != null) {
            activeNowPlayingToggleBtn.setOnClickListener(v -> {
                String targetUri = previewActiveUri != null ? previewActiveUri : pendingUri[0];
                String targetTitle = previewActiveUri != null ? previewActiveTitle : pendingName[0];
                toggleSoundPreview(targetUri, activePreviewButton, targetTitle);
            });
        }

        Runnable[] rebuildList = new Runnable[1];
        rebuildList[0] = () -> {
            if (listContainer == null) return;
            listContainer.removeAllViews();

            List<String> uris = new ArrayList<>();
            List<String> names = new ArrayList<>();
            List<Boolean> removable = new ArrayList<>();

            uris.add("");
            names.add("Default alarm");
            removable.add(false);

            try {
                String jsonStr = settingsPrefs.getString("cached_sounds_json", "[]");
                org.json.JSONArray arr = new org.json.JSONArray(jsonStr);
                for (int i = 0; i < arr.length(); i++) {
                    org.json.JSONObject obj = arr.getJSONObject(i);
                    String n = obj.optString("name", "");
                    String u = obj.optString("uri", "");
                    if (!n.isEmpty() && !u.isEmpty()) {
                        String path = Uri.parse(u).getPath();
                        if (path != null && new java.io.File(path).exists()) {
                            uris.add(u);
                            names.add(n);
                            removable.add(true);
                        }
                    }
                }
            } catch (Exception ignored) {}

            float density = getResources().getDisplayMetrics().density;
            for (int i = 0; i < uris.size(); i++) {
                final String trackUri = uris.get(i);
                final String trackName = names.get(i);
                final boolean canRemove = removable.get(i);
                final boolean isSelected = trackUri.equals(pendingUri[0]);
                final boolean isPlayingThis = previewPlayer != null
                        && !isPreviewPaused
                        && previewPlayer.isPlaying()
                        && trackUri.equals(previewActiveUri);

                LinearLayout row = new LinearLayout(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = (int) (8 * density);
                row.setLayoutParams(lp);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                row.setBackgroundResource(isSelected ? R.drawable.bg_badge_cyan : R.drawable.bg_dark_pill);
                int pad = (int) (10 * density);
                row.setPadding(pad, pad, pad, pad);
                row.setClickable(true);
                row.setFocusable(true);

                TextView btnPlay = new TextView(this);
                LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(
                        (int) (38 * density), (int) (38 * density));
                btnPlay.setLayoutParams(playLp);
                btnPlay.setBackgroundResource(R.drawable.bg_code_box);
                btnPlay.setGravity(android.view.Gravity.CENTER);
                btnPlay.setText(isPlayingThis ? "⏸" : "▶");
                btnPlay.setTextColor(0xFFFFFFFF);
                btnPlay.setTextSize(13f);
                btnPlay.setClickable(true);
                btnPlay.setFocusable(true);
                if (trackUri.equals(previewActiveUri)) {
                    activePreviewButton = btnPlay;
                }
                btnPlay.setOnClickListener(v -> toggleSoundPreview(trackUri, btnPlay, trackName));

                LinearLayout textCol = new LinearLayout(this);
                LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                textLp.setMarginStart((int) (12 * density));
                textCol.setLayoutParams(textLp);
                textCol.setOrientation(LinearLayout.VERTICAL);

                TextView tvName = new TextView(this);
                tvName.setText(trackName);
                tvName.setTextColor(isSelected ? 0xFF38BDF8 : 0xFFFFFFFF);
                tvName.setTextSize(isTabletDevice() ? 17f : 14f);
                tvName.setTypeface(null, android.graphics.Typeface.BOLD);
                tvName.setMaxLines(1);
                tvName.setEllipsize(android.text.TextUtils.TruncateAt.END);

                TextView tvSub = new TextView(this);
                tvSub.setText(canRemove ? "Imported audio" : "System default");
                tvSub.setTextColor(0xFF8E97A6);
                tvSub.setTextSize(isTabletDevice() ? 13f : 11f);

                textCol.addView(tvName);
                textCol.addView(tvSub);

                row.addView(btnPlay);
                row.addView(textCol);

                if (isSelected) {
                    TextView tvCheck = new TextView(this);
                    tvCheck.setText("✓");
                    tvCheck.setTextColor(0xFF30D158);
                    tvCheck.setTextSize(16f);
                    tvCheck.setTypeface(null, android.graphics.Typeface.BOLD);
                    tvCheck.setPadding((int) (8 * density), 0, (int) (8 * density), 0);
                    row.addView(tvCheck);
                }

                if (canRemove) {
                    TextView btnRemove = new TextView(this);
                    LinearLayout.LayoutParams remLp = new LinearLayout.LayoutParams(
                            (int) (36 * density), (int) (36 * density));
                    btnRemove.setLayoutParams(remLp);
                    btnRemove.setGravity(android.view.Gravity.CENTER);
                    btnRemove.setText("✕");
                    btnRemove.setTextColor(0xFF8E97A6);
                    btnRemove.setTextSize(14f);
                    btnRemove.setClickable(true);
                    btnRemove.setFocusable(true);
                    btnRemove.setOnClickListener(v -> {
                        if (trackUri.equals(previewActiveUri)) {
                            stopSoundPreview();
                        }
                        removeCachedSoundEntry(trackUri);
                        if (trackUri.equals(pendingUri[0])) {
                            pendingUri[0] = "";
                            pendingName[0] = "Default alarm";
                            applySelectedSound("", "Default alarm");
                        }
                        rebuildList[0].run();
                    });
                    row.addView(btnRemove);
                }

                row.setOnClickListener(v -> {
                    pendingUri[0] = trackUri;
                    pendingName[0] = trackName;
                    applySelectedSound(trackUri, trackName);
                    rebuildList[0].run();
                });

                listContainer.addView(row);
            }
        };

        rebuildList[0].run();
        updateNowPlayingProgressUi();

        View btnPickFile = sheet.findViewById(R.id.btnPickAudioFromDevice);
        if (btnPickFile != null) {
            btnPickFile.setOnClickListener(v -> {
                stopSoundPreview();
                sheet.dismiss();
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("audio/*");
                startActivityForResult(intent, REQUEST_AUDIO_FILE_PICKER);
            });
        }

        View btnClose = sheet.findViewById(R.id.btnSoundPickerClose);
        if (btnClose != null) btnClose.setOnClickListener(v -> sheet.dismiss());

        View btnDone = sheet.findViewById(R.id.btnSoundPickerDone);
        if (btnDone != null) btnDone.setOnClickListener(v -> sheet.dismiss());

        sheet.setOnDismissListener(d -> {
            activeNowPlayingLayout = null;
            activeNowPlayingTitle = null;
            activeNowPlayingTime = null;
            activeNowPlayingToggleBtn = null;
            activeNowPlayingSeekBar = null;
            stopSoundPreview();
        });
        sheet.show();
    }

    private String resolveSoundDisplayName(String uriStr) {
        if (uriStr == null || uriStr.trim().isEmpty()) return "Default alarm";
        try {
            org.json.JSONArray arr = new org.json.JSONArray(settingsPrefs.getString("cached_sounds_json", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject obj = arr.getJSONObject(i);
                if (uriStr.equals(obj.optString("uri"))) {
                    return obj.optString("name", "Custom Sound");
                }
            }
        } catch (Exception ignored) {}
        return currentSelectedSoundName != null && !currentSelectedSoundName.isEmpty()
                ? currentSelectedSoundName : "Custom Sound";
    }

    private void removeCachedSoundEntry(String uri) {
        try {
            org.json.JSONArray existing = new org.json.JSONArray(settingsPrefs.getString("cached_sounds_json", "[]"));
            org.json.JSONArray updated = new org.json.JSONArray();
            for (int i = 0; i < existing.length(); i++) {
                org.json.JSONObject obj = existing.getJSONObject(i);
                if (!uri.equals(obj.optString("uri"))) {
                    updated.put(obj);
                }
            }
            settingsPrefs.edit().putString("cached_sounds_json", updated.toString()).apply();
            String path = Uri.parse(uri).getPath();
            if (path != null) {
                java.io.File f = new java.io.File(path);
                if (f.exists()) f.delete();
            }
        } catch (Exception ignored) {}
    }

    private void importQuestionBankFromUri(Uri uri) {
        try (java.io.InputStream in = getContentResolver().openInputStream(uri);
             java.io.BufferedReader reader = new java.io.BufferedReader(
                     new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            String raw = sb.toString().trim();
            org.json.JSONArray arr;
            if (raw.startsWith("[")) {
                arr = new org.json.JSONArray(raw);
            } else {
                org.json.JSONObject root = new org.json.JSONObject(raw);
                arr = root.optJSONArray("questions");
            }
            if (arr == null || arr.length() == 0) {
                Toast.makeText(this, "No valid questions found in JSON", Toast.LENGTH_SHORT).show();
                return;
            }
            int count = SyntaxQuestionManager.upsertQuestionsFromJsonArray(this, arr);
            Toast.makeText(this, "Imported " + count + " coding questions", Toast.LENGTH_LONG).show();
            updateSettingsDisplay();
        } catch (Exception e) {
            Toast.makeText(this, "Failed to import JSON: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void applySelectedSound(String uriStr, String name) {
        currentSelectedSoundUri = uriStr;
        currentSelectedSoundName = name;

        if (currentDialogSoundTextView != null) {
            currentDialogSoundTextView.setText(name);
        }

        settingsPrefs.edit()
                .putString("default_sound_uri", currentSelectedSoundUri)
                .putString("default_sound_name", currentSelectedSoundName)
                .apply();

        updateSettingsDisplay();
    }

    private void cacheAndSelectAudioFile(Uri sourceUri) {
        try {
            String displayName = "Custom Sound";
            try (android.database.Cursor cursor = getContentResolver().query(sourceUri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                    if (nameIdx >= 0) {
                        displayName = cursor.getString(nameIdx);
                    }
                }
            }

            String ext = ".mp3";
            int dot = displayName.lastIndexOf('.');
            if (dot >= 0 && dot < displayName.length() - 1) {
                String candidate = displayName.substring(dot).replaceAll("[^a-zA-Z0-9.]", "");
                if (candidate.length() >= 2 && candidate.length() <= 6) {
                    ext = candidate;
                }
            }

            java.io.File soundsDir = new java.io.File(getFilesDir(), "sounds");
            if (!soundsDir.exists()) soundsDir.mkdirs();
            java.io.File destFile = new java.io.File(soundsDir, "alarm_" + System.currentTimeMillis() + ext);

            try (java.io.InputStream in = getContentResolver().openInputStream(sourceUri);
                 java.io.OutputStream out = new java.io.FileOutputStream(destFile)) {
                if (in == null) {
                    Toast.makeText(this, "Could not read audio file", Toast.LENGTH_SHORT).show();
                    return;
                }
                byte[] buf = new byte[8192];
                int len;
                while ((len = in.read(buf)) > 0) {
                    out.write(buf, 0, len);
                }
            }

            String cachedUri = Uri.fromFile(destFile).toString();
            saveCachedSoundEntry(displayName, cachedUri);
            applySelectedSound(cachedUri, displayName);
            Toast.makeText(this, "Sound cached: " + displayName, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Failed to load audio file", Toast.LENGTH_SHORT).show();
        }
    }

    private void saveCachedSoundEntry(String name, String uri) {
        try {
            org.json.JSONArray existing = new org.json.JSONArray(settingsPrefs.getString("cached_sounds_json", "[]"));
            org.json.JSONArray updated = new org.json.JSONArray();
            org.json.JSONObject newest = new org.json.JSONObject();
            newest.put("name", name);
            newest.put("uri", uri);
            updated.put(newest);

            for (int i = 0; i < existing.length() && updated.length() < 10; i++) {
                org.json.JSONObject obj = existing.getJSONObject(i);
                if (!name.equals(obj.optString("name"))) {
                    updated.put(obj);
                }
            }
            settingsPrefs.edit().putString("cached_sounds_json", updated.toString()).apply();
        } catch (Exception ignored) {}
    }

    private final Runnable captureDebugTicker = new Runnable() {
        @Override
        public void run() {
            updateCaptureDebugUi();
            audioUiHandler.postDelayed(this, 500);
        }
    };

    private void updateCaptureDebugUi() {
        TextView tvCapStatus = findViewById(R.id.tvDebugCaptureStatus);
        TextView btnCap = findViewById(R.id.btnTestAudioCapture);
        if (tvCapStatus == null || btnCap == null) return;

        if (MediaAudioMonitorService.isCaptureActive()) {
            btnCap.setText("Stop");
            float rms = MediaAudioMonitorService.getCurrentRms();
            float maxRms = MediaAudioMonitorService.getMaxRms();
            tvCapStatus.setText(String.format(Locale.US, "RMS %.3f • Max %.3f", rms, maxRms));
            tvCapStatus.setTextColor(rms >= MediaAudioMonitorService.RMS_THRESHOLD ? 0xFF30D158 : 0xFFFF9F0A);
        } else {
            btnCap.setText("Start");
            String err = MediaAudioMonitorService.getCaptureError();
            if (!err.isEmpty()) {
                tvCapStatus.setText(err);
                tvCapStatus.setTextColor(0xFFFF453A);
            } else {
                tvCapStatus.setText("Idle");
                tvCapStatus.setTextColor(0xFF8E8E93);
            }
        }
    }

    private void startCaptureTestFlow() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Toast.makeText(this, "Requires Android 10 or higher", Toast.LENGTH_SHORT).show();
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_RECORD_AUDIO_CAPTURE);
            return;
        }
        android.media.projection.MediaProjectionManager mpm =
                (android.media.projection.MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (mpm != null) {
            startActivityForResult(mpm.createScreenCaptureIntent(), REQUEST_MEDIA_PROJECTION_CAPTURE);
        }
    }

    private void shareDebugLogFile() {
        java.io.File logFile = InstalarmAccessibilityService.getDebugLogFile(this);
        if (!logFile.exists() || logFile.length() == 0) {
            Toast.makeText(this, "No logged Instagram events yet", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Uri uri = androidx.core.content.FileProvider.getUriForFile(
                    this, getPackageName() + ".fileprovider", logFile);
            Intent sendIntent = new Intent(Intent.ACTION_SEND);
            sendIntent.setType("text/plain");
            sendIntent.putExtra(Intent.EXTRA_SUBJECT, "InstaClock Instagram Debug Log");
            sendIntent.putExtra(Intent.EXTRA_STREAM, uri);
            sendIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(sendIntent, "Share Debug Log"));
        } catch (Exception e) {
            Toast.makeText(this, "Failed to share log: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_RECORD_AUDIO_CAPTURE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startCaptureTestFlow();
            } else {
                Toast.makeText(this, "Microphone permission required by Android for AudioPlaybackCapture", Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_MEDIA_PROJECTION_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                MediaAudioMonitorService.startWithConsent(this, resultCode, data);
                Toast.makeText(this, "Media audio capture started", Toast.LENGTH_SHORT).show();
                updateCaptureDebugUi();
            } else {
                Toast.makeText(this, "Media projection cancelled", Toast.LENGTH_SHORT).show();
            }
        } else if (requestCode == REQUEST_AUDIO_FILE_PICKER && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                cacheAndSelectAudioFile(uri);
            }
        } else if (requestCode == REQUEST_QUESTION_JSON_PICKER && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                importQuestionBankFromUri(uri);
            }
        } else if (requestCode == REQUEST_RINGTONE_PICKER && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            if (uri != null) {
                Ringtone ringtone = RingtoneManager.getRingtone(this, uri);
                String name = ringtone != null ? ringtone.getTitle(this) : "Selected Sound";
                applySelectedSound(uri.toString(), name);
            }
        } else if (requestCode == REQUEST_DEVICE_ADMIN) {
            boolean isAdminActive = devicePolicyManager != null && devicePolicyManager.isAdminActive(deviceAdminComponent);
            settingsPrefs.edit().putBoolean("prevent_uninstall", isAdminActive).apply();
            updateSettingsDisplay();
            if (isAdminActive) {
                Toast.makeText(this, "🔒 Device Administrator Activated", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private final Runnable audioProgressRunnable = new Runnable() {
        @Override
        public void run() {
            if (previewPlayer != null && !isPreviewPaused) {
                updateNowPlayingProgressUi();
                audioUiHandler.postDelayed(this, 250);
            }
        }
    };

    private void updateNowPlayingProgressUi() {
        if (activeNowPlayingLayout == null) return;
        if (previewPlayer == null || previewActiveUri == null) {
            activeNowPlayingLayout.setVisibility(View.GONE);
            return;
        }
        activeNowPlayingLayout.setVisibility(View.VISIBLE);
        if (activeNowPlayingTitle != null) {
            activeNowPlayingTitle.setText(previewActiveTitle);
        }
        if (activeNowPlayingToggleBtn != null) {
            activeNowPlayingToggleBtn.setText(isPreviewPaused ? "▶" : "⏸");
        }
        try {
            int dur = Math.max(1, previewPlayer.getDuration());
            int pos = Math.max(0, Math.min(dur, previewPlayer.getCurrentPosition()));
            if (activeNowPlayingSeekBar != null && !isUserSeekingAudio) {
                activeNowPlayingSeekBar.setMax(dur);
                activeNowPlayingSeekBar.setProgress(pos);
            }
            if (activeNowPlayingTime != null) {
                activeNowPlayingTime.setText(formatAudioMs(pos) + " / " + formatAudioMs(dur));
            }
        } catch (Exception ignored) {}
    }

    private String formatAudioMs(int ms) {
        int totalSec = Math.max(0, ms / 1000);
        int mins = totalSec / 60;
        int secs = totalSec % 60;
        return String.format(Locale.US, "%d:%02d", mins, secs);
    }

    private void requestPreviewAudioFocus(AudioAttributes attrs) {
        if (previewAudioManager == null) {
            previewAudioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        }
        if (previewAudioManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            previewFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(focusChange -> {
                        if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                                || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                            if (previewPlayer != null && previewPlayer.isPlaying()) {
                                previewPlayer.pause();
                                isPreviewPaused = true;
                                if (activePreviewButton != null) activePreviewButton.setText("▶");
                                updateNowPlayingProgressUi();
                            }
                        }
                    })
                    .build();
            previewAudioManager.requestAudioFocus(previewFocusRequest);
        }
    }

    private void abandonPreviewAudioFocus() {
        if (previewAudioManager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && previewFocusRequest != null) {
            try {
                previewAudioManager.abandonAudioFocusRequest(previewFocusRequest);
            } catch (Exception ignored) {}
            previewFocusRequest = null;
        }
    }

    private void toggleSoundPreview(String uriStr, TextView btn) {
        toggleSoundPreview(uriStr, btn, resolveSoundDisplayName(uriStr));
    }

    private void toggleSoundPreview(String uriStr, TextView btn, String title) {
        String normalizedUri = uriStr != null ? uriStr.trim() : "";

        // Same track: true Play / Pause toggle without losing position
        if (previewPlayer != null && previewActiveUri != null && normalizedUri.equals(previewActiveUri)) {
            try {
                if (previewPlayer.isPlaying()) {
                    previewPlayer.pause();
                    isPreviewPaused = true;
                    audioUiHandler.removeCallbacks(audioProgressRunnable);
                    if (activePreviewButton != null) activePreviewButton.setText("▶");
                    if (btn != null) btn.setText("▶");
                    updateNowPlayingProgressUi();
                    return;
                } else if (isPreviewPaused) {
                    AudioAttributes attrs = new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build();
                    requestPreviewAudioFocus(attrs);
                    previewPlayer.start();
                    isPreviewPaused = false;
                    activePreviewButton = btn != null ? btn : activePreviewButton;
                    if (activePreviewButton != null) activePreviewButton.setText("⏸");
                    audioUiHandler.removeCallbacks(audioProgressRunnable);
                    audioUiHandler.post(audioProgressRunnable);
                    updateNowPlayingProgressUi();
                    return;
                }
            } catch (Exception ignored) {}
        }

        // Switching track or starting fresh
        stopSoundPreview();
        try {
            Uri soundUri = !normalizedUri.isEmpty()
                    ? Uri.parse(normalizedUri)
                    : RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (soundUri == null) {
                soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            }
            previewPlayer = new MediaPlayer();
            if ("file".equals(soundUri.getScheme()) && soundUri.getPath() != null) {
                java.io.FileInputStream fis = new java.io.FileInputStream(soundUri.getPath());
                previewPlayer.setDataSource(fis.getFD());
                fis.close();
            } else {
                previewPlayer.setDataSource(this, soundUri);
            }
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            previewPlayer.setAudioAttributes(attrs);
            requestPreviewAudioFocus(attrs);
            previewPlayer.prepare();
            previewPlayer.start();
            previewActiveUri = normalizedUri;
            previewActiveTitle = (title != null && !title.trim().isEmpty()) ? title.trim() : "Alarm Sound";
            isPreviewPaused = false;
            activePreviewButton = btn;
            if (btn != null) btn.setText("⏸");
            audioUiHandler.removeCallbacks(audioProgressRunnable);
            audioUiHandler.post(audioProgressRunnable);
            updateNowPlayingProgressUi();
            previewPlayer.setOnCompletionListener(mp -> stopSoundPreview());
        } catch (Exception e) {
            stopSoundPreview();
            Toast.makeText(this, "Could not play sound preview", Toast.LENGTH_SHORT).show();
        }
    }

    private void stopSoundPreview() {
        audioUiHandler.removeCallbacks(audioProgressRunnable);
        if (previewPlayer != null) {
            try {
                if (previewPlayer.isPlaying()) previewPlayer.stop();
                previewPlayer.release();
            } catch (Exception ignored) {}
            previewPlayer = null;
        }
        abandonPreviewAudioFocus();
        previewActiveUri = null;
        isPreviewPaused = false;
        if (activePreviewButton != null) {
            activePreviewButton.setText("▶");
            activePreviewButton = null;
        }
        updateNowPlayingProgressUi();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        audioUiHandler.removeCallbacks(captureDebugTicker);
        stopSoundPreview();
    }

    @Override
    public void onBackPressed() {
        if (isFabMenuOpen) {
            toggleFabMenu(false);
        } else if (tabAlarmsView.getVisibility() != View.VISIBLE) {
            switchTab(0);
        } else {
            super.onBackPressed();
        }
    }
}

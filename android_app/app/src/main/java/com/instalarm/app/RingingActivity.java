package com.instalarm.app;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.Random;

public class RingingActivity extends AppCompatActivity implements SensorEventListener {

    private long alarmId;
    private String label;
    private String dismissTask;
    private String remainingTasks;
    private String soundUri;
    private boolean vibrate;
    private int snoozeDuration;

    private TextView tvRingingTime;
    private TextView tvRingingDate;
    private TextView tvRingingLabel;
    private Button btnRingingSnooze;
    private Button btnRingingDismiss;

    // Math Task Views
    private View layoutMathTask;
    private TextView tvMathProgress;
    private TextView tvMathEquation;
    private TextView tvMathInput;
    private String mathCurrentInput = "";
    private int mathProblemIndex = 0;
    private final List<MathItem> mathProblems = new ArrayList<>();

    // Shake Task Views
    private View layoutShakeTask;
    private TextView tvShakeCount;
    private ProgressBar pbShakeProgress;
    private SensorManager sensorManager;
    private Sensor accelerometer;
    private int shakeCount = 0;
    private long lastShakeTime = 0;
    private static final int TARGET_SHAKES = 20;

    private View layoutReelsTask;
    private TextView tvReelsTaskTitle;
    private Button btnOpenInstagramMission;

    // Coding Syntax Quiz Views
    private View layoutCodingTask;
    private TextView tvCodingLangBadge, tvCodingTopicBadge, tvCodingRetryBadge, tvCodingQueueCount;
    private TextView tvCodingPrompt, tvCodingCodeContext, tvCodingFeedbackTitle, tvCodingExplanation;
    private ProgressBar pbCodingProgress;
    private MaterialButton[] codingOptionButtons;
    private View layoutCodingFeedback;
    private MaterialButton btnCodingNext;
    private final Queue<SyntaxQuestion> codingQueue = new LinkedList<>();
    private SyntaxQuestion currentCodingQuestion;
    private int codingInitialTotal = 0;
    private int codingSolvedCount = 0;
    private boolean codingAwaitingNext = false;

    private static final int REQUEST_RECORD_AUDIO_REELS = 901;
    private static final int REQUEST_MEDIA_PROJECTION_REELS = 902;
    private int pendingReelsTarget = 10;

    private View layoutTaskCompleted;
    private boolean isTaskCompleted = false;

    // Pause-while-solving audio timer (keeps alarm quiet for 20s while actively solving MCQ/Math)
    private TextView btnSolveAudioControl;
    private static final int QUIET_SOLVE_TIMEOUT_SEC = 20;
    private int quietSolveRemainingSec = 0;
    private boolean isQuietSolveActive = false;
    private final Handler quietSolveHandler = new Handler(Looper.getMainLooper());
    private final Runnable quietSolveTicker = new Runnable() {
        @Override
        public void run() {
            if (!isQuietSolveActive || isTaskCompleted) return;
            quietSolveRemainingSec--;
            if (quietSolveRemainingSec <= 0) {
                cancelQuietSolveAndUnmute(true);
            } else {
                updateSolveAudioPill();
                quietSolveHandler.postDelayed(this, 1000);
            }
        }
    };

    private final Handler clockHandler = new Handler(Looper.getMainLooper());
    private final Runnable clockRunnable = new Runnable() {
        @Override
        public void run() {
            updateClock();
            clockHandler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Turn screen on and show over lock screen
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD |
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            );
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        setContentView(R.layout.activity_ringing);

        extractIntentData();
        initViews();
        setupDismissTask();
        startAlarmAudioAndVibration();
        updateClock();
        clockHandler.postDelayed(clockRunnable, 1000);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) return;
        long incomingId = intent.getLongExtra("alarm_id", 0);
        boolean isNextMission = intent.getBooleanExtra("is_next_mission", false);
        // Ignore foreground notification re-delivery if user is already solving the active mission
        if (incomingId == alarmId && !isNextMission && !isTaskCompleted) {
            return;
        }
        setIntent(intent);
        extractIntentData();
        tvRingingLabel.setText(label);
        btnRingingSnooze.setText("Snooze (" + snoozeDuration + "m)");
        setupDismissTask();
    }

    private void extractIntentData() {
        Intent intent = getIntent();
        alarmId = intent.getLongExtra("alarm_id", 0);
        label = intent.getStringExtra("alarm_label");
        if (label == null || label.trim().isEmpty()) label = "Alarm";
        dismissTask = intent.getStringExtra("dismiss_task");
        if (dismissTask == null) dismissTask = "none";
        remainingTasks = intent.getStringExtra("remaining_tasks");
        if (remainingTasks == null) remainingTasks = "";
        soundUri = intent.getStringExtra("sound_uri");
        vibrate = intent.getBooleanExtra("vibrate", true);
        snoozeDuration = intent.getIntExtra("snooze_duration", 5);
        if (snoozeDuration <= 0) snoozeDuration = 5;
    }

    private void initViews() {
        View ringingContainer = findViewById(R.id.ringingContentContainer);
        if (ringingContainer != null && isTabletDevice()) {
            float density = getResources().getDisplayMetrics().density;
            android.view.ViewGroup.LayoutParams lp = ringingContainer.getLayoutParams();
            if (lp != null) {
                lp.width = (int) (680 * density);
                ringingContainer.setLayoutParams(lp);
            }
        }
        tvRingingTime = findViewById(R.id.tvRingingTime);
        tvRingingDate = findViewById(R.id.tvRingingDate);
        tvRingingLabel = findViewById(R.id.tvRingingLabel);
        btnRingingSnooze = findViewById(R.id.btnRingingSnooze);
        btnRingingDismiss = findViewById(R.id.btnRingingDismiss);

        layoutMathTask = findViewById(R.id.layoutMathTask);
        tvMathProgress = findViewById(R.id.tvMathProgress);
        tvMathEquation = findViewById(R.id.tvMathEquation);
        tvMathInput = findViewById(R.id.tvMathInput);

        layoutShakeTask = findViewById(R.id.layoutShakeTask);
        tvShakeCount = findViewById(R.id.tvShakeCount);
        pbShakeProgress = findViewById(R.id.pbShakeProgress);

        layoutReelsTask = findViewById(R.id.layoutReelsTask);
        tvReelsTaskTitle = findViewById(R.id.tvReelsTaskTitle);
        btnOpenInstagramMission = findViewById(R.id.btnOpenInstagramMission);

        layoutCodingTask = findViewById(R.id.layoutCodingTask);
        tvCodingLangBadge = findViewById(R.id.tvCodingLangBadge);
        tvCodingTopicBadge = findViewById(R.id.tvCodingTopicBadge);
        tvCodingRetryBadge = findViewById(R.id.tvCodingRetryBadge);
        tvCodingQueueCount = findViewById(R.id.tvCodingQueueCount);
        pbCodingProgress = findViewById(R.id.pbCodingProgress);
        tvCodingPrompt = findViewById(R.id.tvCodingPrompt);
        tvCodingCodeContext = findViewById(R.id.tvCodingCodeContext);
        layoutCodingFeedback = findViewById(R.id.layoutCodingFeedback);
        tvCodingFeedbackTitle = findViewById(R.id.tvCodingFeedbackTitle);
        tvCodingExplanation = findViewById(R.id.tvCodingExplanation);
        btnCodingNext = findViewById(R.id.btnCodingNext);
        codingOptionButtons = new MaterialButton[]{
                findViewById(R.id.btnCodingOpt0),
                findViewById(R.id.btnCodingOpt1),
                findViewById(R.id.btnCodingOpt2),
                findViewById(R.id.btnCodingOpt3)
        };

        layoutTaskCompleted = findViewById(R.id.layoutTaskCompleted);
        btnSolveAudioControl = findViewById(R.id.btnSolveAudioControl);
        if (btnSolveAudioControl != null) {
            btnSolveAudioControl.setOnClickListener(v -> pauseAlarmWhileSolving());
        }

        // Any touch inside coding/math area keeps the active-solving silence timer alive
        View.OnTouchListener solveTouchTrigger = (v, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                pauseAlarmWhileSolving();
            }
            return false;
        };
        if (layoutCodingTask != null) layoutCodingTask.setOnTouchListener(solveTouchTrigger);
        if (layoutMathTask != null) layoutMathTask.setOnTouchListener(solveTouchTrigger);

        tvRingingLabel.setText(label);
        btnRingingSnooze.setText("Snooze (" + snoozeDuration + "m)");

        btnRingingSnooze.setOnClickListener(v -> onSnoozeClicked());
        btnRingingDismiss.setOnClickListener(v -> onDismissClicked());
    }

    private void pauseAlarmWhileSolving() {
        String lower = dismissTask != null ? dismissTask.toLowerCase(Locale.US) : "";
        if (isTaskCompleted || (!lower.startsWith("coding") && !"math".equals(lower))) {
            return;
        }
        isQuietSolveActive = true;
        quietSolveRemainingSec = QUIET_SOLVE_TIMEOUT_SEC;
        AlarmService.muteSoundAndVibration();
        quietSolveHandler.removeCallbacks(quietSolveTicker);
        quietSolveHandler.postDelayed(quietSolveTicker, 1000);
        updateSolveAudioPill();
    }

    private void cancelQuietSolveAndUnmute(boolean shouldUnmute) {
        isQuietSolveActive = false;
        quietSolveRemainingSec = 0;
        quietSolveHandler.removeCallbacks(quietSolveTicker);
        if (shouldUnmute) {
            AlarmService.unmuteSoundAndVibration();
        }
        updateSolveAudioPill();
    }

    private void updateSolveAudioPill() {
        if (btnSolveAudioControl == null) return;
        String lower = dismissTask != null ? dismissTask.toLowerCase(Locale.US) : "";
        boolean supportsQuietSolve = !isTaskCompleted && (lower.startsWith("coding") || "math".equals(lower));
        if (!supportsQuietSolve) {
            btnSolveAudioControl.setVisibility(View.GONE);
            return;
        }
        btnSolveAudioControl.setVisibility(View.VISIBLE);
        if (isQuietSolveActive && quietSolveRemainingSec > 0) {
            btnSolveAudioControl.setText("Sound muted • " + quietSolveRemainingSec + "s");
            btnSolveAudioControl.setTextColor(0xFF30D158);
        } else {
            btnSolveAudioControl.setText("Tap to mute sound (20s)");
            btnSolveAudioControl.setTextColor(0xFF38BDF8);
        }
    }

    private void updateClock() {
        SimpleDateFormat timeFormat = new SimpleDateFormat("hh:mm a", Locale.getDefault());
        SimpleDateFormat dateFormat = new SimpleDateFormat("EEEE, MMMM d", Locale.getDefault());
        Date now = new Date();
        tvRingingTime.setText(timeFormat.format(now));
        tvRingingDate.setText(dateFormat.format(now));
    }

    private void startAlarmAudioAndVibration() {
        if (AlarmService.isAlarmRunning() && AlarmService.getCurrentAlarmId() == alarmId) {
            return;
        }
        Intent serviceIntent = new Intent(this, AlarmService.class);
        serviceIntent.putExtra("alarm_id", alarmId);
        serviceIntent.putExtra("alarm_label", label);
        serviceIntent.putExtra("sound_uri", soundUri);
        serviceIntent.putExtra("vibrate", vibrate);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
    }

    private boolean isTabletDevice() {
        return getResources().getConfiguration().smallestScreenWidthDp >= 600;
    }

    private void setupDismissTask() {
        cancelQuietSolveAndUnmute(false);
        layoutMathTask.setVisibility(View.GONE);
        layoutShakeTask.setVisibility(View.GONE);
        if (layoutReelsTask != null) layoutReelsTask.setVisibility(View.GONE);
        if (layoutCodingTask != null) layoutCodingTask.setVisibility(View.GONE);
        if (layoutTaskCompleted != null) layoutTaskCompleted.setVisibility(View.GONE);

        boolean isCoding = dismissTask.toLowerCase(Locale.US).startsWith("coding");
        if (isTabletDevice()) {
            tvRingingTime.setTextSize(isCoding ? 48f : 72f);
        } else {
            tvRingingTime.setTextSize(isCoding ? 36f : 54f);
        }

        if (isCoding) {
            isTaskCompleted = false;
            btnRingingDismiss.setEnabled(false);
            btnRingingDismiss.setAlpha(0.4f);
            if (layoutCodingTask != null) layoutCodingTask.setVisibility(View.VISIBLE);
            updateSolveAudioPill();

            int targetCount = 5;
            if (dismissTask.contains("_")) {
                try {
                    targetCount = Integer.parseInt(dismissTask.split("_")[1]);
                } catch (Exception ignored) {}
            }
            setupCodingQuiz(targetCount);
        } else if (dismissTask.toLowerCase(Locale.US).startsWith("reels")) {
            isTaskCompleted = false;
            btnRingingDismiss.setEnabled(false);
            btnRingingDismiss.setAlpha(0.4f);
            updateSolveAudioPill();
            if (layoutReelsTask != null) layoutReelsTask.setVisibility(View.VISIBLE);
            int targetReels = 10;
            if (dismissTask.contains("_")) {
                try {
                    targetReels = Integer.parseInt(dismissTask.split("_")[1]);
                } catch (Exception ignored) {}
            }
            final int finalTarget = targetReels;
            if (tvReelsTaskTitle != null) {
                tvReelsTaskTitle.setText("Watch " + finalTarget + " Instagram Reels to dismiss");
            }
            if (btnOpenInstagramMission != null) {
                btnOpenInstagramMission.setOnClickListener(v -> beginReelsWithAudioCapture(finalTarget));
            }
        } else if ("math".equalsIgnoreCase(dismissTask)) {
            isTaskCompleted = false;
            btnRingingDismiss.setEnabled(false);
            btnRingingDismiss.setAlpha(0.4f);
            updateSolveAudioPill();
            layoutMathTask.setVisibility(View.VISIBLE);
            generateMathProblems(3);
            setupMathKeypad();
            displayCurrentMathProblem();
        } else if ("shake".equalsIgnoreCase(dismissTask)) {
            isTaskCompleted = false;
            btnRingingDismiss.setEnabled(false);
            btnRingingDismiss.setAlpha(0.4f);
            updateSolveAudioPill();
            layoutShakeTask.setVisibility(View.VISIBLE);
            setupShakeSensor();
        } else {
            // No task required
            isTaskCompleted = true;
            updateSolveAudioPill();
            btnRingingDismiss.setEnabled(true);
            btnRingingDismiss.setAlpha(1.0f);
        }
    }

    private void beginReelsWithAudioCapture(int targetReels) {
        pendingReelsTarget = targetReels;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !MediaAudioMonitorService.isCaptureActive()) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_RECORD_AUDIO_REELS);
                return;
            }
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm != null) {
                try {
                    startActivityForResult(mpm.createScreenCaptureIntent(), REQUEST_MEDIA_PROJECTION_REELS);
                    return;
                } catch (Exception ignored) {}
            }
        }
        launchInstagramReelsNow(targetReels);
    }

    private void launchInstagramReelsNow(int targetReels) {
        if (!InstalarmAccessibilityService.isMissionActive()) {
            InstalarmAccessibilityService.startReelsMission(
                    this, targetReels, alarmId, label, soundUri, vibrate, snoozeDuration, remainingTasks, true);
        } else {
            InstalarmAccessibilityService.openInstagramReels(this);
        }
        finish();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_RECORD_AUDIO_REELS) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
                if (mpm != null) {
                    try {
                        startActivityForResult(mpm.createScreenCaptureIntent(), REQUEST_MEDIA_PROJECTION_REELS);
                        return;
                    } catch (Exception ignored) {}
                }
            }
            launchInstagramReelsNow(pendingReelsTarget);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_MEDIA_PROJECTION_REELS) {
            if (resultCode == RESULT_OK && data != null) {
                MediaAudioMonitorService.startWithConsent(this, resultCode, data);
            }
            launchInstagramReelsNow(pendingReelsTarget);
        }
    }

    // --- CODING SYNTAX MISSION LOGIC ---
    private void setupCodingQuiz(int targetCount) {
        codingQueue.clear();
        codingQueue.addAll(SyntaxQuestionManager.pickSessionQuestions(this, targetCount));
        if (codingQueue.isEmpty()) {
            Toast.makeText(this, "No coding questions found. Mission skipped.", Toast.LENGTH_SHORT).show();
            onTaskFullyCompleted();
            return;
        }
        codingInitialTotal = codingQueue.size();
        codingSolvedCount = 0;
        if (pbCodingProgress != null) {
            pbCodingProgress.setMax(codingInitialTotal);
            pbCodingProgress.setProgress(0);
        }

        if (codingOptionButtons != null) {
            for (int i = 0; i < codingOptionButtons.length; i++) {
                final int idx = i;
                if (codingOptionButtons[i] != null) {
                    codingOptionButtons[i].setOnClickListener(v -> onCodingOptionChosen(idx));
                }
            }
        }
        if (btnCodingNext != null) {
            btnCodingNext.setOnClickListener(v -> advanceCodingQueue());
        }
        displayNextCodingQuestion();
    }

    private void displayNextCodingQuestion() {
        currentCodingQuestion = codingQueue.poll();
        if (currentCodingQuestion == null) {
            BackendSyncManager.syncIfOnline(getApplicationContext());
            onTaskFullyCompleted();
            return;
        }

        codingAwaitingNext = false;
        if (layoutCodingFeedback != null) layoutCodingFeedback.setVisibility(View.GONE);

        if (tvCodingLangBadge != null) {
            tvCodingLangBadge.setText(currentCodingQuestion.languageLabel);
        }
        if (tvCodingTopicBadge != null) {
            tvCodingTopicBadge.setText(currentCodingQuestion.topic);
        }
        if (tvCodingRetryBadge != null) {
            tvCodingRetryBadge.setVisibility(currentCodingQuestion.isRetryInSession ? View.VISIBLE : View.GONE);
        }
        int remaining = codingQueue.size() + 1;
        if (tvCodingQueueCount != null) {
            tvCodingQueueCount.setText(String.format(Locale.getDefault(), "%d left", remaining));
        }
        if (pbCodingProgress != null) {
            pbCodingProgress.setProgress(codingSolvedCount);
        }
        if (tvCodingPrompt != null) {
            tvCodingPrompt.setText(currentCodingQuestion.prompt);
        }
        if (tvCodingCodeContext != null) {
            String ctx = currentCodingQuestion.codeContext != null ? currentCodingQuestion.codeContext.trim() : "";
            if (ctx.isEmpty()) {
                tvCodingCodeContext.setVisibility(View.GONE);
            } else {
                tvCodingCodeContext.setText(ctx);
                tvCodingCodeContext.setVisibility(View.VISIBLE);
            }
        }

        String[] letters = new String[]{"A", "B", "C", "D"};
        for (int i = 0; i < codingOptionButtons.length; i++) {
            MaterialButton btn = codingOptionButtons[i];
            if (btn == null) continue;
            if (i < currentCodingQuestion.options.size()) {
                btn.setVisibility(View.VISIBLE);
                btn.setEnabled(true);
                btn.setText(letters[i] + ".  " + currentCodingQuestion.options.get(i));
                btn.setBackgroundTintList(ColorStateList.valueOf(0xFF1C1C1E));
                btn.setStrokeColor(ColorStateList.valueOf(0xFF2C2C2E));
            } else {
                btn.setVisibility(View.GONE);
            }
        }
    }

    private void onCodingOptionChosen(int chosenIndex) {
        if (currentCodingQuestion == null || codingAwaitingNext) return;
        codingAwaitingNext = true;
        pauseAlarmWhileSolving();

        int correctIndex = currentCodingQuestion.correctIndex;
        boolean wasCorrect = (chosenIndex == correctIndex);

        SyntaxQuestionManager.recordAttempt(getApplicationContext(), currentCodingQuestion.id, chosenIndex, wasCorrect);

        for (int i = 0; i < codingOptionButtons.length; i++) {
            MaterialButton btn = codingOptionButtons[i];
            if (btn == null) continue;
            btn.setEnabled(false);
            if (i == correctIndex) {
                btn.setBackgroundTintList(ColorStateList.valueOf(0xFF112A22));
                btn.setStrokeColor(ColorStateList.valueOf(0xFF00E676));
            } else if (i == chosenIndex && !wasCorrect) {
                btn.setBackgroundTintList(ColorStateList.valueOf(0xFF2E151B));
                btn.setStrokeColor(ColorStateList.valueOf(0xFFFF4757));
            }
        }

        if (wasCorrect) {
            codingSolvedCount++;
            if (pbCodingProgress != null) pbCodingProgress.setProgress(Math.min(codingInitialTotal, codingSolvedCount));
            if (tvCodingFeedbackTitle != null) {
                tvCodingFeedbackTitle.setText("Correct");
                tvCodingFeedbackTitle.setTextColor(0xFF00E676);
            }
            if (btnCodingNext != null) {
                btnCodingNext.setText(codingQueue.isEmpty() ? "Finish" : "Next");
                btnCodingNext.setBackgroundTintList(ColorStateList.valueOf(0xFF00E676));
            }
        } else {
            // Re-queue wrong answer cleanly so user retries it until answered right
            currentCodingQuestion.isRetryInSession = true;
            codingQueue.offer(currentCodingQuestion);
            if (tvCodingFeedbackTitle != null) {
                tvCodingFeedbackTitle.setText("Incorrect — Re-queued for retry");
                tvCodingFeedbackTitle.setTextColor(0xFFFF4757);
            }
            if (btnCodingNext != null) {
                btnCodingNext.setText("Got it, Continue");
                btnCodingNext.setBackgroundTintList(ColorStateList.valueOf(0xFF38BDF8));
            }
        }

        if (tvCodingExplanation != null) {
            String expl = currentCodingQuestion.explanation != null ? currentCodingQuestion.explanation.trim() : "";
            tvCodingExplanation.setText(expl.isEmpty() ? "Review the highlighted answer above." : expl);
        }
        if (layoutCodingFeedback != null) {
            layoutCodingFeedback.setVisibility(View.VISIBLE);
        }
    }

    private void advanceCodingQueue() {
        pauseAlarmWhileSolving();
        displayNextCodingQuestion();
    }

    // --- MATH TASK LOGIC ---
    private void generateMathProblems(int count) {
        mathProblems.clear();
        Random rng = new Random();
        for (int i = 0; i < count; i++) {
            int op = rng.nextInt(3); // 0 = +, 1 = -, 2 = *
            int n1, n2, ans;
            String symbol;
            if (op == 0) {
                n1 = rng.nextInt(35) + 12;
                n2 = rng.nextInt(35) + 11;
                ans = n1 + n2;
                symbol = "+";
            } else if (op == 1) {
                n1 = rng.nextInt(40) + 20;
                n2 = rng.nextInt(n1 - 10) + 5;
                ans = n1 - n2;
                symbol = "-";
            } else {
                n1 = rng.nextInt(8) + 2;
                n2 = rng.nextInt(8) + 2;
                ans = n1 * n2;
                symbol = "×";
            }
            mathProblems.add(new MathItem(n1, n2, symbol, ans));
        }
        mathProblemIndex = 0;
    }

    private void displayCurrentMathProblem() {
        if (mathProblemIndex < mathProblems.size()) {
            MathItem item = mathProblems.get(mathProblemIndex);
            tvMathProgress.setText(String.format(Locale.getDefault(), "Solve 3 math problems (%d/3)", mathProblemIndex + 1));
            tvMathEquation.setText(String.format(Locale.getDefault(), "%d %s %d =", item.n1, item.symbol, item.n2));
            mathCurrentInput = "";
            tvMathInput.setText("?");
        }
    }

    private void setupMathKeypad() {
        int[] buttonIds = new int[]{
                R.id.btnKey0, R.id.btnKey1, R.id.btnKey2, R.id.btnKey3, R.id.btnKey4,
                R.id.btnKey5, R.id.btnKey6, R.id.btnKey7, R.id.btnKey8, R.id.btnKey9
        };

        for (int id : buttonIds) {
            Button b = findViewById(id);
            if (b != null) {
                b.setOnClickListener(v -> {
                    pauseAlarmWhileSolving();
                    if (mathCurrentInput.length() < 5) {
                        mathCurrentInput += ((Button) v).getText().toString();
                        tvMathInput.setText(mathCurrentInput);
                    }
                });
            }
        }

        Button btnClear = findViewById(R.id.btnKeyClear);
        if (btnClear != null) {
            btnClear.setOnClickListener(v -> {
                pauseAlarmWhileSolving();
                mathCurrentInput = "";
                tvMathInput.setText("?");
            });
        }

        Button btnOk = findViewById(R.id.btnKeyOk);
        if (btnOk != null) {
            btnOk.setOnClickListener(v -> {
                pauseAlarmWhileSolving();
                if (mathCurrentInput.isEmpty()) return;
                try {
                    int answer = Integer.parseInt(mathCurrentInput);
                    MathItem current = mathProblems.get(mathProblemIndex);
                    if (answer == current.answer) {
                        mathProblemIndex++;
                        if (mathProblemIndex >= mathProblems.size()) {
                            onTaskFullyCompleted();
                        } else {
                            displayCurrentMathProblem();
                        }
                    } else {
                        Toast.makeText(this, "Incorrect, try again!", Toast.LENGTH_SHORT).show();
                        mathCurrentInput = "";
                        tvMathInput.setText("?");
                    }
                } catch (Exception ignored) {}
            });
        }
    }

    // --- SHAKE TASK LOGIC ---
    private void setupShakeSensor() {
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager != null) {
            accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (accelerometer != null) {
                sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI);
            }
        }
        shakeCount = 0;
        tvShakeCount.setText(shakeCount + " / " + TARGET_SHAKES);
        pbShakeProgress.setProgress(0);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (isTaskCompleted) return;

        float x = event.values[0] / 9.80665f;
        float y = event.values[1] / 9.80665f;
        float z = event.values[2] / 9.80665f;

        float gForce = (float) Math.sqrt(x * x + y * y + z * z);

        if (gForce > 2.3f) {
            long now = System.currentTimeMillis();
            if (now - lastShakeTime > 250) {
                lastShakeTime = now;
                shakeCount++;
                tvShakeCount.setText(shakeCount + " / " + TARGET_SHAKES);
                pbShakeProgress.setProgress(shakeCount);

                if (shakeCount >= TARGET_SHAKES) {
                    if (sensorManager != null) {
                        sensorManager.unregisterListener(this);
                    }
                    onTaskFullyCompleted();
                }
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private void onTaskFullyCompleted() {
        isTaskCompleted = true;
        cancelQuietSolveAndUnmute(false);
        layoutMathTask.setVisibility(View.GONE);
        layoutShakeTask.setVisibility(View.GONE);
        if (layoutCodingTask != null) layoutCodingTask.setVisibility(View.GONE);
        if (layoutReelsTask != null) layoutReelsTask.setVisibility(View.GONE);
        layoutTaskCompleted.setVisibility(View.VISIBLE);

        btnRingingDismiss.setEnabled(true);
        btnRingingDismiss.setAlpha(1.0f);
        onDismissClicked();
    }

    private void onSnoozeClicked() {
        cancelQuietSolveAndUnmute(false);
        AlarmService.stopAlarm(this);

        AlarmDatabase db = AlarmDatabase.getInstance(this);
        AlarmModel alarm = db.getAlarmById(alarmId);
        if (alarm != null) {
            AlarmScheduler.scheduleSnooze(this, alarm, snoozeDuration);
        }

        Toast.makeText(this, "Alarm snoozed for " + snoozeDuration + " minutes", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void onDismissClicked() {
        if (!isTaskCompleted) {
            Toast.makeText(this, "Please complete the task to dismiss!", Toast.LENGTH_SHORT).show();
            return;
        }

        if (remainingTasks != null && !remainingTasks.trim().isEmpty()) {
            String nextChain = remainingTasks.trim();
            String[] parts = nextChain.split("\\|", 2);
            dismissTask = parts[0].trim();
            remainingTasks = parts.length > 1 ? parts[1].trim() : "";

            // Restore alarm sound while transitioning to next mission in-place
            AlarmService.unmuteSoundAndVibration();
            if (dismissTask.toLowerCase(Locale.US).startsWith("reels") && AlarmReceiver.isInstagramInstalled(this)) {
                int targetReels = 10;
                if (dismissTask.contains("_")) {
                    try {
                        targetReels = Integer.parseInt(dismissTask.split("_")[1]);
                    } catch (Exception ignored) {}
                }
                InstalarmAccessibilityService.startReelsMission(
                        this, targetReels, alarmId, label, soundUri, vibrate, snoozeDuration, remainingTasks, false);
            }
            setupDismissTask();
            return;
        }

        cancelQuietSolveAndUnmute(false);
        AlarmService.stopAlarm(this);

        AlarmDatabase db = AlarmDatabase.getInstance(this);
        AlarmModel alarm = db.getAlarmById(alarmId);
        if (alarm != null) {
            if ("Once".equalsIgnoreCase(alarm.getDays()) || alarm.getDays().isEmpty()) {
                alarm.setEnabled(false);
                db.updateAlarm(alarm);
            } else {
                AlarmScheduler.scheduleAlarm(this, alarm);
            }
        }

        Toast.makeText(this, "Alarm dismissed. Good morning!", Toast.LENGTH_SHORT).show();
        finish();
    }

    @Override
    protected void onStop() {
        super.onStop();
        String lower = dismissTask != null ? dismissTask.toLowerCase(Locale.US) : "";
        if (!isFinishing() && !isTaskCompleted && (lower.startsWith("coding") || "math".equals(lower))) {
            cancelQuietSolveAndUnmute(true);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        clockHandler.removeCallbacksAndMessages(null);
        quietSolveHandler.removeCallbacksAndMessages(null);
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
    }

    @Override
    public void onBackPressed() {
        // Prevent back press from dismissing alarm before task is completed
        if (isTaskCompleted) {
            super.onBackPressed();
        }
    }

    private static class MathItem {
        int n1, n2;
        String symbol;
        int answer;

        MathItem(int n1, int n2, String symbol, int answer) {
            this.n1 = n1;
            this.n2 = n2;
            this.symbol = symbol;
            this.answer = answer;
        }
    }
}

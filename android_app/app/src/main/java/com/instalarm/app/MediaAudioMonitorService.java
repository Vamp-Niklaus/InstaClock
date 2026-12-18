package com.instalarm.app;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

public class MediaAudioMonitorService extends Service {

    private static final String TAG = "MediaAudioMonitor";
    private static final String CHANNEL_ID = "audio_monitor_channel";
    private static final int NOTIFICATION_ID = 2002;
    private static final int SAMPLE_RATE = 44100;
    private static final int WINDOW_SAMPLES = (SAMPLE_RATE * 200) / 1000; // 200ms PCM window

    public static final float RMS_THRESHOLD = 0.004f;
    public static final String ACTION_START = "com.instalarm.app.ACTION_START_CAPTURE";
    public static final String ACTION_STOP = "com.instalarm.app.ACTION_STOP_CAPTURE";
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_RESULT_DATA = "result_data";

    private static volatile boolean sRunning = false;
    private static volatile float sCurrentRms = 0f;
    private static volatile float sMaxRms = 0f;
    private static volatile boolean sHasMeasuredNonZeroAudio = false;
    private static volatile String sCaptureError = "";

    private MediaProjection mediaProjection;
    private AudioRecord audioRecord;
    private Thread captureThread;
    private volatile boolean stopRequested = false;

    public static boolean isCaptureActive() {
        return sRunning;
    }

    public static float getCurrentRms() {
        return sCurrentRms;
    }

    public static float getMaxRms() {
        return sMaxRms;
    }

    public static boolean hasMeasuredNonZeroAudio() {
        return sHasMeasuredNonZeroAudio;
    }

    public static String getCaptureError() {
        return sCaptureError != null ? sCaptureError : "";
    }

    public static void startWithConsent(Context context, int resultCode, Intent resultData) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || resultData == null) return;
        Intent intent = new Intent(context, MediaAudioMonitorService.class);
        intent.setAction(ACTION_START);
        intent.putExtra(EXTRA_RESULT_CODE, resultCode);
        intent.putExtra(EXTRA_RESULT_DATA, resultData);
        ContextCompat.startForegroundService(context, intent);
    }

    public static void stopMonitoring(Context context) {
        sRunning = false;
        sCurrentRms = 0f;
        if (context != null) {
            Intent stopIntent = new Intent(context, MediaAudioMonitorService.class);
            stopIntent.setAction(ACTION_STOP);
            context.stopService(stopIntent);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            cleanup();
            stopSelf();
            return START_NOT_STICKY;
        }

        createNotificationChannel();
        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            sCaptureError = "Requires Android 10+";
            cleanup();
            stopSelf();
            return START_NOT_STICKY;
        }

        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED);
        Intent resultData = intent.getParcelableExtra(EXTRA_RESULT_DATA);
        if (resultCode != Activity.RESULT_OK || resultData == null) {
            sCaptureError = "Missing projection consent";
            cleanup();
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            sCaptureError = "RECORD_AUDIO permission not granted";
            cleanup();
            stopSelf();
            return START_NOT_STICKY;
        }

        startAudioCapture(resultCode, resultData);
        return START_NOT_STICKY;
    }

    private void startAudioCapture(int resultCode, Intent resultData) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        cleanup();
        stopRequested = false;
        sCaptureError = "";
        sCurrentRms = 0f;
        sMaxRms = 0f;
        sHasMeasuredNonZeroAudio = false;

        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm == null) {
                sCaptureError = "MediaProjectionManager unavailable";
                stopSelf();
                return;
            }
            mediaProjection = mpm.getMediaProjection(resultCode, resultData);
            if (mediaProjection == null) {
                sCaptureError = "Failed to acquire MediaProjection";
                stopSelf();
                return;
            }

            mediaProjection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    cleanup();
                    stopSelf();
                }
            }, new Handler(Looper.getMainLooper()));

            AudioPlaybackCaptureConfiguration config = new AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .build();

            AudioFormat format = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build();

            int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int bufSize = Math.max(minBuf, WINDOW_SAMPLES * 2 * 2);

            audioRecord = new AudioRecord.Builder()
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufSize)
                    .setAudioPlaybackCaptureConfig(config)
                    .build();

            if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                sCaptureError = "AudioRecord failed to initialize";
                cleanup();
                stopSelf();
                return;
            }

            audioRecord.startRecording();
            sRunning = true;

            captureThread = new Thread(() -> {
                short[] buffer = new short[WINDOW_SAMPLES];
                while (!stopRequested && audioRecord != null) {
                    int read = audioRecord.read(buffer, 0, buffer.length, AudioRecord.READ_BLOCKING);
                    if (read > 0) {
                        double sumSq = 0.0;
                        for (int i = 0; i < read; i++) {
                            double sample = buffer[i];
                            sumSq += sample * sample;
                        }
                        float rms = (float) (Math.sqrt(sumSq / read) / 32768.0);
                        sCurrentRms = rms;
                        if (rms > sMaxRms) {
                            sMaxRms = rms;
                        }
                        if (rms >= RMS_THRESHOLD) {
                            sHasMeasuredNonZeroAudio = true;
                        }
                    } else if (read < 0) {
                        break;
                    }
                }
                sRunning = false;
                sCurrentRms = 0f;
            }, "MediaRmsCaptureThread");
            captureThread.start();
        } catch (Throwable t) {
            Log.e(TAG, "Playback capture error: " + t.getMessage(), t);
            sCaptureError = t.getClass().getSimpleName() + ": " + t.getMessage();
            cleanup();
            stopSelf();
        }
    }

    private void cleanup() {
        stopRequested = true;
        sRunning = false;
        sCurrentRms = 0f;
        if (audioRecord != null) {
            try {
                audioRecord.stop();
            } catch (Exception ignored) {}
            try {
                audioRecord.release();
            } catch (Exception ignored) {}
            audioRecord = null;
        }
        if (captureThread != null) {
            try {
                captureThread.interrupt();
            } catch (Exception ignored) {}
            captureThread = null;
        }
        if (mediaProjection != null) {
            try {
                mediaProjection.stop();
            } catch (Exception ignored) {}
            mediaProjection = null;
        }
    }

    private Notification buildNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("InstaClock Audio Monitor")
                .setContentText("Measuring media audio level")
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Media Audio Monitor",
                    NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    @Override
    public void onDestroy() {
        cleanup();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

package com.instalarm.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

public class BackendSyncManager {

    public static final String GUEST_KEY = "_guest_";
    private static final String PREFS_NAME = "alarm_settings";
    private static final String KEY_BACKEND_URL = "backend_url";
    private static final String KEY_AUTH_TOKEN = "auth_token";
    private static final String KEY_USER_EMAIL = "user_email";
    private static final String KEY_USER_NAME = "user_name";
    private static final String DEFAULT_BACKEND_URL = "https://instaclock-backend.onrender.com";

    public interface SyncCallback {
        void onComplete(boolean success, String message);
    }

    public static String getBackendUrl(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String url = prefs.getString(KEY_BACKEND_URL, DEFAULT_BACKEND_URL).trim();
        if (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        return url.isEmpty() ? DEFAULT_BACKEND_URL : url;
    }

    public static void setBackendUrl(Context context, String url) {
        if (url == null) return;
        String clean = url.trim();
        if (clean.endsWith("/")) clean = clean.substring(0, clean.length() - 1);
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            clean = "http://" + clean;
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_BACKEND_URL, clean).apply();
    }

    public static boolean isLoggedIn(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return !prefs.getString(KEY_AUTH_TOKEN, "").isEmpty() && !prefs.getString(KEY_USER_EMAIL, "").isEmpty();
    }

    public static String getUserEmail(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_USER_EMAIL, "");
    }

    public static String getUserName(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_USER_NAME, "");
    }

    public static String getActiveUserKey(Context context) {
        String email = getUserEmail(context).trim().toLowerCase(Locale.US);
        return email.isEmpty() ? GUEST_KEY : email;
    }

    public static void openGoogleSignIn(Activity activity) {
        String baseUrl = getBackendUrl(activity);
        String startUrl = baseUrl + "/api/auth/google/start?app_redirect=" + Uri.encode("instaclock://auth");
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(startUrl));
        // Hint Android Chrome Custom Tabs cleanly with zero extra dependency
        android.os.Bundle extras = new android.os.Bundle();
        extras.putBinder("android.support.customtabs.extra.SESSION", null);
        intent.putExtras(extras);
        try {
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity, "Could not open browser for Google sign-in", Toast.LENGTH_SHORT).show();
        }
    }

    public static boolean handleAuthDeepLink(Context context, Uri data, SyncCallback callback) {
        if (data == null || !"instaclock".equals(data.getScheme()) || !"auth".equals(data.getHost())) {
            return false;
        }
        String token = data.getQueryParameter("token");
        String email = data.getQueryParameter("email");
        String name = data.getQueryParameter("name");
        if (token == null || token.isEmpty() || email == null || email.isEmpty()) {
            if (callback != null) callback.onComplete(false, "Sign-in response incomplete.");
            return true;
        }

        String cleanEmail = email.trim().toLowerCase(Locale.US);
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_AUTH_TOKEN, token)
                .putString(KEY_USER_EMAIL, cleanEmail)
                .putString(KEY_USER_NAME, name != null ? name.trim() : "")
                .apply();

        SyntaxQuestionManager.migrateGuestDataToEmail(context, cleanEmail);
        syncNow(context, false, callback);
        return true;
    }

    public static void signInWithEmail(Context context, String email, String password, SyncCallback callback) {
        new Thread(() -> {
            try {
                String endpoint = getBackendUrl(context) + "/api/auth/email";
                JSONObject payload = new JSONObject();
                payload.put("email", email.trim().toLowerCase(Locale.US));
                payload.put("password", password);

                HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
                }

                int code = conn.getResponseCode();
                String respStr = readStream(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
                conn.disconnect();

                JSONObject resp = new JSONObject(respStr);
                if (code >= 200 && code < 300 && resp.has("token")) {
                    String cleanEmail = resp.getString("email").trim().toLowerCase(Locale.US);
                    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                            .putString(KEY_AUTH_TOKEN, resp.getString("token"))
                            .putString(KEY_USER_EMAIL, cleanEmail)
                            .putString(KEY_USER_NAME, resp.optString("name", ""))
                            .apply();
                    SyntaxQuestionManager.migrateGuestDataToEmail(context, cleanEmail);
                    syncNow(context, false, callback);
                } else {
                    postCallback(callback, false, resp.optString("error", "Login failed (" + code + ")"));
                }
            } catch (Exception e) {
                postCallback(callback, false, "Server unreachable: " + e.getMessage());
            }
        }).start();
    }

    public static void signOut(Context context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .remove(KEY_AUTH_TOKEN)
                .remove(KEY_USER_EMAIL)
                .remove(KEY_USER_NAME)
                .apply();
    }

    public static boolean isOnline(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
        return nc != null && (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                || nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
    }

    public static void syncIfOnline(Context context) {
        if (isLoggedIn(context) && isOnline(context)) {
            syncNow(context, false, null);
        }
    }

    public static void syncNow(Context context, boolean includeQuestions, SyncCallback callback) {
        if (!isLoggedIn(context)) {
            postCallback(callback, false, "Sign in first to sync progress.");
            return;
        }
        String token = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_AUTH_TOKEN, "");
        String email = getActiveUserKey(context);

        new Thread(() -> {
            try {
                String endpoint = getBackendUrl(context) + "/api/sync";
                JSONObject payload = new JSONObject();
                payload.put("include_questions", includeQuestions);

                if (SyntaxQuestionManager.hasCustomLanguagePrefs(context)) {
                    JSONArray langsArr = new JSONArray(new ArrayList<>(SyntaxQuestionManager.getEnabledLanguages(context)));
                    payload.put("enabled_languages", langsArr);
                }
                payload.put("attempts", SyntaxQuestionManager.getUnsyncedAttemptsJson(context, email));

                HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setRequestProperty("Authorization", "Bearer " + token);
                conn.setDoOutput(true);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
                }

                int code = conn.getResponseCode();
                String respStr = readStream(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
                conn.disconnect();

                JSONObject resp = new JSONObject(respStr);
                if (code >= 200 && code < 300 && resp.optBoolean("ok", false)) {
                    JSONArray syncedIds = resp.optJSONArray("synced_attempt_ids");
                    JSONArray serverStats = resp.optJSONArray("stats");
                    SyntaxQuestionManager.applySyncedResponse(context, email, syncedIds, serverStats);

                    JSONArray remoteQuestions = resp.optJSONArray("questions");
                    if (remoteQuestions != null && remoteQuestions.length() > 0) {
                        SyntaxQuestionManager.upsertQuestionsFromJsonArray(context, remoteQuestions);
                    }

                    JSONArray remoteLangs = resp.optJSONArray("enabled_languages");
                    if (remoteLangs != null && remoteLangs.length() > 0) {
                        Set<String> langSet = new LinkedHashSet<>();
                        for (int i = 0; i < remoteLangs.length(); i++) {
                            langSet.add(remoteLangs.optString(i, "").toLowerCase(Locale.US));
                        }
                        if (!langSet.isEmpty()) {
                            SyntaxQuestionManager.setEnabledLanguages(context, langSet);
                        }
                    }
                    postCallback(callback, true, "Synced progress for " + email);
                } else {
                    postCallback(callback, false, resp.optString("error", "Sync error (" + code + ")"));
                }
            } catch (Exception e) {
                postCallback(callback, false, "Sync offline/failed: " + e.getMessage());
            }
        }).start();
    }

    private static String readStream(java.io.InputStream is) throws Exception {
        if (is == null) return "{}";
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            return sb.toString();
        }
    }

    private static void postCallback(SyncCallback cb, boolean ok, String msg) {
        if (cb == null) return;
        new Handler(Looper.getMainLooper()).post(() -> cb.onComplete(ok, msg));
    }
}

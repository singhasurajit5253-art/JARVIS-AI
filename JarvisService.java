package com.example.jarvis;

import android.app.*;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.*;
import android.provider.AlarmClock;
import android.speech.*;
import android.speech.tts.TextToSpeech;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.regex.*;

public class JarvisService extends Service implements RecognitionListener {
    private SpeechRecognizer ear;
    private TextToSpeech voice;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable listen = this::listen;
    private long awakeUntil;

    @Override public IBinder onBind(Intent i) { return null; }

    private Notification note(String text) {
        PendingIntent stop = PendingIntent.getService(this, 1,
            new Intent(this, JarvisService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "j")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Jarvis is listening").setContentText(text).setOnlyAlertOnce(true)
            .addAction(new Notification.Action.Builder(null, "Stop", stop).build()).build();
    }
    private void show(String text) { getSystemService(NotificationManager.class).notify(1, note(text)); }

    @Override public int onStartCommand(Intent in, int flags, int id) {
        if (in == null || "stop".equals(in.getAction())) { stopSelf(); return START_NOT_STICKY; }
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("j", "Jarvis", NotificationManager.IMPORTANCE_LOW));
        if (Build.VERSION.SDK_INT >= 30) startForeground(1, note("Say Jarvis"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        else startForeground(1, note("Say Jarvis"));
        if (ear == null) {
            voice = new TextToSpeech(this, s -> {});
            ear = SpeechRecognizer.createSpeechRecognizer(this);
            ear.setRecognitionListener(this);
            later(300);
        }
        return START_NOT_STICKY;
    }
    @Override public void onDestroy() {
        handler.removeCallbacks(listen);
        if (ear != null) ear.destroy();
        if (voice != null) voice.shutdown();
        super.onDestroy();
    }
    private void later(long ms) { handler.removeCallbacks(listen); handler.postDelayed(listen, ms); }
    private void listen() {
        if (voice.isSpeaking()) { later(500); return; }
        ear.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN"));
    }
    private void say(String s) { show(s); voice.speak(s, TextToSpeech.QUEUE_FLUSH, null, "j"); }
    private void open(Intent i) { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }

    private void handle(String heard) {
        String t = heard.toLowerCase(Locale.ROOT);
        Matcher w = Pattern.compile("\\b(jarvis|jervis|jarves|jarwis|service|travis)\\b").matcher(t);
        int i = w.find() ? w.end() : -1;
        if (i >= 0) t = t.substring(i).trim();
        else if (SystemClock.elapsedRealtime() > awakeUntil) return;
        if (t.isEmpty()) { awakeUntil = SystemClock.elapsedRealtime() + 10000; say("Yes, tell me"); return; }
        awakeUntil = 0;
        try { run(t); } catch (Exception e) { say("Sorry, I could not do that"); }
    }

    private void run(String t) throws Exception {
        if (t.contains("search")) {
            String site = t.contains("youtube") ? "youtube" : t.contains("instagram") ? "instagram" : "google";
            String q = t.replaceAll("\\b(on|in)\\s+(youtube|instagram|google)\\b", " ")
                .replaceAll("\\b(youtube|instagram|google)\\b", " ")
                .replaceAll("\\bsearch(\\s+for)?\\b", " ").trim().replaceAll("\\s+", " ");
            if (q.isEmpty()) { say("What should I search?"); return; }
            String base = site.equals("youtube") ? "https://www.youtube.com/results?search_query="
                : site.equals("instagram") ? "https://www.instagram.com/explore/search/keyword/?q="
                : "https://www.google.com/search?q=";
            say("Searching " + q + " on " + site);
            open(new Intent(Intent.ACTION_VIEW, Uri.parse(base + Uri.encode(q))));
        } else if (t.contains("torch") || t.contains("flashlight")) {
            boolean on = !t.contains("off");
            CameraManager cm = getSystemService(CameraManager.class);
            for (String id : cm.getCameraIdList())
                if (Boolean.TRUE.equals(cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) {
                    cm.setTorchMode(id, on);
                    say(on ? "Torch on" : "Torch off");
                    return;
                }
            say("No torch found");
        } else if (t.contains("alarm")) {
            Matcher m = Pattern.compile("(\\d{1,2})(?:[: ]?(\\d{2}))?\\s*(a\\.?m|p\\.?m)?").matcher(t);
            if (!m.find()) { say("Say: Jarvis, alarm 6 30 a m"); return; }
            int h = Integer.parseInt(m.group(1)), min = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
            if (m.group(3) != null) h = h % 12 + (m.group(3).startsWith("p") ? 12 : 0);
            if (h > 23 || min > 59) { say("That time is not valid"); return; }
            open(new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, min));
            say(String.format(Locale.US, "Setting alarm for %d:%02d", h, min));
        } else if (t.startsWith("open ")) {
            String name = t.substring(5).trim();
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo r : getPackageManager().queryIntentActivities(q, 0))
                if (r.loadLabel(getPackageManager()).toString().equalsIgnoreCase(name)) {
                    open(getPackageManager().getLaunchIntentForPackage(r.activityInfo.packageName));
                    say("Opening " + name);
                    return;
                }
            say("I could not find " + name);
        } else if (t.contains("time")) {
            say(new SimpleDateFormat("h:mm a", Locale.US).format(new Date()));
        } else {
            say("Searching");
            open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(t))));
        }
    }

    @Override public void onResults(Bundle r) {
        ArrayList<String> words = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (words != null && !words.isEmpty()) { show("Heard: " + words.get(0)); handle(words.get(0)); }
        later(500);
    }
    @Override public void onError(int error) {
        if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) show("Mic error " + error);
        later(1000);
    }
    @Override public void onReadyForSpeech(Bundle b) {}
    @Override public void onBeginningOfSpeech() {}
    @Override public void onRmsChanged(float v) {}
    @Override public void onBufferReceived(byte[] b) {}
    @Override public void onEndOfSpeech() {}
    @Override public void onPartialResults(Bundle b) {}
    @Override public void onEvent(int t, Bundle b) {}
}

package com.sawtak.gahez;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public class MainActivity extends Activity {
    static final String MODEL = "gemini-3.8-flash-tts";
    static final String BASE = "https://generativelanguage.googleapis.com/v1beta";
    static final int MAX_CHARS = 4000;

    static final String[] VOICE_NAMES = {"شريف", "عمرو", "طارق", "مريم", "فريدة"};
    static final String[] VOICE_IDS = {"Puck", "Fenrir", "Charon", "Kore", "Zephyr"};
    static final String[] VOICE_DESC = {"شاب وحماسي", "حكواتي دافئ", "عميق وواثق", "هادية وواضحة", "مشرقة وسريعة"};
    static final String[] MOODS = {"حماسي", "حكواتي", "مشوّق", "هادي", "إخباري", "كوميدي", "تعليمي", "دافئ"};
    static final String[] SAMPLE_TEXT = {
        "أهلًا بيك، أنا شريف، وده صوتي بالمصري.",
        "أهلًا بيك، أنا عمرو، وده صوتي بالمصري.",
        "أهلًا بيك، أنا طارق، وده صوتي بالمصري.",
        "أهلًا بيك، أنا مريم، وده صوتي بالمصري.",
        "أهلًا بيك، أنا فريدة، وده صوتي بالمصري."};
    static final int[] SAMPLE_MOOD = {0, 7, 4, 7, 0};
    static final long HISTORY_CAP_BYTES = 60L * 1024 * 1024;
    static final String[] MOOD_STYLE = {
        "Energetic, upbeat Egyptian Arabic (Cairo dialect), lively pace, confident delivery",
        "Warm storytelling Egyptian Arabic (Cairo dialect), like a hakawati telling a tale, expressive pauses",
        "Suspenseful Egyptian Arabic (Cairo dialect), building tension, dramatic pauses",
        "Calm, relaxed Egyptian Arabic (Cairo dialect), slow gentle pace",
        "Clear professional news-presenter Egyptian Arabic (Cairo dialect), steady and formal",
        "Funny, playful Egyptian Arabic (Cairo dialect), comic timing, light tone",
        "Clear educational Egyptian Arabic (Cairo dialect), patient explanatory tone",
        "Warm, intimate Egyptian Arabic (Cairo dialect), friendly and close"
    };

    SharedPreferences prefs;
    Handler ui = new Handler(Looper.getMainLooper());
    int voiceIdx, moodIdx;
    String draftText = "";
    File currentAudio;
    String currentLabel = "";
    MediaPlayer player;
    SeekBar seek;
    TextView timeLabel, playBtn;
    float speed = 1f;
    boolean generating;
    volatile HttpURLConnection activeConn;
    volatile boolean cancelGen;
    MediaPlayer samplePlayer;
    int samplePlayingIdx = -1;
    boolean sampleGenerating;
    final java.util.Map<Integer, TextView> sampleBtns = new java.util.HashMap<>();

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    GradientDrawable bg() {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{Color.parseColor("#191C23"), Color.parseColor("#050507")});
        return g;
    }
    GradientDrawable glass(int alpha, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.argb(alpha, 255, 255, 255));
        g.setCornerRadius(dp(radius));
        g.setStroke(dp(1), Color.argb(46, 255, 255, 255));
        return g;
    }
    GradientDrawable solid(String color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(color));
        g.setCornerRadius(dp(radius));
        return g;
    }
    TextView tv(String s, float size, String color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(Color.parseColor(color));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return t;
    }
    Button btn(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s); b.setTextSize(16); b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        if (primary) { b.setBackground(solid("#FFFFFF", 99)); b.setTextColor(Color.parseColor("#0A0A0C")); }
        else { b.setBackground(glass(26, 99)); b.setTextColor(Color.WHITE); }
        b.setPadding(dp(18), dp(14), dp(18), dp(14));
        return b;
    }
    LinearLayout col() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return l;
    }
    LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    LinearLayout.LayoutParams lpM(int w, int h, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = dp(top); return p;
    }
    ScrollView scroll(View inner) {
        ScrollView s = new ScrollView(this);
        s.setBackground(bg()); s.setFillViewport(true);
        s.addView(inner, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return s;
    }
    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("sawtak", MODE_PRIVATE);
        voiceIdx = prefs.getInt("voice", 0);
        moodIdx = prefs.getInt("mood", 0);
        draftText = prefs.getString("draft", "");
        if (loadKey() == null) showSetup(); else showMain();
    }
    @Override protected void onDestroy() { stopPlayer(); stopSample(); super.onDestroy(); }

    // ---------- key storage (Android Keystore AES-GCM) ----------
    SecretKey keystoreKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias("sawtak_key")) return ((KeyStore.SecretKeyEntry) ks.getEntry("sawtak_key", null)).getSecretKey();
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder("sawtak_key",
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build());
        return gen.generateKey();
    }
    void saveKey(String plain) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, keystoreKey());
            byte[] iv = c.getIV();
            byte[] enc = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            prefs.edit()
                .putString("key_iv", Base64.encodeToString(iv, Base64.NO_WRAP))
                .putString("key_enc", Base64.encodeToString(enc, Base64.NO_WRAP))
                .apply();
        } catch (Exception e) { toast("معرفناش نحفظ المفتاح على الجهاز"); }
    }
    String loadKey() {
        try {
            String ivS = prefs.getString("key_iv", null), encS = prefs.getString("key_enc", null);
            if (ivS == null || encS == null) return null;
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, keystoreKey(),
                new GCMParameterSpec(128, Base64.decode(ivS, Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(encS, Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }
    void deleteKey() {
        prefs.edit().remove("key_iv").remove("key_enc").apply();
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias("sawtak_key")) ks.deleteEntry("sawtak_key");
        } catch (Exception ignored) {}
    }
    String maskedKey() {
        String k = loadKey();
        if (k == null || k.length() < 4) return "مش محفوظ";
        return "••••••••" + k.substring(k.length() - 4);
    }

    // ---------- counter ----------
    int todayCount() {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        if (!today.equals(prefs.getString("count_date", ""))) return 0;
        return prefs.getInt("count", 0);
    }
    void bumpCount() {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        prefs.edit().putString("count_date", today).putInt("count", todayCount() + 1).apply();
    }

    // ---------- setup screen ----------
    void showSetup() {
        LinearLayout root = col();
        root.setPadding(dp(24), dp(48), dp(24), dp(24));
        TextView title = tv("أهلًا بيك في\nصوتك جاهز", 27, "#FFFFFF", true);
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        TextView sub = tv("3 خطوات بس وتبدأ تولّد صوت مصري من موبايلك", 14, "#9A9AA3", false);
        sub.setGravity(Gravity.CENTER);
        root.addView(sub, lpM(-1, -2, 12));

        String[][] steps = {
            {"1", "حط مفتاح Gemini", "المجاني بتاعك، بيتحفظ مشفر على موبايلك"},
            {"2", "اختبر المفتاح", "نتأكد إنه شغال قبل ما تبدأ"},
            {"3", "اختار صوتك وابدأ", "شريف، عمرو، مريم وغيرهم"}};
        for (int i = 0; i < steps.length; i++) {
            LinearLayout card = row();
            card.setBackground(i == 0 ? solid("#FFFFFF", 20) : glass(20, 20));
            card.setPadding(dp(16), dp(15), dp(16), dp(15));
            TextView num = tv(steps[i][0], 16, i == 0 ? "#FFFFFF" : "#FFFFFF", true);
            num.setGravity(Gravity.CENTER);
            num.setBackground(solid(i == 0 ? "#0A0A0C" : "#2A2D36", 99));
            card.addView(num, lp(dp(36), dp(36)));
            LinearLayout texts = col();
            texts.setPadding(dp(14), 0, 0, 0);
            texts.addView(tv(steps[i][1], 16, i == 0 ? "#0A0A0C" : "#FFFFFF", true));
            texts.addView(tv(steps[i][2], 12.5f, i == 0 ? "#666666" : "#9A9AA3", false));
            card.addView(texts);
            root.addView(card, lpM(-1, -2, i == 0 ? 34 : 10));
        }

        EditText keyInput = new EditText(this);
        keyInput.setHint("الصق المفتاح هنا…");
        keyInput.setHintTextColor(Color.parseColor("#777780"));
        keyInput.setTextColor(Color.WHITE);
        keyInput.setTextSize(15);
        keyInput.setSingleLine(true);
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyInput.setBackground(glass(26, 18));
        keyInput.setPadding(dp(16), dp(16), dp(16), dp(16));
        keyInput.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.addView(keyInput, lpM(-1, -2, 24));

        Button start = btn("اختبر المفتاح وابدأ", true);
        root.addView(start, lpM(-1, -2, 14));
        TextView help = tv("أجيب المفتاح منين؟ شوف الشرح بالخطوات ›", 14, "#E8E8EC", true);
        help.setGravity(Gravity.CENTER);
        help.setPadding(0, dp(18), 0, dp(8));
        help.setOnClickListener(v -> showHelp());
        root.addView(help);

        start.setOnClickListener(v -> {
            String k = keyInput.getText().toString().trim();
            if (k.length() < 10) { toast("الصق المفتاح الأول"); return; }
            start.setEnabled(false); start.setText("بنتأكد من المفتاح…");
            testKey(k, ok -> {
                start.setEnabled(true); start.setText("اختبر المفتاح وابدأ");
                if (ok) { saveKey(k); toast("المفتاح شغال، أهلًا بيك"); showMain(); }
            });
        });
        setContentView(scroll(root));
    }

    interface BoolCb { void run(boolean ok); }

    void testKey(String key, BoolCb cb) {
        new Thread(() -> {
            String err = null;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(BASE + "/models/" + MODEL).openConnection();
                c.setRequestProperty("x-goog-api-key", key);
                c.setConnectTimeout(20000); c.setReadTimeout(20000);
                int code = c.getResponseCode();
                if (code != 200) err = errorFor(code, readAll(c));
                c.disconnect();
            } catch (Exception e) { err = "النت قطع أو مش واصل. اتأكد من الاتصال وحاول تاني."; }
            final String fe = err;
            ui.post(() -> { if (fe != null) toast(fe); cb.run(fe == null); });
        }).start();
    }

    // ---------- main screen ----------
    EditText textInput;
    TextView counterLabel;

    void showMain() {
        stopPlayer();
        LinearLayout root = col();
        root.setPadding(dp(22), dp(26), dp(22), dp(24));

        LinearLayout top = row();
        TextView menu = tv("☰", 20, "#FFFFFF", true);
        menu.setGravity(Gravity.CENTER);
        menu.setBackground(glass(26, 99));
        menu.setOnClickListener(v -> showMenu());
        top.addView(menu, lp(dp(44), dp(44)));
        TextView name = tv("صوتك جاهز", 13, "#B8B8BF", true);
        name.setGravity(Gravity.CENTER);
        top.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        counterLabel = tv("ولّدت " + todayCount() + " النهارده", 11.5f, "#D8D8DE", false);
        counterLabel.setBackground(glass(26, 99));
        counterLabel.setPadding(dp(11), dp(7), dp(11), dp(7));
        top.addView(counterLabel);
        root.addView(top);

        TextView title = tv("اكتب كلامك،\nواسمعه بالمصري.", 28, "#FFFFFF", true);
        title.setGravity(Gravity.CENTER);
        root.addView(title, lpM(-1, -2, 40));

        FrameLayout box = new FrameLayout(this);
        box.setBackground(glass(26, 24));
        textInput = new EditText(this);
        textInput.setHint("دوس هنا واكتب النص…");
        textInput.setHintTextColor(Color.parseColor("#777780"));
        textInput.setTextColor(Color.WHITE);
        textInput.setTextSize(16.5f);
        textInput.setGravity(Gravity.TOP | Gravity.RIGHT);
        textInput.setBackgroundColor(Color.TRANSPARENT);
        textInput.setPadding(dp(18), dp(18), dp(18), dp(34));
        textInput.setMinLines(5);
        textInput.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        textInput.setText(draftText);
        box.addView(textInput, new FrameLayout.LayoutParams(-1, -2));
        TextView chars = tv("", 11.5f, "#8A8A93", false);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2);
        cp.gravity = Gravity.BOTTOM | Gravity.LEFT;
        cp.leftMargin = dp(16); cp.bottomMargin = dp(12);
        box.addView(chars, cp);
        Runnable updChars = () -> {
            int n = textInput.getText().length();
            int sec = Math.max(1, Math.round(n / 12f));
            chars.setText(n + " / " + MAX_CHARS + (n > 0 ? " · حوالي " + sec + " ثانية" : ""));
            chars.setTextColor(Color.parseColor(n > MAX_CHARS ? "#FF8A80" : "#8A8A93"));
        };
        textInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) {
                draftText = e.toString();
                prefs.edit().putString("draft", draftText).apply();
                updChars.run();
            }
        });
        updChars.run();
        root.addView(box, lpM(-1, -2, 30));

        LinearLayout chipRow = row();
        chipRow.setGravity(Gravity.CENTER);
        TextView chip = tv(VOICE_NAMES[voiceIdx] + " · " + MOODS[moodIdx] + "  ›", 14.5f, "#FFFFFF", true);
        chip.setBackground(glass(32, 99));
        chip.setPadding(dp(20), dp(12), dp(20), dp(12));
        chip.setOnClickListener(v -> showVoiceSheet());
        chipRow.addView(chip);
        root.addView(chipRow, lpM(-1, -2, 16));

        Button gen = btn(generating ? "بنولّد…" : "ولّد الصوت", true);
        gen.setEnabled(!generating);
        gen.setOnClickListener(v -> generate());
        root.addView(gen, lpM(-1, -2, 18));

        if (currentAudio != null && currentAudio.exists()) {
            root.addView(playerCard(), lpM(-1, -2, 20));
        } else {
            TextView hint = tv("المشغّل بيظهر هنا بعد التوليد", 11.5f, "#6F6F78", false);
            hint.setGravity(Gravity.CENTER);
            root.addView(hint, lpM(-1, -2, 18));
        }
        setContentView(scroll(root));
    }

    // ---------- voice / mood bottom sheet ----------
    void showVoiceSheet() {
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout root = col();
        root.setBackground(solid("#14161C", 24));
        root.setPadding(dp(22), dp(22), dp(22), dp(22));
        root.addView(tv("اختار الشخصية", 18, "#FFFFFF", true));
        root.addView(tv("دوس ▶ عشان تسمع الصوت. أول سماع لكل صوت بيستهلك توليدة واحدة، وبعدها السماع من المحفوظ مجانًا.",
            12, "#9A9AA3", false), lpM(-1, -2, 6));
        final AlertDialog[] dlg = new AlertDialog[1];
        sampleBtns.clear();
        for (int i = 0; i < VOICE_NAMES.length; i++) {
            final int idx = i;
            LinearLayout card = row();
            boolean sel = idx == voiceIdx;
            card.setBackground(sel ? solid("#FFFFFF", 16) : glass(18, 16));
            card.setPadding(dp(16), dp(14), dp(16), dp(14));
            TextView nm = tv(VOICE_NAMES[i], 15.5f, sel ? "#0A0A0C" : "#FFFFFF", true);
            card.addView(nm, new LinearLayout.LayoutParams(0, -2, 1));
            card.addView(tv(VOICE_DESC[i], 12.5f, sel ? "#555555" : "#9A9AA3", false));
            TextView listen = tv(samplePlayingIdx == idx ? "⏸" : "▶", 14,
                sel ? "#FFFFFF" : "#FFFFFF", true);
            listen.setGravity(Gravity.CENTER);
            listen.setBackground(solid(sel ? "#0A0A0C" : "#2A2D36", 99));
            LinearLayout.LayoutParams lbp = lp(dp(40), dp(40));
            lbp.rightMargin = dp(12);
            listen.setOnClickListener(v -> playSample(idx));
            sampleBtns.put(idx, listen);
            card.addView(listen, lbp);
            card.setOnClickListener(v -> {
                stopSample();
                voiceIdx = idx; prefs.edit().putInt("voice", idx).apply();
                dlg[0].dismiss(); showMain();
            });
            root.addView(card, lpM(-1, -2, 10));
        }
        root.addView(tv("المود", 18, "#FFFFFF", true), lpM(-1, -2, 22));
        LinearLayout chips = row();
        chips.setGravity(Gravity.RIGHT);
        LinearLayout chips2 = row();
        chips2.setGravity(Gravity.RIGHT);
        for (int i = 0; i < MOODS.length; i++) {
            final int idx = i;
            boolean sel = idx == moodIdx;
            TextView c = tv(MOODS[i], 13.5f, sel ? "#0A0A0C" : "#FFFFFF", sel);
            c.setBackground(sel ? solid("#FFFFFF", 99) : glass(24, 99));
            c.setPadding(dp(16), dp(9), dp(16), dp(9));
            LinearLayout.LayoutParams p = lp(-2, -2);
            p.leftMargin = dp(8); p.topMargin = dp(10);
            c.setOnClickListener(v -> {
                stopSample();
                moodIdx = idx; prefs.edit().putInt("mood", idx).apply();
                dlg[0].dismiss(); showMain();
            });
            (i < 4 ? chips : chips2).addView(c, p);
        }
        root.addView(chips);
        root.addView(chips2);
        b.setView(scroll(root));
        dlg[0] = b.create();
        dlg[0].setOnDismissListener(d -> stopSample());
        dlg[0].show();
    }

    // ---------- voice samples (generated once, then cached) ----------
    File sampleFile(int idx) {
        File dir = new File(getFilesDir(), "samples");
        if (!dir.exists()) dir.mkdirs();
        File mp3 = new File(dir, "sample-" + VOICE_IDS[idx] + ".mp3");
        if (mp3.exists() && mp3.length() > 0) return mp3;
        File wav = new File(dir, "sample-" + VOICE_IDS[idx] + ".wav");
        if (wav.exists() && wav.length() > 0) return wav;
        return null;
    }
    void refreshSampleBtns() {
        for (java.util.Map.Entry<Integer, TextView> e : sampleBtns.entrySet())
            e.getValue().setText(samplePlayingIdx == e.getKey() ? "⏸" : "▶");
    }
    void stopSample() {
        if (samplePlayer != null) {
            try { samplePlayer.stop(); } catch (Exception ignored) {}
            samplePlayer.release(); samplePlayer = null;
        }
        samplePlayingIdx = -1;
        refreshSampleBtns();
    }
    void playSampleFile(int idx, File f) {
        stopSample(); stopPlayer();
        try {
            samplePlayer = new MediaPlayer();
            samplePlayer.setDataSource(f.getAbsolutePath());
            samplePlayer.prepare();
            samplePlayer.setOnCompletionListener(mp -> stopSample());
            samplePlayer.start();
            samplePlayingIdx = idx;
            refreshSampleBtns();
        } catch (Exception e) { toast("معرفناش نشغّل العينة"); stopSample(); }
    }
    void playSample(int idx) {
        if (samplePlayingIdx == idx) { stopSample(); return; }
        File cached = sampleFile(idx);
        if (cached != null) { playSampleFile(idx, cached); return; }
        if (sampleGenerating) { toast("استنى، بنجهز عينة دلوقتي"); return; }
        String key = loadKey();
        if (key == null) { toast("حط مفتاحك الأول"); return; }
        sampleGenerating = true;
        TextView btnT = sampleBtns.get(idx);
        if (btnT != null) btnT.setText("…");
        new Thread(() -> {
            String err = null;
            File saved = null;
            try {
                byte[] audio = requestTts(key, SAMPLE_TEXT[idx], idx, SAMPLE_MOOD[idx]);
                saved = saveCompressed(new File(getFilesDir(), "samples"),
                    "sample-" + VOICE_IDS[idx], audio);
            } catch (TtsException e) { err = e.getMessage(); }
              catch (Exception e) { err = "معرفناش نجهز العينة. حاول تاني."; }
            final String fe = err;
            final File fs = saved;
            ui.post(() -> {
                sampleGenerating = false;
                refreshSampleBtns();
                if (fe != null) { toast(fe); return; }
                bumpCount();
                if (counterLabel != null)
                    counterLabel.setText("ولّدت " + todayCount() + " النهارده");
                playSampleFile(idx, fs);
            });
        }).start();
    }

    // ---------- menu ----------
    void showMenu() {
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout root = col();
        root.setBackground(solid("#14161C", 24));
        root.setPadding(dp(22), dp(22), dp(22), dp(22));
        root.addView(tv("القائمة", 19, "#FFFFFF", true));
        final AlertDialog[] dlg = new AlertDialog[1];
        String[][] items = {
            {"آخر شغلك", "آخر 30 نص بصوتهم"},
            {"مفتاح Gemini", maskedKey()},
            {"المساعدة", "شرح جلب المفتاح خطوة خطوة"},
            {"الخصوصية", "إيه بيتبعت وإيه بيتحفظ على جهازك"},
            {"عن التطبيق", "صوتك جاهز · إصدار 1.0"}};
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            LinearLayout card = col();
            card.setBackground(glass(18, 18));
            card.setPadding(dp(17), dp(15), dp(17), dp(15));
            card.addView(tv(items[i][0], 16, "#FFFFFF", true));
            card.addView(tv(items[i][1], 12.5f, "#9A9AA3", false));
            card.setOnClickListener(v -> {
                dlg[0].dismiss();
                if (idx == 0) showHistory();
                else if (idx == 1) showKeyScreen();
                else if (idx == 2) showHelp();
                else if (idx == 3) showPrivacy();
                else showAbout();
            });
            root.addView(card, lpM(-1, -2, 12));
        }
        b.setView(root);
        dlg[0] = b.create();
        dlg[0].show();
    }

    LinearLayout screenHeader(String title, String sub, Runnable back) {
        LinearLayout h = row();
        TextView x = tv("✕", 16, "#FFFFFF", true);
        x.setGravity(Gravity.CENTER);
        x.setBackground(glass(26, 99));
        x.setOnClickListener(v -> back.run());
        LinearLayout texts = col();
        texts.addView(tv(title, 21, "#FFFFFF", true));
        if (sub != null) texts.addView(tv(sub, 12.5f, "#9A9AA3", false));
        h.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        h.addView(x, lp(dp(40), dp(40)));
        return h;
    }

    // ---------- generation ----------
    String readAll(HttpURLConnection c) {
        try {
            InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return "";
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            return sb.toString();
        } catch (Exception e) { return ""; }
    }
    String errorFor(int code, String body) {
        String low = body == null ? "" : body.toLowerCase(Locale.US);
        if (code == 400 && (low.contains("api key") || low.contains("api_key")))
            return "المفتاح غلط. راجعه من القائمة وحاول تاني.";
        if (code == 401 || code == 403)
            return "المفتاح غلط أو مش مفعّل. راجعه من القائمة وحاول تاني.";
        if (code == 429) {
            if (low.contains("per minute") || low.contains("rate"))
                return "استنى دقيقة وحاول تاني، الطلبات ورا بعض بسرعة.";
            return "حصة مفتاحك خلصت النهارده. جرّب بكره، أو راجع مفتاحك من القائمة.";
        }
        if (code >= 500) return "الخدمة مشغولة دلوقتي. استنى شوية وحاول تاني.";
        return "حصلت مشكلة في التوليد (كود " + code + "). حاول تاني.";
    }

    void generate() {
        String text = textInput.getText().toString().trim();
        if (text.isEmpty()) { toast("اكتب النص الأول"); return; }
        if (text.length() > MAX_CHARS) { toast("النص أطول من " + MAX_CHARS + " حرف، قصّره شوية"); return; }
        String key = loadKey();
        if (key == null) { showSetup(); return; }
        generating = true; cancelGen = false;
        showMain();

        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout root = col();
        root.setBackground(solid("#14161C", 24));
        root.setPadding(dp(26), dp(26), dp(26), dp(26));
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        ProgressBar pb = new ProgressBar(this);
        root.addView(pb);
        TextView msg = tv("بنولّد الصوت…", 16, "#FFFFFF", true);
        msg.setGravity(Gravity.CENTER);
        root.addView(msg, lpM(-1, -2, 16));
        TextView elapsed = tv("0 ثانية", 12.5f, "#9A9AA3", false);
        elapsed.setGravity(Gravity.CENTER);
        root.addView(elapsed, lpM(-1, -2, 6));
        Button cancel = btn("إلغاء", false);
        root.addView(cancel, lpM(-1, -2, 18));
        b.setView(root); b.setCancelable(false);
        AlertDialog dlg = b.create();
        dlg.show();
        long t0 = System.currentTimeMillis();
        Runnable tick = new Runnable() {
            public void run() {
                if (!generating) return;
                elapsed.setText(((System.currentTimeMillis() - t0) / 1000) + " ثانية");
                ui.postDelayed(this, 1000);
            }
        };
        ui.post(tick);
        cancel.setOnClickListener(v -> {
            cancelGen = true;
            HttpURLConnection c = activeConn;
            if (c != null) c.disconnect();
        });

        final int vIdx = voiceIdx, mIdx = moodIdx;
        new Thread(() -> {
            String err = null;
            File saved = null;
            try {
                byte[] audio = requestTts(key, text, vIdx, mIdx);
                if (cancelGen) err = "اتلغى التوليد.";
                else {
                    try { saved = saveHistory(text, vIdx, mIdx, audio); }
                    catch (Exception e) { err = "الصوت اتولد بس معرفناش نحفظه على الجهاز"; }
                }
            } catch (TtsException e) {
                err = cancelGen ? "اتلغى التوليد." : e.getMessage();
            } catch (Exception e) {
                err = cancelGen ? "اتلغى التوليد."
                    : "النت قطع أو مش واصل. اتأكد من الاتصال وحاول تاني.";
            }
            final String fe = err;
            final File fs = saved;
            ui.post(() -> {
                generating = false; activeConn = null;
                dlg.dismiss();
                if (fe != null) { toast(fe); showMain(); return; }
                bumpCount();
                currentAudio = fs;
                currentLabel = VOICE_NAMES[vIdx] + " · " + MOODS[mIdx];
                showMain();
                playFile(fs);
            });
        }).start();
    }

    static class TtsException extends Exception {
        TtsException(String m) { super(m); }
    }

    /** One Gemini TTS request. Throws TtsException with an Arabic user message. */
    byte[] requestTts(String key, String text, int vIdx, int mIdx) throws Exception {
        JSONObject style = new JSONObject()
            .put("type", "speech_metadata")
            .put("style", MOOD_STYLE[mIdx] + ". Speak the text exactly as written, in Egyptian Arabic.");
        JSONObject content = new JSONObject()
            .put("type", "text").put("text", text)
            .put("annotations", new JSONArray().put(style));
        JSONObject input = new JSONObject()
            .put("type", "user_input")
            .put("content", new JSONArray().put(content));
        JSONObject body = new JSONObject()
            .put("model", MODEL)
            .put("input", new JSONArray().put(input))
            .put("response_format", new JSONObject().put("type", "audio"))
            .put("generation_config", new JSONObject().put("speech_config",
                new JSONArray().put(new JSONObject().put("voice", VOICE_IDS[vIdx]))))
            .put("store", false);
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + "/interactions").openConnection();
        activeConn = c;
        try {
            c.setRequestMethod("POST");
            c.setRequestProperty("x-goog-api-key", key);
            c.setRequestProperty("Content-Type", "application/json");
            c.setConnectTimeout(30000); c.setReadTimeout(300000);
            c.setDoOutput(true);
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
            String resp = readAll(c);
            if (code != 200) throw new TtsException(errorFor(code, resp));
            String data = findAudioData(new JSONObject(resp));
            if (data == null) throw new TtsException("الخدمة ردت من غير صوت. حاول تاني.");
            return Base64.decode(data, Base64.DEFAULT);
        } catch (TtsException e) {
            throw e;
        } catch (Exception e) {
            throw new TtsException("النت قطع أو مش واصل. اتأكد من الاتصال وحاول تاني.");
        } finally {
            c.disconnect();
        }
    }

    String findAudioData(JSONObject j) {
        try {
            JSONArray steps = j.optJSONArray("steps");
            if (steps != null) {
                for (int i = steps.length() - 1; i >= 0; i--) {
                    JSONArray content = steps.getJSONObject(i).optJSONArray("content");
                    if (content == null) continue;
                    for (int k = content.length() - 1; k >= 0; k--) {
                        JSONObject item = content.getJSONObject(k);
                        String data = item.optString("data", "");
                        if (!data.isEmpty()) return data;
                    }
                }
            }
            JSONObject out = j.optJSONObject("output_audio");
            if (out != null && !out.optString("data", "").isEmpty()) return out.getString("data");
        } catch (Exception ignored) {}
        return null;
    }

    // ---------- player ----------
    View playerCard() {
        LinearLayout card = col();
        card.setBackground(glass(20, 26));
        card.setPadding(dp(18), dp(17), dp(18), dp(15));
        LinearLayout head = row();
        LinearLayout texts = col();
        texts.addView(tv("آخر صوت اتولد", 14.5f, "#FFFFFF", true));
        texts.addView(tv(currentLabel, 12, "#9A9AA3", false));
        head.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        TextView speedBtn = smallBtn(speedLabel());
        speedBtn.setOnClickListener(v -> {
            speed = speed == 1f ? 1.25f : speed == 1.25f ? 1.5f : speed == 1.5f ? 0.75f : 1f;
            speedBtn.setText(speedLabel());
            applySpeed();
        });
        head.addView(speedBtn);
        TextView dl = smallBtn("نزّل");
        dl.setOnClickListener(v -> download(currentAudio));
        LinearLayout.LayoutParams dlp = lp(-2, -2); dlp.rightMargin = dp(7);
        head.addView(dl, dlp);
        TextView sh = smallBtn("شارك");
        sh.setOnClickListener(v -> share(currentAudio));
        LinearLayout.LayoutParams shp = lp(-2, -2); shp.rightMargin = dp(7);
        head.addView(sh, shp);
        card.addView(head);

        seek = new SeekBar(this);
        seek.setMax(1000);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser && player != null) {
                    try { player.seekTo((int) (player.getDuration() * p / 1000f)); } catch (Exception ignored) {}
                }
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });
        card.addView(seek, lpM(-1, -2, 14));
        timeLabel = tv("0:00 / 0:00", 11.5f, "#9A9AA3", false);
        timeLabel.setGravity(Gravity.CENTER);
        card.addView(timeLabel);

        LinearLayout controls = row();
        controls.setGravity(Gravity.CENTER);
        TextView back = tv("⏮\n10 ثواني", 13, "#FFFFFF", true);
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> jump(-10000));
        controls.addView(back);
        playBtn = tv("▶", 22, "#0A0A0C", true);
        playBtn.setGravity(Gravity.CENTER);
        playBtn.setBackground(solid("#FFFFFF", 99));
        LinearLayout.LayoutParams pp = lp(dp(62), dp(62));
        pp.leftMargin = dp(26); pp.rightMargin = dp(26);
        playBtn.setOnClickListener(v -> togglePlay());
        controls.addView(playBtn, pp);
        TextView fwd = tv("⏭\n10 ثواني", 13, "#FFFFFF", true);
        fwd.setGravity(Gravity.CENTER);
        fwd.setOnClickListener(v -> jump(10000));
        controls.addView(fwd);
        card.addView(controls, lpM(-1, -2, 8));
        TextView hint = tv("اسحب الشريط عشان تقدّم وتأخّر", 11, "#6F6F78", false);
        hint.setGravity(Gravity.CENTER);
        card.addView(hint, lpM(-1, -2, 8));
        return card;
    }
    TextView smallBtn(String s) {
        TextView t = tv(s, 12, "#FFFFFF", true);
        t.setBackground(glass(30, 99));
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        return t;
    }
    String speedLabel() { return speed == 1f ? "1x" : speed + "x"; }
    String fmtTime(int ms) {
        int s = Math.max(0, ms / 1000);
        return (s / 60) + ":" + String.format(Locale.US, "%02d", s % 60);
    }
    void playFile(File f) {
        stopPlayer();
        try {
            player = new MediaPlayer();
            player.setDataSource(f.getAbsolutePath());
            player.prepare();
            applySpeed();
            player.setOnCompletionListener(mp -> { if (playBtn != null) playBtn.setText("▶"); });
            player.start();
            if (playBtn != null) playBtn.setText("⏸");
            tickPlayer();
        } catch (Exception e) { toast("معرفناش نشغّل الصوت"); }
    }
    void tickPlayer() {
        ui.postDelayed(() -> {
            if (player == null || seek == null) return;
            try {
                int dur = player.getDuration(), pos = player.getCurrentPosition();
                if (dur > 0) seek.setProgress((int) (pos * 1000L / dur));
                if (timeLabel != null) timeLabel.setText(fmtTime(pos) + " / " + fmtTime(dur));
            } catch (Exception ignored) {}
            if (player != null) tickPlayer();
        }, 400);
    }
    void togglePlay() {
        if (player == null) { if (currentAudio != null) playFile(currentAudio); return; }
        try {
            if (player.isPlaying()) { player.pause(); playBtn.setText("▶"); }
            else { player.start(); playBtn.setText("⏸"); }
        } catch (Exception ignored) {}
    }
    void jump(int delta) {
        if (player == null) return;
        try {
            int target = Math.max(0, Math.min(player.getDuration(), player.getCurrentPosition() + delta));
            player.seekTo(target);
        } catch (Exception ignored) {}
    }
    void applySpeed() {
        if (player == null || Build.VERSION.SDK_INT < 23) return;
        try {
            boolean playing = player.isPlaying();
            player.setPlaybackParams(new PlaybackParams().setSpeed(speed));
            if (!playing) player.pause();
        } catch (Exception ignored) {}
    }
    void stopPlayer() {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            player.release(); player = null;
        }
    }

    void download(File f) {
        if (f == null || !f.exists()) return;
        try {
            boolean isMp3 = f.getName().endsWith(".mp3");
            String name = "sawtak-" + System.currentTimeMillis() + (isMp3 ? ".mp3" : ".wav");
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(MediaStore.Downloads.MIME_TYPE, isMp3 ? "audio/mpeg" : "audio/wav");
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                try (OutputStream os = getContentResolver().openOutputStream(uri);
                     InputStream in = new FileInputStream(f)) {
                    byte[] buf = new byte[8192]; int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                }
                toast("اتحفظ في التنزيلات: " + name);
            } else {
                File out = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), name);
                try (OutputStream os = new FileOutputStream(out);
                     InputStream in = new FileInputStream(f)) {
                    byte[] buf = new byte[8192]; int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                }
                toast("اتحفظ: " + out.getAbsolutePath());
            }
        } catch (Exception e) { toast("معرفناش ننزّل الملف"); }
    }
    void share(File f) {
        if (f == null || !f.exists()) return;
        Uri uri = Uri.parse("content://com.sawtak.gahez.share/" + f.getName());
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(f.getName().endsWith(".mp3") ? "audio/mpeg" : "audio/wav");
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, "شارك الصوت"));
    }

    // ---------- history ----------
    File historyDir() {
        File d = new File(getFilesDir(), "history");
        if (!d.exists()) d.mkdirs();
        return d;
    }
    JSONArray loadHistory() {
        try { return new JSONArray(prefs.getString("history", "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }
    void storeHistory(JSONArray a) { prefs.edit().putString("history", a.toString()).apply(); }

    /** Compresses to real MP3; falls back to WAV so audio is never lost. */
    File saveCompressed(File dir, String baseName, byte[] audio) throws Exception {
        if (!dir.exists()) dir.mkdirs();
        File mp3 = new File(dir, baseName + ".mp3");
        try {
            AudioCompressor.wavToMp3(audio, mp3);
            return mp3;
        } catch (Exception e) {
            try { mp3.delete(); } catch (Exception ignored) {}
            File wav = new File(dir, baseName + ".wav");
            try (FileOutputStream os = new FileOutputStream(wav)) { os.write(audio); }
            return wav;
        }
    }

    File saveHistory(String text, int vIdx, int mIdx, byte[] audio) throws Exception {
        File f = saveCompressed(historyDir(), "voice-" + System.currentTimeMillis(), audio);
        long durMs = 0;
        try {
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            r.setDataSource(f.getAbsolutePath());
            durMs = Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            r.release();
        } catch (Exception ignored) {}
        JSONObject item = new JSONObject()
            .put("file", f.getName()).put("text", text)
            .put("voice", vIdx).put("mood", mIdx)
            .put("dur", durMs).put("ts", System.currentTimeMillis());
        JSONArray old = loadHistory();
        JSONArray a = new JSONArray();
        a.put(item);
        long total = f.length();
        for (int i = 0; i < old.length(); i++) {
            JSONObject o = old.getJSONObject(i);
            File of = new File(historyDir(), o.optString("file"));
            long len = of.exists() ? of.length() : 0;
            if (a.length() < 30 && total + len <= HISTORY_CAP_BYTES) {
                a.put(o);
                total += len;
            } else {
                try { of.delete(); } catch (Exception ignored) {}
            }
        }
        storeHistory(a);
        return f;
    }

    JSONObject pendingDelete;
    int pendingDeleteIdx = -1;

    void showHistory() {
        stopPlayer();
        LinearLayout root = col();
        root.setPadding(dp(22), dp(26), dp(22), dp(24));
        root.addView(screenHeader("آخر شغلك", "آخر 30 نص، محفوظة على موبايلك", this::showMain));
        JSONArray a = loadHistory();
        if (a.length() == 0) {
            TextView empty = tv("لسه مفيش شغل محفوظ.\nولّد أول صوت وهيظهر هنا.", 15, "#9A9AA3", false);
            empty.setGravity(Gravity.CENTER);
            root.addView(empty, lpM(-1, -2, 60));
        }
        for (int i = 0; i < a.length(); i++) {
            final int idx = i;
            JSONObject item;
            try { item = a.getJSONObject(i); } catch (Exception e) { continue; }
            final JSONObject it = item;
            File f = new File(historyDir(), item.optString("file"));
            LinearLayout card = col();
            card.setBackground(i == 0 ? solid("#FFFFFF", 22) : glass(20, 22));
            card.setPadding(dp(16), dp(15), dp(16), dp(15));
            LinearLayout head = row();
            TextView play = tv("▶", 15, i == 0 ? "#FFFFFF" : "#FFFFFF", true);
            play.setGravity(Gravity.CENTER);
            play.setBackground(solid(i == 0 ? "#0A0A0C" : "#2A2D36", 99));
            play.setOnClickListener(v -> {
                currentAudio = f;
                currentLabel = VOICE_NAMES[it.optInt("voice")] + " · " + MOODS[it.optInt("mood")];
                draftText = it.optString("text");
                voiceIdx = it.optInt("voice"); moodIdx = it.optInt("mood");
                showMain(); playFile(f);
            });
            head.addView(play, lp(dp(44), dp(44)));
            LinearLayout texts = col();
            texts.setPadding(dp(12), 0, 0, 0);
            String t = item.optString("text");
            if (t.length() > 90) t = t.substring(0, 90) + "…";
            texts.addView(tv(t, 14.5f, i == 0 ? "#0A0A0C" : "#FFFFFF", true));
            String when = new SimpleDateFormat("d/M/yyyy HH:mm", Locale.US)
                .format(new Date(item.optLong("ts")));
            texts.addView(tv(VOICE_NAMES[item.optInt("voice")] + " · " + MOODS[item.optInt("mood")]
                + " · " + fmtTime((int) item.optLong("dur")) + " · " + when,
                12, i == 0 ? "#666666" : "#9A9AA3", false));
            head.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
            card.addView(head);
            LinearLayout actions = row();
            actions.setGravity(Gravity.RIGHT);
            String[] labels = {"استخدم النص", "نزّل", "شارك", "امسح"};
            for (int k = 0; k < labels.length; k++) {
                final int action = k;
                TextView btnT = tv(labels[k], 12.5f,
                    i == 0 && k == 0 ? "#FFFFFF" : i == 0 ? "#0A0A0C" : "#FFFFFF", k == 0);
                btnT.setBackground(i == 0 && k == 0 ? solid("#0A0A0C", 99)
                    : i == 0 ? glass(0, 99) : glass(26, 99));
                if (i == 0 && k > 0) btnT.setBackground(solid("#EDEDF0", 99));
                btnT.setPadding(dp(14), dp(9), dp(14), dp(9));
                LinearLayout.LayoutParams p = lp(-2, -2);
                p.leftMargin = dp(7);
                btnT.setOnClickListener(v -> {
                    if (action == 0) {
                        draftText = it.optString("text");
                        voiceIdx = it.optInt("voice"); moodIdx = it.optInt("mood");
                        prefs.edit().putInt("voice", voiceIdx).putInt("mood", moodIdx)
                            .putString("draft", draftText).apply();
                        currentAudio = f;
                        currentLabel = VOICE_NAMES[voiceIdx] + " · " + MOODS[moodIdx];
                        showMain();
                    } else if (action == 1) download(f);
                    else if (action == 2) share(f);
                    else deleteHistoryItem(idx);
                });
                actions.addView(btnT, p);
            }
            card.addView(actions, lpM(-1, -2, 13));
            root.addView(card, lpM(-1, -2, 12));
        }
        if (pendingDelete != null) {
            LinearLayout bar = row();
            bar.setBackground(solid("#FFFFFF", 18));
            bar.setPadding(dp(16), dp(13), dp(16), dp(13));
            bar.addView(tv("اتمسح من آخر شغلك", 13.5f, "#0A0A0C", true),
                new LinearLayout.LayoutParams(0, -2, 1));
            TextView undo = tv("تراجع", 14, "#0A0A0C", true);
            undo.setOnClickListener(v -> {
                try {
                    JSONArray cur = loadHistory();
                    JSONArray restored = new JSONArray();
                    for (int i = 0; i < cur.length(); i++) {
                        if (i == pendingDeleteIdx) restored.put(pendingDelete);
                        restored.put(cur.get(i));
                    }
                    if (pendingDeleteIdx >= cur.length()) restored.put(pendingDelete);
                    storeHistory(restored);
                } catch (Exception ignored) {}
                pendingDelete = null; pendingDeleteIdx = -1;
                showHistory();
            });
            bar.addView(undo);
            root.addView(bar, lpM(-1, -2, 16));
        }
        setContentView(scroll(root));
    }

    void deleteHistoryItem(int idx) {
        try {
            JSONArray a = loadHistory();
            pendingDelete = a.getJSONObject(idx);
            pendingDeleteIdx = idx;
            JSONArray kept = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (i != idx) kept.put(a.get(i));
            storeHistory(kept);
            final JSONObject victim = pendingDelete;
            ui.postDelayed(() -> {
                if (pendingDelete == victim) {
                    new File(historyDir(), victim.optString("file")).delete();
                    pendingDelete = null; pendingDeleteIdx = -1;
                }
            }, 6000);
        } catch (Exception ignored) {}
        showHistory();
    }

    // ---------- key screen / help / about ----------
    void showKeyScreen() {
        LinearLayout root = col();
        root.setPadding(dp(22), dp(26), dp(22), dp(24));
        root.addView(screenHeader("مفتاح Gemini", "بيتحفظ مشفر على موبايلك بس", this::showMain));
        LinearLayout card = col();
        card.setBackground(glass(20, 22));
        card.setPadding(dp(18), dp(17), dp(18), dp(17));
        card.addView(tv("المفتاح الحالي", 13, "#9A9AA3", false));
        TextView masked = tv(maskedKey(), 17, "#FFFFFF", true);
        masked.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        card.addView(masked, lpM(-1, -2, 6));
        root.addView(card, lpM(-1, -2, 24));

        EditText input = new EditText(this);
        input.setHint("الصق مفتاح جديد…");
        input.setHintTextColor(Color.parseColor("#777780"));
        input.setTextColor(Color.WHITE);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setBackground(glass(26, 18));
        input.setPadding(dp(16), dp(16), dp(16), dp(16));
        input.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.addView(input, lpM(-1, -2, 18));

        Button change = btn("اختبر وغيّر المفتاح", true);
        change.setOnClickListener(v -> {
            String k = input.getText().toString().trim();
            if (k.length() < 10) { toast("الصق المفتاح الجديد الأول"); return; }
            change.setEnabled(false); change.setText("بنتأكد…");
            testKey(k, ok -> {
                change.setEnabled(true); change.setText("اختبر وغيّر المفتاح");
                if (ok) { saveKey(k); toast("اتغير المفتاح"); showKeyScreen(); }
            });
        });
        root.addView(change, lpM(-1, -2, 14));

        Button test = btn("اختبر المفتاح الحالي", false);
        test.setOnClickListener(v -> {
            String k = loadKey();
            if (k == null) { toast("مفيش مفتاح محفوظ"); return; }
            test.setEnabled(false);
            testKey(k, ok -> { test.setEnabled(true); if (ok) toast("المفتاح شغال"); });
        });
        root.addView(test, lpM(-1, -2, 10));

        Button del = btn("امسح المفتاح", false);
        del.setTextColor(Color.parseColor("#FF8A80"));
        del.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setTitle("تمسح المفتاح؟")
            .setMessage("هتحتاج تحطه تاني عشان تولّد صوت.")
            .setPositiveButton("امسح", (d, w) -> { deleteKey(); showSetup(); })
            .setNegativeButton("لأ", null).show());
        root.addView(del, lpM(-1, -2, 10));
        setContentView(scroll(root));
    }

    void showHelp() {
        LinearLayout root = col();
        root.setPadding(dp(22), dp(26), dp(22), dp(24));
        root.addView(screenHeader("المساعدة", "إزاي تجيب مفتاح Gemini المجاني",
            () -> { if (loadKey() == null) showSetup(); else showMain(); }));
        String[] lines = {
            "1. افتح موقع Google AI Studio من المتصفح وسجّل بحساب جوجل بتاعك.",
            "2. دوس على Get API key وبعدين Create API key.",
            "3. انسخ المفتاح اللي هيظهر لك.",
            "4. ارجع هنا والصقه في خانة المفتاح ودوس «اختبر المفتاح وابدأ».",
            "المفتاح مجاني، وبيتحفظ مشفر على موبايلك بس، ومش بيتبعت لأي حد غير جوجل وقت التوليد.",
            "الحصة المجانية ليها حد يومي من جوجل. التوليدة الواحدة ممكن تكون نص كامل طويل، فاستغلها في نصوص كاملة مش جمل قصيرة.",
            "لو ظهرت رسالة «حصة مفتاحك خلصت» استنى لليوم اللي بعده. ولو «استنى دقيقة» يبقى الطلبات ورا بعض بسرعة."};
        for (String line : lines) {
            TextView t = tv(line, 15, "#E8E8EC", false);
            t.setLineSpacing(dp(4), 1.15f);
            LinearLayout card = col();
            card.setBackground(glass(18, 18));
            card.setPadding(dp(17), dp(15), dp(17), dp(15));
            card.addView(t);
            root.addView(card, lpM(-1, -2, 12));
        }
        Button open = btn("افتح Google AI Studio", true);
        open.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://aistudio.google.com/apikey")));
            } catch (Exception e) { toast("معرفناش نفتح المتصفح"); }
        });
        root.addView(open, lpM(-1, -2, 20));
        setContentView(scroll(root));
    }

    void showPrivacy() {
        LinearLayout root = col();
        root.setPadding(dp(22), dp(26), dp(22), dp(24));
        root.addView(screenHeader("الخصوصية", "إيه بيتبعت وإيه بيتحفظ على جهازك",
            () -> { if (loadKey() == null) showSetup(); else showMain(); }));
        String[] lines = {
            "وقت توليد الصوت، النص اللي كتبته ومفتاح Gemini بتاعك بيتبعتوا مباشرة من موبايلك إلى Google عشان الخدمة تولّد الصوت. التطبيق مالوش خادم خاص، ومفيش نسخة من النص أو المفتاح بتروح لأي جهة تانية.",
            "مفتاح Gemini بيتحفظ على موبايلك مشفرًا بمفتاح من Android Keystore، ومش بيظهر كامل في أي مكان. تقدر تغيّره أو تمسحه أي وقت من القائمة ← مفتاح Gemini، والمسح بيشيله من الجهاز فعليًا.",
            "آخر 30 نص وصوت محفوظين على جهازك بس، وتقدر تمسح أي عنصر من «آخر شغلك». مفيش حسابات ولا تتبع ولا إعلانات داخل التطبيق.",
            "حصة Gemini وتكلفتها تخص حسابك أنت عند Google: التوليد بيتحسب من حصة مفتاحك، ولو فعّلت فوترة على حسابك فالتكلفة عليك. التطبيق نفسه مش بياخد أي مبلغ عن التوليد.",
            "استخدام خدمة Gemini خاضع لشروط وسياسة خصوصية Google. لو مسحت التطبيق، المفتاح المحفوظ وآخر شغلك بيتمسحوا معاه من الجهاز."};
        for (String line : lines) {
            TextView t = tv(line, 15, "#E8E8EC", false);
            t.setLineSpacing(dp(4), 1.15f);
            LinearLayout card = col();
            card.setBackground(glass(18, 18));
            card.setPadding(dp(17), dp(15), dp(17), dp(15));
            card.addView(t);
            root.addView(card, lpM(-1, -2, 12));
        }
        setContentView(scroll(root));
    }

    void showAbout() {
        LinearLayout root = col();
        root.setPadding(dp(22), dp(26), dp(22), dp(24));
        root.addView(screenHeader("عن التطبيق", null, this::showMain));
        TextView t = tv("صوتك جاهز\n\nحوّل كلامك لصوت مصري طبيعي من موبايلك.\n\nإصدار 1.0\nالموديل: " + MODEL
            + "\n\nآخر شغلك ومفتاحك محفوظين على جهازك بس.", 15.5f, "#E8E8EC", false);
        t.setLineSpacing(dp(5), 1.2f);
        root.addView(t, lpM(-1, -2, 28));
        setContentView(scroll(root));
    }
}

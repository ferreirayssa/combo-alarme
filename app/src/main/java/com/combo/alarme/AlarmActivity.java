package com.combo.alarme;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** Tela cheia do alarme: hora, "Combo Bom diaa!!", nome, desligar e adiar. */
public class AlarmActivity extends Activity {
    static final int[] SNZ = {1, 3, 5, 10, 15, 20, 30};

    private TextView tLabel, tTime, tDate, tGreet, tName, tSnz, tLeft;
    private LinearLayout snzBox, root;
    private int mins = 5;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable clock = new Runnable() {
        @Override public void run() { updClock(); h.postDelayed(this, 1000); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        if (AlarmService.inst == null) { finish(); return; }
        AlarmService.act = this;
        buildUi();
        refresh();
        h.post(clock);
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private TextView text(float sp, boolean bold, float alpha) {
        TextView t = new TextView(this);
        t.setTextColor(Color.WHITE);
        // Textos grandes em dp (não crescem com a fonte do sistema e não estouram a tela)
        t.setTextSize(sp >= 30 ? TypedValue.COMPLEX_UNIT_DIP : TypedValue.COMPLEX_UNIT_SP, sp);
        t.setGravity(Gravity.CENTER);
        t.setAlpha(alpha);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private View space(float weight) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, 0, weight));
        return v;
    }

    /** Cor dos botões escolhida em Aparência (e a cor do texto que contrasta com ela). */
    private int accent = 0xFFC89EF0, accentInk = 0xFF1E1229;

    private void loadAccent() {
        try { accent = Color.parseColor(AlarmStore.data(this).optString("accent", "#c89ef0")); }
        catch (Exception ignored) { }
        double l = lum(Color.red(accent)) * .2126 + lum(Color.green(accent)) * .7152 + lum(Color.blue(accent)) * .0722;
        accentInk = l > .2
                ? Color.rgb((int) (Color.red(accent) * .16), (int) (Color.green(accent) * .16), (int) (Color.blue(accent) * .16))
                : Color.WHITE;
    }

    private static double lum(int v) {
        double c = v / 255.0;
        return c <= .03928 ? c / 12.92 : Math.pow((c + .055) / 1.055, 2.4);
    }

    private void buildUi() {
        loadAccent();
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(24), dp(64), dp(24), dp(40));

        tLabel = text(18, false, 0.95f);
        int wDp = (int) (getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density);
        int hDp = (int) (getResources().getDisplayMetrics().heightPixels / getResources().getDisplayMetrics().density);
        boolean small = wDp < 360 || hDp < 640;
        if (small) root.setPadding(dp(18), dp(36), dp(18), dp(24));
        tTime = text(Math.min(96, wDp * 0.22f), true, 1f);
        tDate = text(17, false, 0.85f);
        tGreet = text(Math.min(40, wDp * 0.095f), true, 1f);
        tGreet.setMaxLines(2);
        tGreet.setShadowLayer(dp(10), 0, dp(2), 0x40000000);
        tName = text(22, false, 0.95f);
        tName.setPadding(0, dp(8), 0, 0);

        root.addView(tLabel);
        root.addView(tTime);
        root.addView(tDate);
        root.addView(space(1));
        root.addView(tGreet);
        root.addView(tName);
        root.addView(space(1));

        // Botão X: arrastar para desligar (evita desligar sem querer, igual ao Samsung)
        TextView x = text(40, false, 1f);
        x.setText("✕");
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(0x22FFFFFF);
        circle.setStroke(dp(2), 0xAAFFFFFF);
        x.setBackground(circle);
        int xs = small ? 76 : 96;
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(dp(xs), dp(xs));
        x.setLayoutParams(xl);
        final float[] start = new float[2];
        x.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    start[0] = e.getRawX(); start[1] = e.getRawY();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float d = (float) Math.hypot(e.getRawX() - start[0], e.getRawY() - start[1]);
                    float s = 1 + Math.min(d, dp(120)) / dp(120);
                    v.setScaleX(s); v.setScaleY(s);
                    v.setAlpha(1 - Math.min(d, dp(120)) / (2f * dp(120)));
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    float d = (float) Math.hypot(e.getRawX() - start[0], e.getRawY() - start[1]);
                    v.setScaleX(1); v.setScaleY(1); v.setAlpha(1);
                    if (d > dp(80)) send(AlarmService.DISMISS);
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    v.setScaleX(1); v.setScaleY(1); v.setAlpha(1);
                    return true;
            }
            return false;
        });
        root.addView(x);
        TextView hint = text(13, false, 0.8f);
        hint.setText("Arraste o X para desligar");
        hint.setPadding(0, dp(10), 0, dp(26));
        root.addView(hint);

        snzBox = new LinearLayout(this);
        snzBox.setOrientation(LinearLayout.HORIZONTAL);
        snzBox.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(accent);
        pill.setCornerRadius(dp(40));
        snzBox.setBackground(pill);
        TextView minus = text(26, true, 1f);
        minus.setText("−");
        minus.setOnClickListener(v -> step(-1));
        tSnz = text(17, true, 1f);
        tSnz.setPadding(dp(8), dp(16), dp(8), dp(16));
        tSnz.setOnClickListener(v -> {
            Intent i = new Intent(this, AlarmService.class).setAction(AlarmService.SNOOZE).putExtra("mins", mins);
            startService(i);
        });
        TextView plus = text(26, true, 1f);
        plus.setText("+");
        plus.setOnClickListener(v -> step(1));
        minus.setTextColor(accentInk);
        tSnz.setTextColor(accentInk);
        plus.setTextColor(accentInk);
        // − e + com largura fixa nas pontas; o texto ocupa o meio, centralizado
        tSnz.setSingleLine(true);
        snzBox.addView(minus, new LinearLayout.LayoutParams(dp(64), LinearLayout.LayoutParams.MATCH_PARENT));
        snzBox.addView(tSnz, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        snzBox.addView(plus, new LinearLayout.LayoutParams(dp(64), LinearLayout.LayoutParams.MATCH_PARENT));
        root.addView(snzBox);

        tLeft = text(13, false, 0.85f);
        tLeft.setPadding(0, dp(10), 0, 0);
        root.addView(tLeft);

        setContentView(root);
    }

    private void send(String action) {
        startService(new Intent(this, AlarmService.class).setAction(action));
    }

    private void step(int dir) {
        int idx = 2;
        for (int i = 0; i < SNZ.length; i++) if (SNZ[i] == mins) idx = i;
        idx = Math.max(0, Math.min(SNZ.length - 1, idx + dir));
        mins = SNZ[idx];
        updSnz();
    }

    /** Lê o alarme que está tocando agora no serviço. */
    void refresh() {
        AlarmService s = AlarmService.inst;
        if (s == null || root == null) return;
        JSONObject a = s.alarm;
        mins = s.mins;
        tLabel.setText(a.optString("label", ""));
        tGreet.setText(AlarmService.greeting());
        tName.setText(AlarmStore.name(this));
        int[] cols = bg(a.optString("bg", "roxo"));
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, cols));
        getWindow().setStatusBarColor(cols[0]);
        getWindow().setNavigationBarColor(cols[cols.length - 1]);
        updSnz();
        updClock();
    }

    private void updSnz() {
        AlarmService s = AlarmService.inst;
        boolean can = s != null && s.canSnooze();
        snzBox.setVisibility(can ? View.VISIBLE : View.INVISIBLE);
        tSnz.setText("Adiar " + mins + (mins > 1 ? " minutos" : " minuto"));
        if (!can || s.left < 0) tLeft.setText("");
        else tLeft.setText("Pode adiar mais " + s.left + (s.left > 1 ? " vezes" : " vez"));
    }

    private void updClock() {
        Calendar c = Calendar.getInstance();
        tTime.setText(String.format(Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)));
        tDate.setText(new SimpleDateFormat("EEE, d 'de' MMMM", new Locale("pt", "BR")).format(new Date()));
        if (AlarmService.inst == null) finish();
    }

    static int[] bg(String k) {
        switch (k) {
            case "noite": return new int[]{0xFF0B1A2E, 0xFF1D3557, 0xFF3D5A80};
            case "aurora": return new int[]{0xFF1A1033, 0xFF3A2A8C, 0xFF2FB8A6};
            case "amanhecer": return new int[]{0xFF2C3E70, 0xFFC06C84, 0xFFF8B195};
            case "rosa": return new int[]{0xFF3B1240, 0xFFA23D82, 0xFFF2A1B6};
            case "sol": return new int[]{0xFF5A1E0E, 0xFFD9541E, 0xFFF9C74F};
            case "floresta": return new int[]{0xFF0F2A1D, 0xFF2D6A4F, 0xFF95D5B2};
            case "preto": return new int[]{0xFF000000, 0xFF1C1C1C};
            default: return new int[]{0xFF2B1A4A, 0xFF5D3F78, 0xFFC3908A};
        }
    }

    @Override
    public void onBackPressed() {
        // Voltar não desliga o alarme: precisa arrastar o X ou adiar
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (AlarmService.act == this) AlarmService.act = null;
        super.onDestroy();
    }
}

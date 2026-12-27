package com.xiaoyun.twsctl;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** 二级界面：协议日志（黑底、Material You 风格）。 */
public class LogActivity extends Activity {

    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView tvLog;
    private ScrollView sv;
    private String last = "";

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable pill(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(radiusDp));
        g.setColor(color);
        return g;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(14), dp(10), dp(14), dp(12));

        // 顶部：返回 + 标题 + 清空
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout back = new LinearLayout(this);
        back.setOrientation(LinearLayout.HORIZONTAL);
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.setBackground(pill(Color.parseColor("#1B1C1E"), 16));
        back.setPadding(dp(8), dp(4), dp(10), dp(4));
        ImageView ivBack = new ImageView(this);
        ivBack.setImageResource(R.drawable.ic_back);
        ivBack.setColorFilter(Color.parseColor("#A8C7FA"));
        back.addView(ivBack, new LinearLayout.LayoutParams(dp(14), dp(14)));
        TextView tvBack = new TextView(this);
        tvBack.setText("返回");
        tvBack.setTextColor(Color.parseColor("#A8C7FA"));
        tvBack.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = dp(3);
        back.addView(tvBack, blp);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        bar.addView(back);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("日志");
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bar.addView(tvTitle, tlp);

        TextView tvClear = new TextView(this);
        tvClear.setText("清空");
        tvClear.setTextColor(Color.parseColor("#9AA0A6"));
        tvClear.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9);
        tvClear.setPadding(dp(8), dp(4), dp(8), dp(4));
        tvClear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                LogStore.clear();
                last = "";
            }
        });
        bar.addView(tvClear);
        root.addView(bar);

        sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        slp.topMargin = dp(6);
        sv.setLayoutParams(slp);

        tvLog = new TextView(this);
        tvLog.setTextColor(Color.parseColor("#C4C7C5"));
        tvLog.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8);
        tvLog.setTypeface(Typeface.MONOSPACE);
        tvLog.setLineSpacing(dp(1), 1f);
        tvLog.setMovementMethod(new ScrollingMovementMethod());
        tvLog.setPadding(dp(2), dp(2), dp(2), dp(2));
        sv.addView(tvLog, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv);

        setContentView(root);
        ui.post(refreshTask);
    }

    private final Runnable refreshTask = new Runnable() {
        @Override public void run() {
            String t = LogStore.text();
            if (!t.equals(last)) {
                last = t;
                tvLog.setText(t);
                sv.post(new Runnable() {
                    @Override public void run() { sv.fullScroll(View.FOCUS_DOWN); }
                });
            }
            ui.postDelayed(this, 500);
        }
    };

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
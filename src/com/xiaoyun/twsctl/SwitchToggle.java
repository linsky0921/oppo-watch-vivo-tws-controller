package com.xiaoyun.twsctl;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** Material 3 风格开关（带滑块位移动画），用于「3D 全景音频」「游戏模式」。 */
public class SwitchToggle extends View {

    private static final int TRACK_OFF = 0xFF2C2D30;
    private static final int TRACK_ON = 0xFFA8C7FA;
    private static final int THUMB_OFF = 0xFFC4C7C5;
    private static final int THUMB_ON = 0xFF0B2B52;

    private final Paint pTrack = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pThumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final ArgbEvaluator argb = new ArgbEvaluator();

    private boolean checked = false;
    private float t = 0f; // 0 关 → 1 开
    private ValueAnimator anim;

    public SwitchToggle(Context c) {
        super(c);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(dp(1.2f));
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean on, boolean animate) {
        if (checked == on && anim == null) {
            t = on ? 1f : 0f;
            invalidate();
            return;
        }
        checked = on;
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        if (!animate) {
            t = on ? 1f : 0f;
            invalidate();
            return;
        }
        anim = ValueAnimator.ofFloat(t, on ? 1f : 0f);
        anim.setDuration(200);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                t = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        anim.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension((int) dp(36), (int) dp(22));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float trackH = dp(18);
        float top = (h - trackH) / 2f;
        float r = trackH / 2f;

        int trackColor = (Integer) argb.evaluate(t, TRACK_OFF, TRACK_ON);
        pTrack.setColor(trackColor);
        rect.set(0, top, w, top + trackH);
        canvas.drawRoundRect(rect, r, r, pTrack);

        // 关闭时描边，提升深色背景上的可读性
        if (t < 1f) {
            int sc = (Integer) argb.evaluate(t, 0xFF7E8185, 0x00A8C7FA);
            pStroke.setColor(sc);
            rect.set(dp(0.6f), top + dp(0.6f), w - dp(0.6f), top + trackH - dp(0.6f));
            canvas.drawRoundRect(rect, r, r, pStroke);
        }

        float thumbR = dp(5.4f) + dp(1.6f) * t;      // 关 5.4dp → 开 7dp
        float cx = r + dp(1.2f) + (w - 2f * r - dp(2.4f)) * t;
        int thumbColor = (Integer) argb.evaluate(t, THUMB_OFF, THUMB_ON);
        pThumb.setColor(thumbColor);
        canvas.drawCircle(cx, h / 2f, thumbR, pThumb);
    }
}
package com.xiaoyun.twsctl;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** 圆角电量条（轨道 + 绿色填充，带平滑增长动画）。 */
public class BatteryBar extends View {

    private static final int TRACK = 0xFF2B2E33;
    private static final int FILL = 0xFF7BE28B;

    private final Paint pTrack = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private float frac = 0f;      // 0..1 当前显示值
    private ValueAnimator anim;

    public BatteryBar(Context c) {
        super(c);
        pTrack.setColor(TRACK);
        pFill.setColor(FILL);
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(resolveSize((int) dp(38), widthMeasureSpec),
                resolveSize((int) dp(5), heightMeasureSpec));
    }

    /** pct < 0 表示未知（进度清零）。 */
    public void setPct(int pct, boolean animate) {
        float target = pct < 0 ? 0f : Math.max(0f, Math.min(1f, pct / 100f));
        if (anim != null) { anim.cancel(); anim = null; }
        if (!animate || Math.abs(target - frac) < 0.001f) {
            frac = target;
            invalidate();
            return;
        }
        anim = ValueAnimator.ofFloat(frac, target);
        anim.setDuration(450);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                frac = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        anim.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float r = h / 2f;
        rect.set(0, 0, w, h);
        canvas.drawRoundRect(rect, r, r, pTrack);
        if (frac > 0f) {
            // 即使电量很低也保留一个圆头，避免变成尖角
            float fw = Math.max(h, w * frac);
            rect.set(0, 0, Math.min(w, fw), h);
            canvas.drawRoundRect(rect, r, r, pFill);
        }
    }
}
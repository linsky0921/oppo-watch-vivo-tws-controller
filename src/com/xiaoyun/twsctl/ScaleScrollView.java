package com.xiaoyun.twsctl;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;

/**
 * Wear OS 风格滚动容器：滚动时位于屏幕中部的控件放大到 100%，
 * 越靠上下边缘越缩小、变淡。
 */
public class ScaleScrollView extends ScrollView {

    private View content;
    private View unscaledView;
    private float minScale = 0.80f;

    public ScaleScrollView(Context c) {
        super(c);
        setVerticalScrollBarEnabled(false);
        setFillViewport(true);
        setOverScrollMode(OVER_SCROLL_NEVER);
    }

    public void setContent(View v) {
        content = v;
    }

    /** 不参与滚动缩放/淡出的子控件（底部按钮保持原尺寸）。 */
    public void setUnscaledView(View v) {
        unscaledView = v;
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        applyScale();
    }

    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        applyScale();
    }

    private void applyScale() {
        int vh = getHeight();
        if (vh <= 0) return;
        if (content == null || !(content instanceof ViewGroup)) return;
        float cy = vh / 2f;
        float span = vh * 0.52f;
        float base = content.getTop() - getScrollY();
        ViewGroup vg = (ViewGroup) content;

        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c.getVisibility() != View.VISIBLE) continue;
            if (c == unscaledView) {
                c.setScaleX(1f);
                c.setScaleY(1f);
                c.setAlpha(1f);
                continue;
            }
            float childCy = base + c.getTop() + c.getHeight() / 2f;
            float d = Math.abs(childCy - cy) / span;
            float f = 1f - Math.min(1f, d);
            f = f * f * (3f - 2f * f); // smoothstep
            float s = minScale + (1f - minScale) * f;
            c.setScaleX(s);
            c.setScaleY(s);
            c.setAlpha(0.60f + 0.40f * f);
        }
    }
}

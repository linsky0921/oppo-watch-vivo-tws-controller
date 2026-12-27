package com.xiaoyun.twsctl;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import androidx.activity.ComponentActivity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * vivo TWS 控制台 · Wear OS（Material You / Pixel 风格）
 *
 * 链路：识别已配对 vivo TWS → 经典蓝牙 RFCOMM(SPP, vivo 私有 UUID) → 握手 + 注册链
 *       → 轮询/上报电量、降噪、佩戴状态、固件、空间音频、低延迟 → 控制降噪等。
 * 协议层见 VivoProtocol.java（移植自 NobleS205/vivotwscontrollerforwin11，GPL-3.0-only）。
 * 隐藏入口：长按顶部耳机名打开日志二级界面。
 */
public class MainActivity extends ComponentActivity {

    private static final UUID SPP = UUID.fromString(VivoProtocol.SPP_UUID);
    private static final int POLL_MS = 30000;
    private static final int RETRY_MS = 4000;
    private static final int FIND_MS = 8000;

    /** 噪声控制分段顺序：关闭 / 通透 / 降噪。 */
    private static final int[] MODE_ORDER = {
            VivoProtocol.NOISE_OFF, VivoProtocol.NOISE_TRANSPARENCY, VivoProtocol.NOISE_ANC};

    /**
     * 降噪子档位：UI 索引（0 自动调节 / 1 轻度降噪 / 2 标准降噪 / 3 深度降噪）
     * → 协议字节（真机对照官方 App 校准：0=常规降噪 1=轻度 2=深度 3=自动调节）。
     */
    private static final int[] LEVEL_BYTE = {3, 1, 0, 2};
    private static final int LEVEL_DEFAULT = 0; // 未知档位时默认：常规/标准降噪

    // Material You 深色配色（Pixel Watch 风格）
    private static final int COL_BG = 0xFF000000;
    private static final int COL_SURFACE = 0xFF1B1C1E;
    private static final int COL_SURFACE2 = 0xFF2C2D30;
    private static final int COL_TEXT = 0xFFE8EAED;
    private static final int COL_SUBTEXT = 0xFFC4C7C5;
    private static final int COL_MUTED = 0xFF9AA0A6;
    private static final int COL_ACCENT = 0xFFA8C7FA;
    private static final int COL_ON_ACCENT = 0xFF0B2B52;
    private static final int COL_GREEN = 0xFF7BE28B;
    private static final int COL_BAR_TRACK = 0xFF2B2E33;
    private static final int COL_BADGE = 0xFFE8EAED;
    private static final int COL_BADGE_FG = 0xFF1B1C1E;
    private static final int COL_ACTION_BG = 0xFF1F3A5F;
    private static final int COL_ACTION_ACTIVE_BG = 0xFF4A3A12;
    private static final int COL_AMBER = 0xFFF2C66D;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Object sendLock = new Object();
    private final ArgbEvaluator argb = new ArgbEvaluator();

    // ---------- UI ----------
    private ScaleScrollView scroll;
    private TextView tvName, tvStatus;
    private ImageView ivArt;
    private int curArtRes = R.drawable.art_in_case;

    private final TextView[] bpct = new TextView[3];      // 左 / 右 / 盒
    private final BatteryBar[] bbar = new BatteryBar[3];

    private FrameLayout seg;
    private View segIndicator;
    private LinearLayout segRow;
    private int segPad, segItemW, segLastRowW = -1;
    private boolean segReady = false;
    private int segShownIdx = -1;
    private final LinearLayout[] modeItem = new LinearLayout[3];
    private final ImageView[] modeIcon = new ImageView[3];
    private final TextView[] modeText = new TextView[3];
    private final int[] modeTint = {COL_SUBTEXT, COL_SUBTEXT, COL_SUBTEXT};

    private LinearLayout ancBox;
    private boolean ancOpen = false;
    private ValueAnimator ancAnim;
    private final TextView[] levelChip = new TextView[4];

    private SwitchToggle swSpatial, swLatency;
    private LinearLayout btnFind;
    private ImageView ivFind;
    private TextView tvFind;

    // ---------- 连接状态 ----------
    private BluetoothAdapter adapter;
    private BluetoothDevice target;
    private volatile BluetoothSocket socket;
    private volatile InputStream in;
    private volatile OutputStream out;
    private volatile boolean running = false;
    private volatile boolean connecting = false;
    private volatile boolean wantConnected = true;
    private volatile boolean destroyed = false;

    private volatile int curMode = -1;      // 0 降噪 1 关闭 2 通透；-1 未知
    private volatile int curLevel = -1;     // 协议字节：0 标准 1 轻度 2 深度 3 自动；-1 未知
    private int lastRenderedMode = -2;      // 主线程去重，避免 ACK/上报重复触发动画
    private int lastRenderedLevel = -2;
    private volatile int curSpatial = -1;   // 0 关 1 开 -1 未知
    private volatile int curLowLatency = -1;
    private volatile int curWear = -1;      // 0x820D flags
    private volatile String fw = null;
    private volatile boolean finding = false;

    // =====================================================================
    // 生命周期
    // =====================================================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(buildUi());
        renderOptions();
        updateStatus();
        updateArt(-1);

        adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            tvStatus.setText("本机没有蓝牙适配器");
            return;
        }
        LogStore.add("手表蓝牙: " + (adapter.isEnabled() ? "已开启" : "已关闭") + " 名称=" + adapter.getName());
        findTarget();
        if (target != null) {
            connect();
        } else {
            tvName.setText("未找到耳机");
            tvStatus.setText("请先与 vivo TWS 配对");
        }
        ui.postDelayed(pollTask, POLL_MS);
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        wantConnected = false;
        ui.removeCallbacksAndMessages(null);
        if (ancAnim != null) ancAnim.cancel();
        closeSocket();
        super.onDestroy();
    }

    private final Runnable pollTask = new Runnable() {
        @Override public void run() {
            if (destroyed) return;
            if (isConnected()) {
                send(VivoProtocol.queryBattery());
                send(VivoProtocol.queryNoise());
                send(VivoProtocol.queryWear());
            }
            ui.postDelayed(this, POLL_MS);
        }
    };

    private final Runnable retryTask = new Runnable() {
        @Override public void run() {
            if (destroyed || !wantConnected || isConnected() || connecting) return;
            if (target == null) findTarget();
            if (target != null) connect();
        }
    };

    // =====================================================================
    // 样式小工具
    // =====================================================================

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

    /**
     * Pixel Watch 风格的贴底按钮形状：上边大圆角、下边超大圆角，
     * 整体像一块贴着圆屏底部弧线收尾的半圆胶囊。
     */
    private GradientDrawable bottomArc(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        float top = dp(23);
        float bottomX = dp(116);
        float bottomY = dp(46);
        // 顺序：左上、右上、右下、左下（每角 x/y 半径）
        // 下边用椭圆弧贴合圆屏曲率，上边为半高圆角。
        g.setCornerRadii(new float[]{
                top, top,
                top, top,
                bottomX, bottomY,
                bottomX, bottomY
        });
        g.setColor(color);
        return g;
    }

    private GradientDrawable circle(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    private TextView mkWrapText(String s, int color, float sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    // =====================================================================
    // UI 构建
    // =====================================================================

    private View buildUi() {
        FrameLayout screen = new FrameLayout(this);
        screen.setBackgroundColor(COL_BG);

        scroll = new ScaleScrollView(this);
        scroll.setBackgroundColor(COL_BG);

        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        // 底部预留官方 EdgeButton 总高 52dp（46dp 按钮 + 上下 3dp 内边距）+ 15dp 间距
        root.setPadding(dp(14), dp(8), dp(14), dp(67));

        // ---------- 1. 顶部：耳机名 + 连接状态（长按耳机名 = 日志入口） ----------
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setGravity(Gravity.CENTER_HORIZONTAL);

        tvName = mkWrapText("vivo TWS 4", COL_TEXT, 15, true);
        tvName.setSingleLine(true);
        header.addView(tvName);

        tvStatus = mkWrapText("准备中…", COL_MUTED, 8.5f, false);
        tvStatus.setSingleLine(true);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(1);
        header.addView(tvStatus, stLp);

        header.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                startActivity(new Intent(MainActivity.this, LogActivity.class));
                return true;
            }
        });
        root.addView(header);

        // ---------- 2. 耳机状态图 ----------
        ivArt = new ImageView(this);
        ivArt.setImageResource(R.drawable.art_in_case);
        ivArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(dp(132), dp(68));
        artLp.topMargin = dp(3);
        root.addView(ivArt, artLp);

        // ---------- 3. 电量：徽标 + 绿色进度条（左 / 右 / 盒） ----------
        LinearLayout battRow = new LinearLayout(this);
        battRow.setOrientation(LinearLayout.HORIZONTAL);
        battRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = dp(3);
        battRow.setLayoutParams(brLp);

        for (int i = 0; i < 3; i++) {
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER_HORIZONTAL);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            if (i == 2) {
                FrameLayout badge = new FrameLayout(this);
                badge.setBackground(circle(COL_BADGE));
                ImageView caseIcon = new ImageView(this);
                caseIcon.setImageResource(R.drawable.ic_case);
                FrameLayout.LayoutParams cip = new FrameLayout.LayoutParams(dp(11), dp(11), Gravity.CENTER);
                badge.addView(caseIcon, cip);
                top.addView(badge, new LinearLayout.LayoutParams(dp(18), dp(18)));
            } else {
                TextView badge = mkWrapText(i == 0 ? "L" : "R", COL_BADGE_FG, 8.5f, true);
                badge.setBackground(circle(COL_BADGE));
                badge.setIncludeFontPadding(false);
                top.addView(badge, new LinearLayout.LayoutParams(dp(18), dp(18)));
            }

            final TextView pct = new TextView(this);
            pct.setText("--");
            pct.setTextColor(COL_TEXT);
            pct.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            pct.setTypeface(Typeface.DEFAULT_BOLD);
            pct.setIncludeFontPadding(false);
            pct.setSingleLine(true);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.leftMargin = dp(4);
            top.addView(pct, plp);

            tile.addView(top, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            BatteryBar bar = new BatteryBar(this);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(38), dp(5));
            blp.topMargin = dp(4);
            tile.addView(bar, blp);

            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = dp(3);
            tlp.rightMargin = dp(3);
            battRow.addView(tile, tlp);

            bpct[i] = pct;
            bbar[i] = bar;
        }
        root.addView(battRow);

        // ---------- 4. 噪声控制分段（带滑动指示块） ----------
        seg = new FrameLayout(this);
        seg.setBackground(pill(COL_SURFACE, 23));
        segPad = dp(3);
        seg.setPadding(segPad, segPad, segPad, segPad);
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.topMargin = dp(8);
        seg.setLayoutParams(segLp);

        segIndicator = new View(this);
        segIndicator.setBackground(pill(COL_ACCENT, 20));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(0, dp(38));
        ilp.gravity = Gravity.CENTER_VERTICAL;
        segIndicator.setLayoutParams(ilp);
        segIndicator.setVisibility(View.INVISIBLE);
        seg.addView(segIndicator);

        segRow = new LinearLayout(this);
        segRow.setOrientation(LinearLayout.HORIZONTAL);
        FrameLayout.LayoutParams rowLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
        segRow.setLayoutParams(rowLp);

        final int[] icons = {R.drawable.ic_noise_off, R.drawable.ic_noise_trans, R.drawable.ic_noise_anc};
        final String[] labels = {"关闭", "通透", "降噪"};
        for (int i = 0; i < 3; i++) {
            final int mode = MODE_ORDER[i];
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER);
            item.setClickable(true);
            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            itemLp.setMargins(dp(1), 0, dp(1), 0);
            item.setLayoutParams(itemLp);

            ImageView iv = new ImageView(this);
            iv.setImageResource(icons[i]);
            iv.setColorFilter(COL_SUBTEXT);
            item.addView(iv, new LinearLayout.LayoutParams(dp(15), dp(15)));

            TextView tv = new TextView(this);
            tv.setText(labels[i]);
            tv.setTextColor(COL_SUBTEXT);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setIncludeFontPadding(false);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.leftMargin = dp(3);
            item.addView(tv, tlp);

            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { onClickNoise(mode); }
            });

            modeItem[i] = item;
            modeIcon[i] = iv;
            modeText[i] = tv;
            segRow.addView(item);
        }
        seg.addView(segRow);
        seg.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                                 int ol, int ot, int or, int ob) {
                int w = segRow.getWidth();
                if (w <= 0 || w == segLastRowW) return;
                segLastRowW = w;
                segItemW = w / 3;
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) segIndicator.getLayoutParams();
                lp.width = segItemW;
                segIndicator.setLayoutParams(lp);
                segReady = true;
                segShownIdx = -1;
                applyModeUi(curMode, false);
            }
        });
        root.addView(seg);

        // ---------- 5. 降噪档位（仅降噪模式，展开/收起动画） ----------
        ancBox = new LinearLayout(this);
        ancBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ancLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ancLp.topMargin = dp(5);
        ancBox.setLayoutParams(ancLp);
        ancBox.setVisibility(View.GONE);

        final String[] levelLabels = {"自动调节", "轻度降噪", "标准降噪", "深度降噪"};
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            for (int c = 0; c < 2; c++) {
                final int lv = r * 2 + c;
                TextView chip = new TextView(this);
                chip.setText(levelLabels[lv]);
                chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9);
                chip.setGravity(Gravity.CENTER);
                chip.setSingleLine(true);
                chip.setIncludeFontPadding(false);
                chip.setClickable(true);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(30), 1f);
                clp.setMargins(dp(2), dp(2), dp(2), dp(2));
                chip.setLayoutParams(clp);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { onClickLevel(lv); }
                });
                levelChip[lv] = chip;
                row.addView(chip);
            }
            ancBox.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        root.addView(ancBox);

        // ---------- 6. 开关型控件：3D 全景音频 / 游戏模式 ----------
        LinearLayout swSpatialBox = addToggleRow(root, R.drawable.ic_spatial, "3D 全景音频");
        swSpatial = (SwitchToggle) swSpatialBox.getChildAt(2);
        swSpatialBox.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!isConnected()) { LogStore.add("未连接，忽略 3D 全景音频"); return; }
                if (curSpatial < 0) { send(VivoProtocol.querySpatial()); return; }
                boolean next = curSpatial == 0;
                curSpatial = next ? 1 : 0;
                renderOptions();
                LogStore.add("下发 3D 全景音频=" + (next ? "开" : "关"));
                send(VivoProtocol.setSpatial(next));
            }
        });

        LinearLayout swLatencyBox = addToggleRow(root, R.drawable.ic_game, "游戏模式");
        swLatency = (SwitchToggle) swLatencyBox.getChildAt(2);
        swLatencyBox.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!isConnected()) { LogStore.add("未连接，忽略 游戏模式"); return; }
                if (curLowLatency < 0) { send(VivoProtocol.queryLowLatency()); return; }
                boolean next = curLowLatency == 0;
                curLowLatency = next ? 1 : 0;
                renderOptions();
                LogStore.add("下发 游戏模式=" + (next ? "开" : "关"));
                send(VivoProtocol.setLowLatency(next));
            }
        });

        // ---------- 7. 按钮型控件：查找耳机 / 重新连接 ----------
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actLp.topMargin = dp(5);
        actions.setLayoutParams(actLp);

        btnFind = mkActionButton(R.drawable.ic_find, "查找耳机");
        ivFind = (ImageView) btnFind.getChildAt(0);
        tvFind = (TextView) btnFind.getChildAt(1);
        btnFind.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClickFind(); }
        });
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        fLp.leftMargin = dp(1);
        fLp.rightMargin = dp(3);
        actions.addView(btnFind, fLp);

        LinearLayout btnReconnect = mkActionButton(R.drawable.ic_reconnect, "重新连接");
        btnReconnect.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                LogStore.add("手动重连");
                wantConnected = true;
                if (target == null) findTarget();
                if (isConnected()) closeSocket();
                ui.removeCallbacks(retryTask);
                ui.postDelayed(retryTask, 400);
            }
        });
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        rLp.leftMargin = dp(3);
        rLp.rightMargin = dp(1);
        actions.addView(btnReconnect, rLp);
        root.addView(actions);

        // ---------- 8. 刷新电量：官方 Wear OS Material 3 EdgeButton ----------
        // 使用 androidx.wear.compose.material3.EdgeButton（ExtraSmall 46dp），
        // 圆角轮廓/贴底弧形/按压涟漪/随高度形变淡入全部由官方组件完成，不再自绘。
        scroll.addView(root);
        scroll.setContent(root);
        screen.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final EdgeButtonHost edgeButton = new EdgeButtonHost(this);
        edgeButton.setEdgeClickListener(new Runnable() {
            @Override public void run() {
                if (!isConnected()) { LogStore.add("未连接，忽略刷新"); return; }
                LogStore.add("手动刷新电量/状态");
                send(VivoProtocol.queryBattery());
                send(VivoProtocol.queryNoise());
                send(VivoProtocol.queryWear());
                send(VivoProtocol.querySpatial());
                send(VivoProtocol.queryLowLatency());
            }
        });
        FrameLayout.LayoutParams edgeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        screen.addView(edgeButton, edgeLp);

        // 到达列表末尾时，官方 EdgeButton 从屏幕底部平滑滑入；离开末尾时滑出收起。
        // 列表底部已预留 67dp，全程不遮挡上方控件。
        final boolean[] edgeShown = {false};
        scroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override public void onScrollChange(View v, int sx, int sy, int ox, int oy) {
                int max = Math.max(0, root.getHeight() - scroll.getHeight());
                boolean show = max > 0 && sy >= max - 1;
                if (show == edgeShown[0]) return;
                edgeShown[0] = show;
                edgeButton.setShown(show);
            }
        });
        return screen;
    }

    /** 开关列表项：图标 + 标题 + Material 3 开关（child index 2 = SwitchToggle）。 */
    private LinearLayout addToggleRow(LinearLayout parent, int iconRes, String title) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(pill(COL_SURFACE, 21));
        row.setPadding(dp(12), 0, dp(10), 0);
        row.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        lp.setMargins(0, dp(3), 0, dp(3));
        row.setLayoutParams(lp);

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(COL_ACCENT);
        row.addView(iv, new LinearLayout.LayoutParams(dp(15), dp(15)));

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(COL_TEXT);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        tv.setSingleLine(true);
        tv.setIncludeFontPadding(false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(8);
        row.addView(tv, tlp);

        SwitchToggle sw = new SwitchToggle(this);
        sw.setChecked(false, false);
        row.addView(sw, new LinearLayout.LayoutParams(dp(36), dp(22)));

        parent.addView(row);
        return row;
    }

    /** 按钮型控件（tonal button）：图标 + 文字居中。child0=icon, child1=text。 */
    private LinearLayout mkActionButton(int iconRes, String label) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        b.setBackground(pill(COL_ACTION_BG, 21));
        b.setClickable(true);
        b.setPadding(dp(4), 0, dp(4), 0);

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(COL_ACCENT);
        b.addView(iv, new LinearLayout.LayoutParams(dp(15), dp(15)));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(COL_ACCENT);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setSingleLine(true);
        tv.setIncludeFontPadding(false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(5);
        b.addView(tv, tlp);
        return b;
    }

    /** 底部刷新按钮：accent 半圆胶囊，图标 + 文字居中（略上移，贴合下弧的视觉中心）。 */
    private LinearLayout mkRefreshButton() {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        b.setBackground(bottomArc(COL_ACCENT));
        b.setClickable(true);
        b.setPadding(dp(4), 0, dp(4), dp(6));

        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_refresh);
        iv.setColorFilter(COL_ON_ACCENT);
        b.addView(iv, new LinearLayout.LayoutParams(dp(20), dp(20)));

        TextView tv = new TextView(this);
        tv.setText("刷新电量");
        tv.setTextColor(COL_ON_ACCENT);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setSingleLine(true);
        tv.setIncludeFontPadding(false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(6);
        b.addView(tv, tlp);
        return b;
    }

    // =====================================================================
    // 界面刷新（均 post 到主线程）
    // =====================================================================

    private void updateStatus() {
        ui.post(new Runnable() {
            @Override public void run() {
                String st;
                if (isConnected()) {
                    st = "已连接 · 固件 " + (fw == null ? "--" : fw);
                    tvStatus.setTextColor(COL_ACCENT);
                } else if (connecting) {
                    st = "连接中…";
                    tvStatus.setTextColor(COL_MUTED);
                } else {
                    st = "未连接 · 自动重试中";
                    tvStatus.setTextColor(COL_MUTED);
                }
                tvStatus.setText(st);
            }
        });
    }

    private int modeIndex(int mode) {
        for (int i = 0; i < MODE_ORDER.length; i++) {
            if (MODE_ORDER[i] == mode) return i;
        }
        return -1;
    }

    private void renderNoise() {
        final int mode = curMode;
        final int level = curLevel;
        ui.post(new Runnable() {
            @Override public void run() {
                // 耳机回 ACK 和上报往往只隔几十毫秒，状态相同就不重复渲染，避免展开动画被重置闪烁
                if (mode == lastRenderedMode && level == lastRenderedLevel) return;
                lastRenderedMode = mode;
                lastRenderedLevel = level;
                applyModeUi(mode, true);
                applyLevelUi(mode, level);
            }
        });
    }

    private void applyModeUi(int mode, boolean animate) {
        int idx = modeIndex(mode);
        for (int i = 0; i < 3; i++) {
            int target = (i == idx) ? COL_ON_ACCENT : COL_SUBTEXT;
            if (modeTint[i] != target) {
                animateTint(modeIcon[i], modeText[i], modeTint[i], target, animate ? 200 : 0);
                modeTint[i] = target;
            }
        }
        if (idx < 0) {
            segIndicator.setVisibility(View.INVISIBLE);
            segShownIdx = -1;
        } else if (segReady) {
            float tx = segPad + idx * segItemW;
            if (segShownIdx < 0) {
                segIndicator.animate().cancel();
                segIndicator.setVisibility(View.VISIBLE);
                segIndicator.setX(tx);
            } else if (segShownIdx != idx) {
                segIndicator.setVisibility(View.VISIBLE);
                if (animate) {
                    segIndicator.animate().x(tx).setDuration(250)
                            .setInterpolator(new DecelerateInterpolator()).start();
                } else {
                    segIndicator.animate().cancel();
                    segIndicator.setX(tx);
                }
            }
            segShownIdx = idx;
        }
        setAncExpanded(idx == 2, animate);
    }

    private void applyLevelUi(int mode, int levelByte) {
        boolean anc = (mode == VivoProtocol.NOISE_ANC);
        int uiIdx = levelUiIndex(levelByte);
        for (int lv = 0; lv < 4; lv++) {
            boolean sel = anc && (lv == uiIdx);
            levelChip[lv].setBackground(pill(sel ? COL_ACCENT : COL_SURFACE2, 15));
            levelChip[lv].setTextColor(sel ? COL_ON_ACCENT : COL_SUBTEXT);
        }
    }

    /** 协议字节 → UI 档位索引（-1 未知）。 */
    private int levelUiIndex(int byteVal) {
        for (int i = 0; i < LEVEL_BYTE.length; i++) {
            if (LEVEL_BYTE[i] == byteVal) return i;
        }
        return -1;
    }

    private void animateTint(final ImageView icon, final TextView text, final int from, final int to, int dur) {
        if (from == to) return;
        if (dur <= 0) {
            icon.setColorFilter(to);
            text.setTextColor(to);
            return;
        }
        ValueAnimator va = ValueAnimator.ofObject(argb, from, to);
        va.setDuration(dur);
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                int c = (Integer) a.getAnimatedValue();
                icon.setColorFilter(c);
                text.setTextColor(c);
            }
        });
        va.start();
    }

    /** 降噪档位区域的展开/收起高度动画。 */
    private void setAncExpanded(final boolean open, boolean animate) {
        // 已经在目标状态（包括动画进行中）时直接返回，绝不重启动画，
        // 否则耳机 ACK / 上报在展开动画途中再次触发会把高度清零重播，出现闪一下。
        if (ancOpen == open) return;
        ancOpen = open;
        if (ancAnim != null) {
            ancAnim.cancel();
            ancAnim = null;
        }
        final ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) ancBox.getLayoutParams();
        if (!animate) {
            lp.height = open ? ViewGroup.LayoutParams.WRAP_CONTENT : 0;
            ancBox.setVisibility(open ? View.VISIBLE : View.GONE);
            ancBox.setAlpha(open ? 1f : 0f);
            ancBox.requestLayout();
            return;
        }
        if (open) {
            ancBox.setVisibility(View.VISIBLE);
            ancBox.setAlpha(0f);
            int width = seg.getWidth() > 0 ? seg.getWidth()
                    : getResources().getDisplayMetrics().widthPixels - dp(28);
            ancBox.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            final int target = ancBox.getMeasuredHeight();
            lp.height = 0;
            ancBox.requestLayout();
            ancAnim = ValueAnimator.ofInt(0, target);
            ancAnim.setDuration(280);
            ancAnim.setInterpolator(new DecelerateInterpolator());
            ancAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    lp.height = (Integer) a.getAnimatedValue();
                    ancBox.requestLayout();
                }
            });
            ancAnim.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) {
                    if (!ancOpen) return;
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    ancBox.requestLayout();
                    ancAnim = null;
                }
            });
            ancAnim.start();
            ancBox.animate().alpha(1f).setDuration(240).start();
        } else {
            final int start = ancBox.getHeight();
            if (start <= 0) {
                lp.height = 0;
                ancBox.setVisibility(View.GONE);
                ancBox.requestLayout();
                return;
            }
            ancAnim = ValueAnimator.ofInt(start, 0);
            ancAnim.setDuration(210);
            ancAnim.setInterpolator(new DecelerateInterpolator());
            ancAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    lp.height = (Integer) a.getAnimatedValue();
                    ancBox.requestLayout();
                }
            });
            ancAnim.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) {
                    if (ancOpen) return;
                    lp.height = 0;
                    ancBox.setVisibility(View.GONE);
                    ancBox.requestLayout();
                    ancAnim = null;
                }
            });
            ancAnim.start();
            ancBox.animate().alpha(0f).setDuration(160).start();
        }
    }

    private void renderOptions() {
        ui.post(new Runnable() {
            @Override public void run() {
                swSpatial.setChecked(curSpatial == 1, true);
                swLatency.setChecked(curLowLatency == 1, true);
                boolean on = finding;
                btnFind.setBackground(pill(on ? COL_ACTION_ACTIVE_BG : COL_ACTION_BG, 21));
                int c = on ? COL_AMBER : COL_ACCENT;
                ivFind.setColorFilter(c);
                tvFind.setTextColor(c);
                tvFind.setText(on ? "停止查找" : "查找耳机");
            }
        });
    }

    private void setBattery(final int idx, final int pct, final boolean charging) {
        ui.post(new Runnable() {
            @Override public void run() {
                TextView tv = bpct[idx];
                tv.setText(pct < 0 ? "--" : (pct + "%" + (charging ? "+" : "")));
                tv.setTextColor(charging ? COL_GREEN : COL_TEXT);
                bbar[idx].setPct(pct, true);
            }
        });
    }

    private void updateArt(int fl) {
        curWear = fl;
        int res = R.drawable.art_in_case;
        String desc = "都在盒里";
        if (fl >= 0) {
            boolean inL = (fl & 0x01) != 0, inR = (fl & 0x02) != 0;
            boolean wL = (fl & 0x04) != 0, wR = (fl & 0x08) != 0;
            if (inL && inR) { res = R.drawable.art_in_case; desc = "都在盒里"; }
            else if (!inL && !inR) {
                if (wL && !wR) { res = R.drawable.art_left_out; desc = "左耳在外"; }
                else if (wR && !wL) { res = R.drawable.art_right_out; desc = "右耳在外"; }
                else { res = R.drawable.art_both_out; desc = "两只都在外"; }
            } else if (inL) {
                if (wR) { res = R.drawable.art_right_out; desc = "右耳在外"; }
                else { res = R.drawable.art_in_case; desc = "都在盒里"; }
            } else {
                if (wL) { res = R.drawable.art_left_out; desc = "左耳在外"; }
                else { res = R.drawable.art_in_case; desc = "都在盒里"; }
            }
        }
        final int r = res;
        ui.post(new Runnable() {
            @Override public void run() {
                if (curArtRes == r) return;
                curArtRes = r;
                ivArt.animate().alpha(0f).setDuration(110).withEndAction(new Runnable() {
                    @Override public void run() {
                        ivArt.setImageResource(r);
                        ivArt.animate().alpha(1f).setDuration(160).start();
                    }
                }).start();
            }
        });
        LogStore.add("状态图 → " + desc + " (flags=0x" + Integer.toHexString(fl) + ")");
    }

    // =====================================================================
    // 设备发现 / 连接 / 重连
    // =====================================================================

    private void findTarget() {
        target = null;
        try {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            List<String> names = new ArrayList<>();
            for (BluetoothDevice d : bonded) {
                String n = d.getName();
                String nn = n == null ? "" : n.toLowerCase(Locale.US).replace(" ", "");
                names.add(n + "(" + d.getAddress() + ")");
                if (nn.startsWith("vivotws") || nn.startsWith("iqootws")) {
                    target = d;
                    if (n != null && n.contains("4")) break; // 多台时优先 TWS 4
                }
            }
            LogStore.add("已配对 " + bonded.size() + " 个: " + names);
            if (target != null && target.getName() != null) {
                final String tn = target.getName();
                ui.post(new Runnable() {
                    @Override public void run() { tvName.setText(tn); }
                });
            }
        } catch (Throwable t) {
            LogStore.add("枚举已配对设备失败: " + t);
        }
    }

    private boolean isConnected() {
        return out != null && running;
    }

    private void connect() {
        if (connecting || isConnected()) return;
        final BluetoothDevice dev = target;
        if (dev == null) return;
        connecting = true;
        updateStatus();
        new Thread(new Runnable() {
            @Override public void run() { doConnect(dev); }
        }, "tws-connect").start();
    }

    private void closeSocket() {
        running = false;
        BluetoothSocket s = socket;
        socket = null;
        try { if (s != null) s.close(); } catch (Throwable ignored) {}
        try { if (in != null) in.close(); } catch (Throwable ignored) {}
        try { if (out != null) out.close(); } catch (Throwable ignored) {}
        in = null; out = null;
    }

    private void doConnect(BluetoothDevice dev) {
        BluetoothSocket s = null;
        try {
            adapter.cancelDiscovery();
            // 1) 标准 SDP：vivo 私有 UUID → 系统自动查通道
            try {
                BluetoothSocket t = dev.createRfcommSocketToServiceRecord(SPP);
                t.connect();
                s = t;
                LogStore.add("SDP 连接成功（00000837…）");
            } catch (Throwable e) {
                LogStore.add("SDP 连接失败: " + e);
            }
            // 2) 非安全 SDP 兜底
            if (s == null) {
                try {
                    BluetoothSocket t = dev.createInsecureRfcommSocketToServiceRecord(SPP);
                    t.connect();
                    s = t;
                    LogStore.add("非安全 SDP 连接成功");
                } catch (Throwable e) {
                    LogStore.add("非安全 SDP 失败: " + e);
                }
            }
            // 3) 反射通道号兜底
            if (s == null) {
                for (int ch = 1; ch <= 12 && s == null; ch++) {
                    BluetoothSocket t = null;
                    try {
                        Method m = dev.getClass().getMethod("createRfcommSocket", int.class);
                        t = (BluetoothSocket) m.invoke(dev, ch);
                        t.connect();
                        s = t;
                        LogStore.add("通道 " + ch + " 连接成功");
                    } catch (Throwable e) {
                        if (t != null) { try { t.close(); } catch (Throwable ignored) {} }
                    }
                }
            }
        } catch (Throwable e) {
            LogStore.add("连接异常: " + e);
        }

        if (s == null) {
            connecting = false;
            updateStatus();
            scheduleRetry();
            return;
        }

        socket = s;
        try {
            in = s.getInputStream();
            out = s.getOutputStream();
        } catch (Throwable e) {
            LogStore.add("取流失败: " + e);
            closeSocket();
            connecting = false;
            updateStatus();
            scheduleRetry();
            return;
        }
        running = true;
        connecting = false;
        updateStatus();

        new Thread(new Runnable() {
            @Override public void run() { initSequence(); }
        }, "tws-init").start();

        readLoop();
    }

    private void scheduleRetry() {
        if (destroyed || !wantConnected) return;
        ui.removeCallbacks(retryTask);
        ui.postDelayed(retryTask, RETRY_MS);
    }

    private void initSequence() {
        try {
            Thread.sleep(150);
            List<byte[]> cmds = new ArrayList<>();
            cmds.add(VivoProtocol.handshake());
            for (byte[] r : VivoProtocol.registerNotifications()) cmds.add(r);
            cmds.add(VivoProtocol.queryBattery());
            cmds.add(VivoProtocol.queryNoise());
            cmds.add(VivoProtocol.queryFirmware());
            cmds.add(VivoProtocol.queryModel());
            cmds.add(VivoProtocol.queryWear());
            cmds.add(VivoProtocol.querySpatial());
            cmds.add(VivoProtocol.queryLowLatency());
            cmds.add(VivoProtocol.queryCodec()); // 0x0257 高清编解码器探测（实测输出在日志）
            for (byte[] c : cmds) {
                if (!running) return;
                send(c);
                Thread.sleep(160);
            }
        } catch (Throwable e) {
            LogStore.add("初始化序列异常: " + e);
        }
    }

    private void readLoop() {
        VivoProtocol.Decoder dec = new VivoProtocol.Decoder();
        byte[] buf = new byte[512];
        try {
            while (running) {
                InputStream cur = in;
                if (cur == null) break;
                int n = cur.read(buf);
                if (n < 0) { LogStore.add("对端关闭连接 (EOF)"); break; }
                if (n == 0) continue;
                byte[] chunk = new byte[n];
                System.arraycopy(buf, 0, chunk, 0, n);
                LogStore.add("RX(" + n + "): " + VivoProtocol.hex(chunk));
                for (VivoProtocol.Frame f : dec.offer(chunk)) handleFrame(f);
            }
        } catch (Throwable e) {
            if (running) LogStore.add("读循环退出: " + e);
        }
        boolean was = (out != null) || running;
        closeSocket();
        connecting = false;
        if (destroyed) return;
        updateStatus();
        if (was && wantConnected) scheduleRetry();
    }

    private void send(byte[] data) {
        OutputStream o = out;
        if (o == null || !running) { LogStore.add("未连接，指令已忽略"); return; }
        try {
            synchronized (sendLock) {
                o.write(data);
                o.flush();
            }
            LogStore.add("→ " + VivoProtocol.hex(data));
        } catch (Throwable e) {
            LogStore.add("发送失败: " + e);
            closeSocket();
        }
    }

    // =====================================================================
    // 回包处理
    // =====================================================================

    private void handleFrame(VivoProtocol.Frame f) {
        if (f.vendor == VivoProtocol.GAIA_VENDOR && f.command == VivoProtocol.CMD_HANDSHAKE_RESP) {
            LogStore.add("← 握手 ACK");
            return;
        }
        if (f.vendor == VivoProtocol.VIVO_VENDOR && f.command == VivoProtocol.CMD_PEER_TIME_REQ) {
            send(VivoProtocol.hostTime());
            LogStore.add("← 耳机索要时间，已应答 0x0509");
            return;
        }
        if (f.vendor != VivoProtocol.VIVO_VENDOR) {
            LogStore.add("← 其他 vendor=0x" + Integer.toHexString(f.vendor)
                    + " cmd=0x" + Integer.toHexString(f.command));
            return;
        }

        switch (f.command) {
            case VivoProtocol.CMD_REPORT_BATTERY: {
                VivoProtocol.Battery b = VivoProtocol.parseBattery(f);
                if (b == null) { LogStore.add("← 电量回包格式不符: " + VivoProtocol.hex(f.raw)); return; }
                LogStore.add("← 电量: 左 " + b.left + "% 右 " + b.right + "% 盒 " + b.casePct + "%"
                        + (b.leftCharging ? " 左充" : "") + (b.rightCharging ? " 右充" : "") + (b.caseCharging ? " 盒充" : ""));
                setBattery(0, b.left, b.leftCharging);
                setBattery(1, b.right, b.rightCharging);
                setBattery(2, b.casePct, b.caseCharging);
                return;
            }
            case VivoProtocol.CMD_ACK_NOISE:
            case VivoProtocol.CMD_REPORT_NOISE: {
                VivoProtocol.NoiseState st = VivoProtocol.parseNoise(f);
                if (st == null) { LogStore.add("← 降噪回包格式不符: " + VivoProtocol.hex(f.raw)); return; }
                curMode = st.mode;
                if (st.mode == VivoProtocol.NOISE_ANC && st.level >= 0 && st.level <= 3) curLevel = st.level;
                LogStore.add("← " + (f.command == VivoProtocol.CMD_ACK_NOISE ? "ACK" : "上报") + " "
                        + noiseName(curMode) + (curMode == VivoProtocol.NOISE_ANC && curLevel >= 0 ? " · " + levelName(curLevel) : ""));
                renderNoise();
                return;
            }
            case VivoProtocol.CMD_REPORT_FIRMWARE: {
                fw = VivoProtocol.parseFirmware(f);
                LogStore.add("← 固件: " + (fw == null ? VivoProtocol.hex(f.raw) : fw));
                updateStatus();
                return;
            }
            case VivoProtocol.CMD_REPORT_MODEL: {
                String modelId = VivoProtocol.parseModel(f);
                LogStore.add("← 型号: " + (modelId == null ? VivoProtocol.hex(f.raw) : modelId));
                return;
            }
            case VivoProtocol.CMD_REPORT_WEAR: {
                int fl = VivoProtocol.parseWear(f);
                LogStore.add("← 佩戴 flags=0x" + Integer.toHexString(fl));
                updateArt(fl);
                return;
            }
            case VivoProtocol.CMD_ACK_SPATIAL:
            case VivoProtocol.CMD_REPORT_SPATIAL: {
                int v = VivoProtocol.parseSpatial(f);
                LogStore.add("← 3D 全景音频: " + (v < 0 ? "格式不符" : (v == 1 ? "开" : "关")));
                if (v >= 0) { curSpatial = v; renderOptions(); }
                return;
            }
            case VivoProtocol.CMD_ACK_LOW_LATENCY:
            case VivoProtocol.CMD_REPORT_LOW_LATENCY: {
                int v = VivoProtocol.parseLowLatency(f);
                LogStore.add("← 游戏模式: " + (v < 0 ? "格式不符" : (v == 1 ? "开" : "关")));
                if (v >= 0) { curLowLatency = v; renderOptions(); }
                return;
            }
            case VivoProtocol.CMD_ACK_FIND: {
                LogStore.add("← 查找 ACK: " + VivoProtocol.hex(f.raw));
                return;
            }
            case 0x8228:
                LogStore.add("← 0x8228 " + VivoProtocol.hex(f.payload));
                return;
            case 0x8224:
                return;
            default:
                LogStore.add(String.format("← cmd=0x%04X payload=%s", f.command, VivoProtocol.hex(f.payload)));
        }
    }

    // =====================================================================
    // 交互
    // =====================================================================

    private void onClickNoise(int mode) {
        if (!isConnected()) { LogStore.add("未连接，忽略降噪切换"); return; }
        if (curMode == mode) { LogStore.add("已是 " + noiseName(mode) + "，忽略"); return; }
        int level = curLevel >= 0 ? curLevel : LEVEL_DEFAULT;
        curMode = mode;
        curLevel = level;
        renderNoise();
        LogStore.add("下发 " + noiseName(mode) + " (level=" + level + " " + levelName(level) + ")");
        send(VivoProtocol.setNoise(mode, level));
    }

    private void onClickLevel(int lv) {
        if (!isConnected()) { LogStore.add("未连接，忽略档位切换"); return; }
        int b = LEVEL_BYTE[lv];
        curMode = VivoProtocol.NOISE_ANC;
        curLevel = b;
        renderNoise();
        LogStore.add("下发 降噪 · " + levelName(b) + " (level=" + b + ")");
        send(VivoProtocol.setNoise(VivoProtocol.NOISE_ANC, b));
    }

    private void onClickFind() {
        if (!isConnected()) { LogStore.add("未连接，忽略查找耳机"); return; }
        if (!finding) {
            finding = true;
            send(VivoProtocol.findDevice(true));
            LogStore.add("下发 查找耳机（响铃）");
            renderOptions();
            ui.postDelayed(findStop, FIND_MS);
        } else {
            finding = false;
            ui.removeCallbacks(findStop);
            send(VivoProtocol.findDevice(false));
            LogStore.add("停止查找耳机");
            renderOptions();
        }
    }

    private final Runnable findStop = new Runnable() {
        @Override public void run() {
            if (finding) {
                finding = false;
                if (isConnected()) send(VivoProtocol.findDevice(false));
            }
            renderOptions();
        }
    };

    private String noiseName(int mode) {
        switch (mode) {
            case 0: return "降噪";
            case 1: return "关闭";
            case 2: return "通透";
            default: return "未知(" + mode + ")";
        }
    }

    /** 协议字节 → 名称（0 常规/标准降噪 1 轻度 2 深度 3 自动调节，已真机对照官方 App 校准）。 */
    private String levelName(int lv) {
        switch (lv) {
            case 0: return "标准降噪";
            case 1: return "轻度降噪";
            case 2: return "深度降噪";
            case 3: return "自动调节";
            default: return "档位" + lv;
        }
    }
}
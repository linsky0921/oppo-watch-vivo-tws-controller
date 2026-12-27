package com.xiaoyun.twsctl;

import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 进程内日志缓存：主界面只写，日志二级界面读取展示。 */
public final class LogStore {

    private static final StringBuilder BUF = new StringBuilder();
    private static final SimpleDateFormat TS = new SimpleDateFormat("HH:mm:ss", Locale.US);
    private static final int MAX = 8000;

    private LogStore() {}

    public static synchronized void add(String s) {
        Log.i("twsctl", s);
        BUF.append(TS.format(new Date())).append(' ').append(s).append('\n');
        if (BUF.length() > MAX) BUF.delete(0, BUF.length() - (MAX - 2000));
    }

    public static synchronized String text() {
        return BUF.toString();
    }

    public static synchronized void clear() {
        BUF.setLength(0);
    }
}
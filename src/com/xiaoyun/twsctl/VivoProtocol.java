package com.xiaoyun.twsctl;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * vivo / iQOO TWS 私有 GAIA 协议 —— 从 NobleS205/vivotwscontrollerforwin11
 * 的 vivo/vivo_protocol.py 逐函数移植（GPL-3.0-only）。
 *
 * 帧格式（蓝牙经典 RFCOMM / SPP，官方 Android App 同款）：
 *   FF [ver] [flags] [len] [vendor_hi] [vendor_lo] [cmd_hi] [cmd_lo] [payload...]
 *
 * 本 Demo 固定使用 "家族默认 v4" profile（TWS 4 在原仓库里就是落到这一档）。
 */
public final class VivoProtocol {

    private VivoProtocol() {}

    public static final int PREAMBLE = 0xFF;
    public static final int FLAG_CHECKSUM = 0x01;
    public static final int FLAG_LENGTH_EXTENSION = 0x02;

    public static final int VIVO_VENDOR = 0x001B;
    public static final int GAIA_VENDOR = 0x000A;

    public static final int VER_GAIA = 4;   // 握手 / 电量 / 注册恒 v4
    public static final int VER_CONTROL = 4; // TWS 4 家族默认 v4

    public static final String SPP_UUID = "00000837-d102-11e1-9b23-00025b00a5a5";

    // ---- 命令号 ----
    public static final int CMD_HANDSHAKE = 0x0300;
    public static final int CMD_HANDSHAKE_RESP = 0x8300;
    public static final int CMD_QUERY_BATTERY = 0x0207;
    public static final int CMD_REPORT_BATTERY = 0x8207;
    public static final int CMD_SET_NOISE = 0x0130;
    public static final int CMD_QUERY_NOISE = 0x0230;
    public static final int CMD_ACK_NOISE = 0x8130;
    public static final int CMD_REPORT_NOISE = 0x8230;
    public static final int CMD_SET_SPATIAL = 0x0139;
    public static final int CMD_QUERY_SPATIAL = 0x0239;
    public static final int CMD_ACK_SPATIAL = 0x8139;
    public static final int CMD_REPORT_SPATIAL = 0x8239;
    public static final int CMD_SET_LOW_LATENCY = 0x0151;
    public static final int CMD_QUERY_LOW_LATENCY = 0x0251;
    public static final int CMD_ACK_LOW_LATENCY = 0x8151;
    public static final int CMD_REPORT_LOW_LATENCY = 0x8251;
    /** 高清编解码器（LDAC/AAC 等），来自官方 App 逆向命令表 0x0157 / 0x0257。 */
    public static final int CMD_SET_HD_CODEC = 0x0157;
    public static final int CMD_QUERY_HD_CODEC = 0x0257;
    public static final int CMD_REPORT_HD_CODEC = 0x8257;
    public static final int CMD_SET_EQ = 0x0118;
    public static final int CMD_QUERY_EQ = 0x0218;
    public static final int CMD_ACK_EQ = 0x8118;
    public static final int CMD_REPORT_EQ = 0x8218;
    public static final int CMD_FIND_DEVICE = 0x0120;
    public static final int CMD_ACK_FIND = 0x8120;
    public static final int CMD_QUERY_WEAR = 0x020D;
    public static final int CMD_REPORT_WEAR = 0x820D;
    public static final int CMD_QUERY_FIRMWARE = 0x021C;
    public static final int CMD_REPORT_FIRMWARE = 0x821C;
    public static final int CMD_QUERY_MODEL = 0x021B;
    public static final int CMD_REPORT_MODEL = 0x821B;
    public static final int CMD_QUERY_MULTI = 0x0249;
    public static final int CMD_REPORT_MULTI = 0x8249;
    public static final int CMD_PEER_TIME_REQ = 0x8509;
    public static final int CMD_HOST_TIME_RESP = 0x0509;

    public static final int NOISE_ANC = 0;
    public static final int NOISE_OFF = 1;
    public static final int NOISE_TRANSPARENCY = 2;

    // =====================================================================
    // 帧
    // =====================================================================

    public static class Frame {
        public int version;
        public int flags;
        public int vendor;
        public int command;
        public byte[] payload;
        public byte[] raw;
    }

    public static byte[] frame(int version, int vendor, int command, byte[] payload) {
        if (payload == null) payload = new byte[0];
        if (payload.length > 254) throw new IllegalArgumentException("payload too long");
        ByteArrayOutputStream o = new ByteArrayOutputStream(8 + payload.length);
        o.write(PREAMBLE);
        o.write(version & 0xFF);
        o.write(0); // flags: 不发校验
        o.write(payload.length & 0xFF);
        o.write((vendor >> 8) & 0xFF);
        o.write(vendor & 0xFF);
        o.write((command >> 8) & 0xFF);
        o.write(command & 0xFF);
        o.write(payload, 0, payload.length);
        return o.toByteArray();
    }

    /** 流式解码器：去前导噪声、拆包、粘包、可选 XOR 校验。 */
    public static class Decoder {
        private byte[] buf = new byte[512];
        private int size = 0;

        public List<Frame> offer(byte[] chunk) {
            append(chunk);
            List<Frame> out = new ArrayList<>();
            while (true) {
                discardNoise();
                if (size < 4) return out;
                int flags = peek(2);
                boolean ext = (flags & FLAG_LENGTH_EXTENSION) != 0;
                int headerSize = ext ? 5 : 4;
                if (size < headerSize) return out;
                int payloadLen = ext ? ((peek(3) << 8) | peek(4)) : peek(3);
                int checksumBytes = (flags & FLAG_CHECKSUM) != 0 ? 1 : 0;
                int total = headerSize + 4 + payloadLen + checksumBytes;
                if (total > 65544) { discard(1); continue; }
                if (size < total) return out;
                byte[] raw = take(total);
                if (checksumBytes == 1 && (xor(raw, raw.length - 1) & 0xFF) != (raw[raw.length - 1] & 0xFF)) {
                    continue;
                }
                int off = headerSize;
                Frame f = new Frame();
                f.version = raw[1] & 0xFF;
                f.flags = raw[2] & 0xFF;
                f.vendor = ((raw[off] & 0xFF) << 8) | (raw[off + 1] & 0xFF);
                f.command = ((raw[off + 2] & 0xFF) << 8) | (raw[off + 3] & 0xFF);
                f.payload = new byte[payloadLen];
                System.arraycopy(raw, off + 4, f.payload, 0, payloadLen);
                f.raw = raw;
                out.add(f);
            }
        }

        public void reset() { size = 0; }

        private void append(byte[] chunk) {
            ensure(size + chunk.length);
            System.arraycopy(chunk, 0, buf, size, chunk.length);
            size += chunk.length;
        }

        private void discardNoise() {
            int n = 0;
            while (n < size && (buf[n] & 0xFF) != PREAMBLE) n++;
            if (n > 0) discard(n);
        }

        private int peek(int i) { return buf[i] & 0xFF; }

        private byte[] take(int n) {
            byte[] out = new byte[n];
            System.arraycopy(buf, 0, out, 0, n);
            discard(n);
            return out;
        }

        private void discard(int n) {
            if (n >= size) { size = 0; return; }
            System.arraycopy(buf, n, buf, 0, size - n);
            size -= n;
        }

        private void ensure(int need) {
            if (need <= buf.length) return;
            int cap = buf.length;
            while (cap < need) cap *= 2;
            byte[] nb = new byte[cap];
            System.arraycopy(buf, 0, nb, 0, size);
            buf = nb;
        }
    }

    private static int xor(byte[] data, int count) {
        int v = 0;
        for (int i = 0; i < count; i++) v ^= (data[i] & 0xFF);
        return v & 0xFF;
    }

    // =====================================================================
    // 指令编码（TWS 4：家族默认 v4 profile）
    // =====================================================================

    public static final int[] REGISTER_CHAIN = {0x0202, 0x0203, 0x0204, 0x0205, 0x0206};

    /** 注册通知链（仓库 register_notifications：恒 v4 / vendor 0x001B）。 */
    public static byte[][] registerNotifications() {
        byte[][] out = new byte[REGISTER_CHAIN.length][];
        for (int i = 0; i < REGISTER_CHAIN.length; i++) {
            out[i] = frame(VER_GAIA, VIVO_VENDOR, REGISTER_CHAIN[i], null);
        }
        return out;
    }

    /** 自定义版本/尾字节的降噪设置（实验用）。 */
    public static byte[] setNoiseRaw(int version, int mode, int level, int tail, boolean withTail) {
        byte[] p = withTail
                ? new byte[]{(byte) mode, (byte) (level & 0xFF), (byte) (tail & 0xFF)}
                : new byte[]{(byte) mode, (byte) (level & 0xFF)};
        return frame(version, VIVO_VENDOR, CMD_SET_NOISE, p);
    }

    /** 指定版本的降噪查询。 */
    public static byte[] queryNoiseRaw(int version) {
        return frame(version, VIVO_VENDOR, CMD_QUERY_NOISE, new byte[]{0});
    }

    public static byte[] handshake() {
        return frame(VER_GAIA, GAIA_VENDOR, CMD_HANDSHAKE, null);
    }

    public static byte[] queryBattery() {
        return frame(VER_GAIA, VIVO_VENDOR, CMD_QUERY_BATTERY, null);
    }

    public static byte[] queryNoise() {
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_QUERY_NOISE, new byte[]{0});
    }

    /**
     * 下发出声模式。payload = [mode, level, tail]。
     * TWS 4 的 set 后缀为 [03, 01]（level=自动调节，tail=01）。
     */
    public static byte[] setNoise(int mode, int level) {
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_SET_NOISE,
                new byte[]{(byte) mode, (byte) (level & 0xFF), 0x01});
    }

    public static byte[] queryFirmware() {
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_QUERY_FIRMWARE, null);
    }

    public static byte[] queryWear() {
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_QUERY_WEAR, null);
    }

    public static byte[] queryEq() {
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_QUERY_EQ, null);
    }

    public static byte[] querySpatial() {
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_QUERY_SPATIAL, null);
    }

    public static byte[] queryLowLatency() {
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_QUERY_LOW_LATENCY, null);
    }

    /** 查询高清编解码器（0x0257，空 payload）。 */
    public static byte[] queryCodec() {
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_QUERY_HD_CODEC, null);
    }

    public static byte[] queryModel() {
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_QUERY_MODEL, null);
    }

    public static byte[] queryMultiConnect() {
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_QUERY_MULTI, null);
    }

    public static byte[] setSpatial(boolean on) {
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_SET_SPATIAL, new byte[]{(byte) (on ? 1 : 0)});
    }

    public static byte[] setLowLatency(boolean on) {
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_SET_LOW_LATENCY, new byte[]{(byte) (on ? 1 : 0)});
    }

    public static byte[] findDevice(boolean start) {
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_FIND_DEVICE, new byte[]{(byte) (start ? 1 : 0)});
    }

    public static byte[] setEq(int code) {
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_SET_EQ, new byte[]{(byte) (code & 0xFF)});
    }

    /** 主机应答耳机的 0x8509 时间请求：7 字节纯二进制。 */
    public static byte[] hostTime() {
        Calendar c = Calendar.getInstance();
        int y = c.get(Calendar.YEAR);
        byte[] p = new byte[]{
                (byte) ((y / 100) & 0xFF), (byte) (y % 100),
                (byte) (c.get(Calendar.MONTH) + 1), (byte) c.get(Calendar.DAY_OF_MONTH),
                (byte) c.get(Calendar.HOUR_OF_DAY), (byte) c.get(Calendar.MINUTE), (byte) c.get(Calendar.SECOND)
        };
        return frame(VER_CONTROL, VIVO_VENDOR, CMD_HOST_TIME_RESP, p);
    }

    // =====================================================================
    // 回包解析
    // =====================================================================

    public static class Battery {
        public int left = -1, right = -1, casePct = -1;
        public boolean leftCharging, rightCharging, caseCharging;
    }

    public static class NoiseState {
        public int mode;
        public int level = -1;
    }

    private static int pct(int b) {
        int v = b & 0xFF;
        return (v >= 0 && v <= 100) ? v : -1;
    }

    public static Battery parseBattery(Frame f) {
        if (f.vendor != VIVO_VENDOR || f.command != CMD_REPORT_BATTERY) return null;
        byte[] p = f.payload;
        if (p.length < 5 || p[0] != 0) return null;
        Battery b = new Battery();
        b.left = pct(p[1]);
        b.right = pct(p[2]);
        b.casePct = pct(p[3]);
        b.leftCharging = (p[4] & 0x01) != 0;
        b.rightCharging = (p[4] & 0x02) != 0;
        b.caseCharging = (p[4] & 0x04) != 0;
        return b;
    }

    public static NoiseState parseNoise(Frame f) {
        if (f.vendor != VIVO_VENDOR || (f.command != CMD_ACK_NOISE && f.command != CMD_REPORT_NOISE)) return null;
        byte[] p = f.payload;
        if (p.length < 2 || p[0] != 0) return null;
        int mode = p[1] & 0xFF;
        if (mode > 2) return null;
        NoiseState s = new NoiseState();
        s.mode = mode;
        s.level = p.length >= 4 ? (p[2] & 0xFF) : -1;
        return s;
    }

    private static int parseBoolSwitch(Frame f, int ack, int report) {
        if (f.vendor != VIVO_VENDOR || (f.command != ack && f.command != report)) return -1;
        byte[] p = f.payload;
        if (p.length >= 2 && p[0] == 0 && (p[1] == 0 || p[1] == 1)) return p[1];
        return -1;
    }

    public static int parseSpatial(Frame f) { return parseBoolSwitch(f, CMD_ACK_SPATIAL, CMD_REPORT_SPATIAL); }

    public static int parseLowLatency(Frame f) { return parseBoolSwitch(f, CMD_ACK_LOW_LATENCY, CMD_REPORT_LOW_LATENCY); }

    public static int parseEq(Frame f) {
        if (f.vendor != VIVO_VENDOR || (f.command != CMD_ACK_EQ && f.command != CMD_REPORT_EQ)) return -1;
        byte[] p = f.payload;
        if (p.length >= 2 && p[0] == 0) return p[1] & 0xFF;
        return -1;
    }

    public static String parseFirmware(Frame f) {
        if (f.vendor != VIVO_VENDOR || f.command != CMD_REPORT_FIRMWARE) return null;
        byte[] p = f.payload;
        if (p.length == 0) return null;
        if (p[0] == 0 && p.length >= 7 && p[2] <= 99 && p[5] <= 99 && p[6] <= 99) {
            return (p[2] & 0xFF) + "." + (p[5] & 0xFF) + "." + (p[6] & 0xFF);
        }
        return null;
    }

    /**
     * 0x821B 型号回包（TWS 4 实测）：
     *   payload = [00] [len][ascii…] [len][ascii…] …
     * 例：00 08 "DPD2327A" 07 "QCC3081" → "DPD2327A / QCC3081"（机型代号 / 芯片）。
     * 解析失败返回 null，由调用方打 hex。
     */
    public static String parseModel(Frame f) {
        if (f.vendor != VIVO_VENDOR || f.command != CMD_REPORT_MODEL) return null;
        byte[] p = f.payload;
        int i = (p.length > 0 && p[0] == 0) ? 1 : 0;
        if (i >= p.length) return null;
        StringBuilder all = new StringBuilder();
        while (i < p.length) {
            int len = p[i] & 0xFF;
            i++;
            if (len <= 0 || i + len > p.length) return null;
            StringBuilder part = new StringBuilder();
            for (int j = 0; j < len; j++) {
                int c = p[i + j] & 0xFF;
                if (c < 0x20 || c > 0x7E) return null;
                part.append((char) c);
            }
            i += len;
            if (all.length() > 0) all.append(" / ");
            all.append(part);
        }
        return all.toString().trim();
    }

    /** 0x820D → flags：bit0 左在盒 / bit1 右在盒 / bit2 左佩戴 / bit3 右佩戴。 */
    public static int parseWear(Frame f) {
        if (f.vendor != VIVO_VENDOR || f.command != CMD_REPORT_WEAR) return -1;
        byte[] p = f.payload;
        if (p.length == 0) return -1;
        return p.length >= 2 ? (p[1] & 0xFF) : (p[0] & 0xFF);
    }

    // =====================================================================
    // 工具
    // =====================================================================

    public static String hex(byte[] data) {
        if (data == null) return "";
        StringBuilder sb = new StringBuilder(data.length * 3);
        for (byte b : data) sb.append(String.format("%02X ", b & 0xFF));
        return sb.toString().trim();
    }

    public static byte[] unhex(String s) {
        s = s.replace(" ", "").replace("\n", "");
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}
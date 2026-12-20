package io.github.wangzi5151.fakecallsms.sms;

import java.nio.charset.Charset;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 构造 SMS-DELIVER PDU（GSM 03.40），UCS2 编码以支持中文。
 *
 * <p>用于 root 模式下通过 {@code am broadcast -a android.provider.Telephony.SMS_RECEIVED}
 * 注入系统级短信广播。结构：SMSC(空) + TPDU。</p>
 *
 * <pre>
 * TPDU = FO | OA(len,toa,digits) | PID | DCS | SCTS(7) | UDL | UD
 * </pre>
 */
public final class SmsPdu {

    private static final Charset UCS2 = Charset.forName("UTF-16BE");
    private static final int MAX_UD_BYTES = 140;

    private SmsPdu() {
    }

    /** 返回大写十六进制 PDU 字符串。 */
    public static String deliverHex(String sender, String text, long whenMillis) {
        byte[] pdu = deliver(sender, text, whenMillis);
        StringBuilder sb = new StringBuilder(pdu.length * 2);
        for (byte b : pdu) {
            sb.append(String.format(Locale.US, "%02X", b));
        }
        return sb.toString();
    }

    static byte[] deliver(String sender, String text, long whenMillis) {
        if (sender == null) {
            sender = "";
        }
        if (text == null) {
            text = "";
        }

        byte[] textBytes = text.getBytes(UCS2);
        if (textBytes.length > MAX_UD_BYTES) {
            textBytes = java.util.Arrays.copyOf(textBytes, MAX_UD_BYTES - (MAX_UD_BYTES % 2));
        }

        byte[] addr = encodeAddress(sender);
        byte[] scts = encodeScts(whenMillis);

        // FO: SMS-DELIVER (MTI=00) + MMS=1(bit2) => 0x04
        int tpduLen = 1 + addr.length + 1 + 1 + 1 + scts.length + 1 + textBytes.length;
        byte[] pdu = new byte[1 + tpduLen];
        int i = 0;
        pdu[i++] = 0x00;   // SMSC：空（无短信中心地址）
        pdu[i++] = 0x04;   // FO
        System.arraycopy(addr, 0, pdu, i, addr.length);
        i += addr.length;
        pdu[i++] = 0x00;   // PID: 普通短信
        pdu[i++] = 0x08;   // DCS: UCS2
        System.arraycopy(scts, 0, pdu, i, scts.length);
        i += scts.length;
        pdu[i++] = (byte) textBytes.length;  // UDL（八位字节数）
        System.arraycopy(textBytes, 0, pdu, i, textBytes.length);
        return pdu;
    }

    /** 地址：[数字个数][TOA][半八位组打包的号码] */
    private static byte[] encodeAddress(String sender) {
        boolean international = sender.startsWith("+");
        String digits = international ? sender.substring(1) : sender;
        StringBuilder filtered = new StringBuilder();
        for (int i = 0; i < digits.length(); i++) {
            char c = digits.charAt(i);
            if (c >= '0' && c <= '9') {
                filtered.append(c);
            }
        }
        String d = filtered.toString();
        if (d.isEmpty()) {
            d = "12345";
        }
        int toa = international ? 0x91 : 0x81;
        int packedLen = (d.length() + 1) / 2;
        byte[] out = new byte[2 + packedLen];
        out[0] = (byte) d.length();
        out[1] = (byte) toa;
        for (int i = 0; i < d.length(); i += 2) {
            int lo = d.charAt(i) - '0';
            int hi = (i + 1 < d.length()) ? d.charAt(i + 1) - '0' : 0x0F;
            out[2 + i / 2] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    /** 时间戳：7 字节半八位组（BCD，低位在前），时区为 quarters of hour。 */
    private static byte[] encodeScts(long whenMillis) {
        Calendar cal = Calendar.getInstance(TimeZone.getDefault());
        cal.setTimeInMillis(whenMillis);
        int year = cal.get(Calendar.YEAR) % 100;
        int month = cal.get(Calendar.MONTH) + 1;
        int day = cal.get(Calendar.DAY_OF_MONTH);
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        int min = cal.get(Calendar.MINUTE);
        int sec = cal.get(Calendar.SECOND);
        int offsetQuarters = cal.get(Calendar.ZONE_OFFSET) / (15 * 60 * 1000);
        boolean negative = offsetQuarters < 0;
        int abs = Math.abs(offsetQuarters);
        // 半八位组：低半字节=十位（符号位占低半字节 bit3），高半字节=个位。例：UTC+8 → 32 刻 → 0x23
        int tz = (negative ? 0x08 : 0x00) | ((abs % 10) << 4) | (abs / 10);

        return new byte[]{
                bcd(year), bcd(month), bcd(day),
                bcd(hour), bcd(min), bcd(sec), (byte) tz
        };
    }

    private static byte bcd(int v) {
        // 半八位组：低半字节为十位，高半字节为个位（例：23 → 0x32）
        return (byte) (((v % 10) << 4) | (v / 10));
    }
}

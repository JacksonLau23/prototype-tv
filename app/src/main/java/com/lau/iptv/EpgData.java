package com.lau.iptv;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * EPG：解析 XMLTV（支持 .xml / .xml.gz），按频道名索引节目。
 * 国内 EPG 源一次给多天数据，时间格式 yyyyMMddHHmmss +0800。
 * 必须按「绝对时间戳」解析，否则不同日期同一时刻的节目会被压成重复条目。
 */
public final class EpgData {

    /** 单个节目 */
    public static final class Programme {
        public final String title;
        public final long startMs;   // 绝对时间戳（epoch ms），用于筛选/判断是否正在直播
        public final long endMs;
        public final int startMin;   // 当天 HH:mm 的分钟数，仅用于显示
        public final int endMin;
        public final String desc;

        Programme(String title, long startMs, long endMs, String desc) {
            this.title = title;
            this.startMs = startMs;
            this.endMs = endMs;
            this.desc = desc;
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.setTimeInMillis(startMs);
            this.startMin = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE);
            c.setTimeInMillis(endMs);
            this.endMin = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE);
        }

        public boolean isLive(long nowMs) {
            return nowMs >= startMs && nowMs < endMs;
        }
    }

    /** 频道名 -> 节目列表（按开始时间升序） */
    public final Map<String, List<Programme>> channels = new HashMap<>();

    public static EpgData parse(byte[] raw, boolean gzipped) {
        EpgData data = new EpgData();
        try {
            InputStream in = new ByteArrayInputStream(raw);
            if (gzipped) in = new GZIPInputStream(in);
            XmlPullParserFactory f = XmlPullParserFactory.newInstance();
            XmlPullParser p = f.newPullParser();
            p.setInput(in, "UTF-8");
            String curChannel = null;
            int event = p.getEventType();
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    String tag = p.getName();
                    if ("programme".equals(tag)) {
                        String ch = p.getAttributeValue(null, "channel");
                        String start = p.getAttributeValue(null, "start");
                        String stop = p.getAttributeValue(null, "stop");
                        String title = null, desc = null;
                        int e = p.next();
                        while (e != XmlPullParser.END_TAG || !"programme".equals(p.getName())) {
                            if (e == XmlPullParser.START_TAG && "title".equals(p.getName())) title = p.nextText();
                            else if (e == XmlPullParser.START_TAG && "desc".equals(p.getName())) desc = p.nextText();
                            e = p.next();
                            if (e == XmlPullParser.END_DOCUMENT) break;
                        }
                        if (ch != null && start != null) {
                            long sm = parseMs(start);
                            long em = stop != null ? parseMs(stop) : sm + 30L * 60 * 1000;
                            if (sm < 0 || em <= sm) em = sm + 30L * 60 * 1000;
                            List<Programme> list = data.channels.get(ch);
                            if (list == null) { list = new ArrayList<>(); data.channels.put(ch, list); }
                            list.add(new Programme(title == null ? "" : title, sm, em, desc));
                        }
                        event = p.getEventType();
                        continue;
                    }
                }
                event = p.next();
            }
            for (List<Programme> list : data.channels.values()) {
                Collections.sort(list, (a, b) -> Long.compare(a.startMs, b.startMs));
            }
        } catch (Throwable t) {
            android.util.Log.w("IPTV", "EPG parse failed: " + t.getMessage());
        }
        return data;
    }

    /** "20261130220000 +0800" -> epoch 毫秒；含日期才能区分多天里同一时刻的节目 */
    private static long parseMs(String s) {
        try {
            java.text.SimpleDateFormat f =
                    new java.text.SimpleDateFormat("yyyyMMddHHmmss Z", java.util.Locale.CHINA);
            f.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Shanghai"));
            f.setLenient(true);
            java.util.Date d = f.parse(s.trim());
            return d == null ? -1 : d.getTime();
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * 归一化频道名：统一小写，去掉横杠/空格/点等分隔符、括号备注、画质后缀。
     * App 频道名形如 "CCTV-1" / "CCTV-5 体育" / "CCTV-4K 超高清"，
     * EPG 源里则是 "CCTV1" / "CCTV5+" / "CCTV4K"，只有归一化后才能对上。
     */
    private static String norm(String s) {
        if (s == null) return "";
        String r = s.toLowerCase(java.util.Locale.ROOT);
        r = r.replaceAll("[\\s\\-－—_·.、/]", "");          // 分隔符
        r = r.replaceAll("[（(][^）)]*[）)]", "");            // 括号备注，如 (1080p)
        r = r.replaceAll("(超高清|高清|标清|频道|sd|hd)$", ""); // 画质后缀
        return r;
    }

    /** 取某频道的节目列表：精确 -> 归一化精确 -> 最长前缀模糊 */
    public List<Programme> forChannel(String name) {
        if (name == null) return null;
        List<Programme> exact = channels.get(name);
        if (exact != null && !exact.isEmpty()) return exact;

        String q = norm(name);
        if (q.isEmpty()) return null;

        // 归一化后精确命中：CCTV-1 -> CCTV1、CCTV-4K 超高清 -> CCTV4K
        for (Map.Entry<String, List<Programme>> e : channels.entrySet()) {
            if (norm(e.getKey()).equals(q)) return e.getValue();
        }

        // 前缀模糊：CCTV-5 体育 -> CCTV5、CCTV-4欧洲 -> CCTV4
        // 取最长匹配，避免 "CCTV1" 抢走 "CCTV10" 的节目
        String bestKey = null;
        for (Map.Entry<String, List<Programme>> e : channels.entrySet()) {
            String k = norm(e.getKey());
            if (k.isEmpty()) continue;
            if ((q.startsWith(k) || k.startsWith(q))
                    && (bestKey == null || k.length() > norm(bestKey).length())) {
                bestKey = e.getKey();
            }
        }
        return bestKey == null ? null : channels.get(bestKey);
    }
}

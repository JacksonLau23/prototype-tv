package com.lau.iptv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 通用订阅解析器：把 TVBox / DIYP 风格的 JSON 订阅、纯文本直播列表（name,url / #genre#）
 * 统一转成 M3U 文本，再交给 M3uParser 处理。
 *
 * 支持：
 *  1. 标准 M3U（#EXTINF）原样返回
 *  2. TVBox JSON：{"live":[{"name":"...","url":"http://.../list.m3u"}]}，
 *     递归抓取各 url（支持 .m3u / .txt / 嵌套 JSON），最多 SUB_LIMIT 个子源、深度 4
 *  3. 文本订阅：#genre#分组  +  频道名,URL（多行），自动补 group-title
 *
 * 只保留 http(s)/rtmp(s) 直播地址；点播 spider 类（urls/sites）会被忽略，
 * 避免把闭源 App 的点播爬虫配置误当成直播源。
 */
public final class SubscriptionResolver {

    /** 网络抓取回调，由 Activity 注入（避免在解析类里耦合 HttpURLConnection） */
    public interface Fetcher {
        String fetch(String url) throws Exception;
    }

    private static final int MAX_DEPTH = 4;
    private static final int MAX_SOURCES = 40;
    private static final int MAX_CHANNELS = 3000;

    /** 粗判一段文本是否像可解析的订阅（用于多镜像选择，避免在抓取阶段误判 JSON 订阅） */
    public static boolean looksLikeSubscription(String text) {
        if (text == null) return false;
        String t = stripBom(text).trim();
        if (t.isEmpty()) return false;
        if (t.contains("#EXTINF")) return true;
        if (t.charAt(0) == '{' || t.charAt(0) == '[') return true;
        return isPlainList(t);
    }

    /** 把任意订阅内容解析成 M3U 文本；失败返回 null */
    public static String resolve(String text, Fetcher fetcher) {
        return resolve(text, fetcher, 0, new LinkedHashSet<String>());
    }

    private static String resolve(String text, Fetcher f, int depth, Set<String> visited) {
        if (text == null || depth > MAX_DEPTH) return null;
        String t = stripBom(text).trim();
        if (t.isEmpty()) return null;

        if (t.contains("#EXTINF")) return t;
        if (t.charAt(0) == '{' || t.charAt(0) == '[') return fromJson(t, f, depth, visited);
        if (isPlainList(t)) return fromPlain(t);
        return null;
    }

    private static String stripBom(String s) {
        return s != null && s.length() > 0 && s.charAt(0) == '\uFEFF' ? s.substring(1) : s;
    }

    private static boolean isPlainList(String t) {
        return t.contains("#genre#") || t.matches("(?s).*^[^#\\r\\n,]+\\s*,\\s*https?://.*$");
    }

    // ---------------- JSON ----------------

    private static String fromJson(String text, Fetcher f, int depth, Set<String> seen) {
        StringBuilder sb = new StringBuilder("#EXTM3U\n");
        int channels = 0;
        try {
            Object root = text.charAt(0) == '[' ? new JSONArray(text) : new JSONObject(text);
            channels = walk(root, sb, f, depth, seen, channels, "");
        } catch (Throwable ignore) {
        }
        return channels > 0 ? sb.toString() : null;
    }

    private static int walk(Object node, StringBuilder sb, Fetcher f, int depth,
                            Set<String> seen, int count, String inheritedGroup) {
        if (count >= MAX_CHANNELS) return count;

        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            String group = firstString(o, inheritedGroup, "group", "group-title", "groupTitle", "category", "type_name");

            // 频道条目：{name, url}。url 指向 .m3u/.txt/.json 时是子订阅，需递归抓取；
            // 指向 .m3u8/.ts 等才是可直接播放的直播流。
            String name = firstString(o, "", "name", "title", "channel", "channel_name");
            String url = firstString(o, "", "url", "play_url", "playUrl", "stream", "link");
            if (!name.isEmpty() && isLiveUrl(url)) {
                if (isSubscriptionFile(url)) {
                    return fetchChild(url, sb, f, depth, seen, count);
                }
                sb.append("#EXTINF:-1").append(group.isEmpty() ? "" : " group-title=\"" + group + "\"")
                        .append(',').append(name).append('\n').append(url).append('\n');
                return count + 1;
            }

            // 只走直播相关字段，跳过点播 spider 配置（urls / sites）
            String[] keys = {"live", "lives", "liveList", "live_list", "channels", "channelList",
                    "iptv", "tv", "list", "data", "items", "result"};
            for (String key : keys) {
                if (!o.has(key)) continue;
                Object child = o.opt(key);
                if (child == null) continue;
                if (child instanceof String) {
                    count = fetchChild((String) child, sb, f, depth, seen, count);
                } else if (child instanceof JSONObject) {
                    JSONObject c = (JSONObject) child;
                    String u = firstString(c, "", "url", "play_url", "stream", "link");
                    if (isLiveUrl(u) && firstString(c, "", "name", "title").isEmpty()) {
                        count = fetchChild(u, sb, f, depth, seen, count);
                    } else {
                        count = walk(c, sb, f, depth, seen, count, group);
                    }
                } else {
                    count = walk(child, sb, f, depth, seen, count, group);
                }
                if (count >= MAX_CHANNELS) break;
            }
            return count;
        }

        if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length() && count < MAX_CHANNELS; i++) {
                Object v = a.opt(i);
                if (v instanceof String) {
                    String s = ((String) v).trim();
                    if (s.startsWith("http")) count = fetchChild(s, sb, f, depth, seen, count);
                } else if (v != null) {
                    count = walk(v, sb, f, depth, seen, count, inheritedGroup);
                }
            }
        }
        return count;
    }

    private static int fetchChild(String url, StringBuilder sb, Fetcher f,
                                  int depth, Set<String> seen, int count) {
        if (f == null || seen.size() >= MAX_SOURCES || !seen.add(url)) return count;
        try {
            String child = f.fetch(url);
            String m3u = resolve(child, f, depth + 1, seen);
            if (m3u == null) return count;
            for (String line : m3u.split("\\r?\\n")) {
                String l = line.trim();
                if (l.isEmpty() || l.startsWith("#EXTM3U")) continue;
                sb.append(l).append('\n');
                if (l.startsWith("#EXTINF")) count++;
            }
        } catch (Throwable ignore) {
        }
        return count;
    }

    // ---------------- 文本订阅 ----------------

    private static String fromPlain(String text) {
        StringBuilder sb = new StringBuilder("#EXTM3U\n");
        String group = "";
        int count = 0;
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#genre#")) {
                group = line.substring(7).trim();
                continue;
            }
            if (line.startsWith("#")) continue;
            int comma = line.indexOf(',');
            if (comma <= 0) continue;
            String name = line.substring(0, comma).trim();
            String url = line.substring(comma + 1).trim();
            if (name.isEmpty() || !isLiveUrl(url)) continue;
            // 一行多线路：用 # 或 | 分隔时只取第一条，M3uParser 会再合并同名频道
            int sep = url.indexOf('#');
            if (sep > 0) url = url.substring(0, sep);
            sep = url.indexOf('|');
            if (sep > 0) url = url.substring(0, sep);
            sb.append("#EXTINF:-1").append(group.isEmpty() ? "" : " group-title=\"" + group + "\"")
                    .append(',').append(name).append('\n').append(url).append('\n');
            if (++count >= MAX_CHANNELS) break;
        }
        return count > 0 ? sb.toString() : null;
    }

    // ---------------- 工具 ----------------

    private static String firstString(JSONObject o, String fallback, String... keys) {
        for (String k : keys) {
            Object v = o.opt(k);
            if (v == null) continue;
            String s = String.valueOf(v).trim();
            if (!s.isEmpty() && !"null".equalsIgnoreCase(s)) return s;
        }
        return fallback == null ? "" : fallback;
    }

    /** url 像播放列表文件（而非单条直流）时需要递归抓取 */
    private static boolean isSubscriptionFile(String s) {
        if (s == null) return false;
        String l = s.toLowerCase();
        int q = l.indexOf('?');
        if (q > 0) l = l.substring(0, q);
        return l.endsWith(".m3u") || l.endsWith(".txt") || l.endsWith(".json")
                || l.contains("/list.");
    }

    private static boolean isLiveUrl(String s) {
        if (s == null) return false;
        String l = s.toLowerCase();
        return l.startsWith("http://") || l.startsWith("https://")
                || l.startsWith("rtmp://") || l.startsWith("rtsp://");
    }
}

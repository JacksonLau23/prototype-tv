package com.lau.iptv;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * v1.27：收藏 / 最近观看。
 * 只保存频道的稳定 key（Catalog.key 归一化台名），不依赖线路顺序，
 * 切换节目源后仍能按台名找回同一个频道。
 */
public final class Favorites {
    private static final String KEY_FAV = "favorites_v1";
    private static final String KEY_RECENT = "recent_v1";
    private static final int MAX_RECENT = 20;
    private static final String SEP = "|";

    private Favorites() {}

    public static boolean isFavorite(SharedPreferences p, String key) {
        if (key == null) return false;
        return set(p, KEY_FAV).contains(key);
    }

    /** 切换收藏状态，返回切换后是否为收藏 */
    public static boolean toggleFavorite(SharedPreferences p, String key) {
        if (key == null) return false;
        Set<String> s = set(p, KEY_FAV);
        boolean now;
        if (s.contains(key)) { s.remove(key); now = false; }
        else { s.add(key); now = true; }
        save(p, KEY_FAV, s);
        return now;
    }

    public static List<String> favorites(SharedPreferences p) {
        return new ArrayList<>(set(p, KEY_FAV));
    }

    /** 记录一次观看：最新的排最前，超过上限截断 */
    public static void touch(SharedPreferences p, String key) {
        if (key == null) return;
        LinkedHashSet<String> s = ordered(p, KEY_RECENT);
        s.remove(key);
        s.add(key);
        while (s.size() > MAX_RECENT) {
            String first = s.iterator().next();
            s.remove(first);
        }
        save(p, KEY_RECENT, s);
    }

    public static List<String> recent(SharedPreferences p) {
        return new ArrayList<>(ordered(p, KEY_RECENT));
    }

    private static Set<String> set(SharedPreferences p, String key) {
        return new LinkedHashSet<>(Arrays.asList(p.getString(key, "").split("\\" + SEP)));
    }

    private static LinkedHashSet<String> ordered(SharedPreferences p, String key) {
        LinkedHashSet<String> s = new LinkedHashSet<>();
        for (String part : p.getString(key, "").split("\\" + SEP)) {
            if (!part.isEmpty()) s.add(part);
        }
        return s;
    }

    private static void save(SharedPreferences p, String key, Set<String> s) {
        StringBuilder sb = new StringBuilder();
        for (String k : s) {
            if (k == null || k.isEmpty() || k.contains(SEP)) continue;
            if (sb.length() > 0) sb.append(SEP);
            sb.append(k);
        }
        p.edit().putString(key, sb.toString()).apply();
    }
}

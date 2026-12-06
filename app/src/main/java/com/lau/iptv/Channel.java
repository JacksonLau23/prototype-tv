package com.lau.iptv;

import java.util.ArrayList;
import java.util.List;

/** 单个直播频道：同一个频道可能来自多个源，保存为多条备用线路 */
public class Channel {
    public final String name;
    public String group;
    public final String logo;
    /** 备用地址列表，按可用性优先级排列，第一个为默认线路 */
    public final List<String> urls;
    /** 排序权重，越小越靠前：央视 → 卫视 → 各省台 → 港澳台 → 体育 → 其他 */
    public final int order;
    /** 所属国家/地区，用于列表分组 */
    public String region = "其他";
    /** 平台源标记：YouTube / Twitch；普通电视源为空。用于独立平台分类 */
    public String platform = "";
    /** 仅用于当前分类视图的二次分区标题（国别分类里的新闻/体育/音乐/综合），不持久化 */
    public String sectionTag;

    /** v1.47：按线路地址记录自定义请求头（m3u 的 http-user-agent / http-referer） */
    private final java.util.HashMap<String, String> uaByUrl = new java.util.HashMap<>();
    private final java.util.HashMap<String, String> refererByUrl = new java.util.HashMap<>();

    public Channel(String name, String group, String logo, int order) {
        this.name = name;
        this.group = group == null ? "" : group;
        this.logo = logo == null ? "" : logo;
        this.order = order;
        this.urls = new ArrayList<>(4);
    }

    public void addUrl(String url) {
        addUrl(url, null, null);
    }

    public void addUrl(String url, String ua, String referer) {
        if (url == null) return;
        String u = url.trim();
        if (u.isEmpty()) return;
        if (!urls.contains(u) && urls.size() < 8) urls.add(u);
        if (ua != null && !ua.isEmpty()) uaByUrl.put(u, ua);
        if (referer != null && !referer.isEmpty()) refererByUrl.put(u, referer);
    }

    /** 该线路需要的 UA，没有则返回 null（走全局 UA） */
    public String uaFor(String url) {
        return url == null ? null : uaByUrl.get(url.trim());
    }

    public String refererFor(String url) {
        return url == null ? null : refererByUrl.get(url.trim());
    }

    /** 合并同名频道时把线路的请求头一并带过去 */
    public void copyHeadersFrom(Channel other) {
        if (other == null) return;
        uaByUrl.putAll(other.uaByUrl);
        refererByUrl.putAll(other.refererByUrl);
    }

    public String url() {
        return urls.isEmpty() ? "" : urls.get(0);
    }

    public int lineCount() {
        return urls.size();
    }
}

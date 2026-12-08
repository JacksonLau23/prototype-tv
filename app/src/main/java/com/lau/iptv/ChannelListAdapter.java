package com.lau.iptv;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * v1.48：纵向频道列表（TiviMini 式两栏布局的右栏）。
 * 每行 = 台号 + 台标 + 台名 + 当前节目（含进度）+ 线路数 + 在播标记。
 * 顺序即换台顺序，flat index 与 MainActivity 的 currentIndex 一致。
 */
public class ChannelListAdapter extends RecyclerView.Adapter<ChannelListAdapter.RowVH> {

    public interface OnPick {
        void onPick(int flatIndex, Channel channel);
    }

    private final List<Channel> flat = new ArrayList<>();
    private final OnPick onPick;
    private Channel playing;
    private EpgData epg;
    private RecyclerView host;
    /** 频道名 -> [当前/最近的节目]，避免滚动时反复跑 EPG 的模糊匹配 */
    private final Map<String, Object[]> epgCache = new HashMap<>();

    public ChannelListAdapter(OnPick onPick) {
        this.onPick = onPick;
    }

    /** 绑定宿主列表，供 focusFirst / focusChannel 滚动定位 */
    public void attach(RecyclerView rv) {
        this.host = rv;
    }

    // ===================== 数据 =====================

    public void submit(List<Channel> list) {
        submit(list, false);
    }

    public void submit(List<Channel> list, boolean ignoredLegacyFlag) {
        flat.clear();
        playing = null;
        epgCache.clear();
        if (list != null) flat.addAll(list);
        notifyDataSetChanged();
    }

    public void setEpg(EpgData data) {
        epg = data;
        epgCache.clear();
        notifyDataSetChanged();
    }

    /** 定时刷新「当前节目 / 进度」，不清播放标记 */
    public void refreshNow() {
        epgCache.clear();
        if (!flat.isEmpty()) notifyItemRangeChanged(0, flat.size());
    }

    public Channel channelAt(int i) {
        if (i < 0 || i >= flat.size()) return null;
        return flat.get(i);
    }

    public int size() {
        return flat.size();
    }

    public int nextChannelIndex(int from, int dir) {
        int i = from + dir;
        return (i >= 0 && i < flat.size()) ? i : -1;
    }

    public boolean focusFirst() {
        return focusPosition(0);
    }

    public boolean focusChannel(Channel c) {
        if (c == null) return false;
        int idx = indexOf(c);
        return idx >= 0 && focusPosition(idx);
    }

    public void setPlaying(Channel c) {
        Channel old = playing;
        playing = c;
        if (old != null && old != c) notifyChannelChanged(old);
        if (c != null) notifyChannelChanged(c);
    }

    private int indexOf(Channel c) {
        for (int i = 0; i < flat.size(); i++) {
            if (flat.get(i) == c) return i;
        }
        return -1;
    }

    private void notifyChannelChanged(Channel c) {
        int i = indexOf(c);
        if (i >= 0) notifyItemChanged(i);
    }

    private boolean focusPosition(int idx) {
        if (host == null || idx < 0 || idx >= flat.size()) return false;
        host.scrollToPosition(idx);
        host.post(() -> {
            RecyclerView.ViewHolder vh = host.findViewHolderForAdapterPosition(idx);
            if (vh != null) vh.itemView.requestFocus();
        });
        return true;
    }

    // ===================== 行 =====================

    @NonNull
    @Override
    public RowVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_channel_row, parent, false);
        return new RowVH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull RowVH h, int position) {
        Channel c = flat.get(position);
        h.num.setText(String.valueOf(position + 1));
        h.name.setText(c.name);

        if (c.logo != null && !c.logo.isEmpty()) {
            h.fallback.setVisibility(View.GONE);
            LogoLoader.into(h.logo, c.logo);
        } else {
            h.logo.setVisibility(View.GONE);
            h.fallback.setText(c.name);
            h.fallback.setVisibility(View.VISIBLE);
        }

        // 当前节目（有 EPG 显示「时间 节目名」，没有就退回地区/线路信息）
        long nowMs = System.currentTimeMillis();
        Object[] slot = epgSlot(c.name, nowMs);
        EpgData.Programme cur = slot == null ? null : (EpgData.Programme) slot[0];
        EpgData.Programme next = slot == null ? null : (EpgData.Programme) slot[1];
        if (cur != null) {
            h.now.setText(fmt(cur.startMin) + "-" + fmt(cur.endMin) + "  " + cur.title);
            int pct = 0;
            if (cur.endMs > cur.startMs) {
                pct = (int) Math.max(0, Math.min(100,
                        (nowMs - cur.startMs) * 100 / (cur.endMs - cur.startMs)));
            }
            h.progress.setVisibility(View.VISIBLE);
            h.progress.setProgress(pct);
        } else if (next != null) {
            h.now.setText(next.title + " · " + fmt(next.startMin) + " 开始");
            h.progress.setVisibility(View.GONE);
        } else {
            String g = Catalog.groupLabel(c.group, c.name);
            h.now.setText(g);
            h.progress.setVisibility(View.GONE);
        }

        if (c.lineCount() > 1) {
            h.lines.setText(c.lineCount() + " 线路");
            h.lines.setVisibility(View.VISIBLE);
        } else {
            h.lines.setVisibility(View.GONE);
        }
        h.live.setVisibility(c == playing ? View.VISIBLE : View.GONE);

        h.itemView.setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.02f : 1f).scaleY(has ? 1.02f : 1f)
                    .setDuration(130).start();
            v.setTranslationZ(has ? 24f : 0f);
            h.itemView.setAlpha(has ? 1f : 0.88f);
            h.applyColors(has);
            if (has && host != null) {
                v.post(() -> {
                    int p = h.getBindingAdapterPosition();
                    if (p >= 0) host.smoothScrollToPosition(p);
                });
            }
        });
        h.applyColors(h.itemView.isFocused());
        h.itemView.setAlpha(h.itemView.isFocused() ? 1f : 0.88f);

        h.itemView.setOnClickListener(v -> {
            int p = h.getBindingAdapterPosition();
            if (p >= 0 && p < flat.size()) onPick.onPick(p, flat.get(p));
        });
    }

    @Override
    public int getItemCount() {
        return flat.size();
    }

    private static String fmt(int min) {
        return String.format(Locale.CHINA, "%02d:%02d", min / 60, min % 60);
    }

    /** 取「正在播 / 下一档」，按频道名缓存 */
    private Object[] epgSlot(String name, long nowMs) {
        if (epg == null || name == null) return null;
        Object[] hit = epgCache.get(name);
        if (hit != null) return hit.length == 0 ? null : hit;

        List<EpgData.Programme> list = epg.forChannel(name);
        Object[] out = new Object[2];
        if (list != null) {
            for (EpgData.Programme p : list) {
                if (p.isLive(nowMs)) { out[0] = p; continue; }
                if (p.startMs > nowMs) { out[1] = p; break; }
            }
        }
        epgCache.put(name, out[0] == null && out[1] == null ? new Object[0] : out);
        return out[0] == null && out[1] == null ? null : out;
    }

    // ===================== VH =====================

    static class RowVH extends RecyclerView.ViewHolder {
        final View body;
        final TextView num;
        final TextView name;
        final TextView now;
        final TextView lines;
        final TextView live;
        final TextView fallback;
        final ImageView logo;
        final ProgressBar progress;

        RowVH(View v) {
            super(v);
            body = v.findViewById(R.id.row_body);
            num = v.findViewById(R.id.num);
            name = v.findViewById(R.id.name);
            now = v.findViewById(R.id.now);
            lines = v.findViewById(R.id.lines);
            live = v.findViewById(R.id.live_badge);
            fallback = v.findViewById(R.id.logo_name_fallback);
            logo = v.findViewById(R.id.logo);
            progress = v.findViewById(R.id.progress);
        }

        void applyColors(boolean focused) {
            body.setBackgroundResource(focused ? R.drawable.row_focus_bg : R.drawable.row_normal_bg);
            name.setTextColor(focused ? 0xFF111111 : 0xFFF2F2F7);
            now.setTextColor(focused ? 0xFF55555C : 0xFFB0B0BA);
            num.setTextColor(focused ? 0xFF55555C : 0xFFB0B0BA);
            lines.setTextColor(focused ? 0xFF55555C : 0xFFB0B0BA);
            fallback.setTextColor(focused ? 0xFF111111 : 0xFFF2F2F7);
        }
    }
}

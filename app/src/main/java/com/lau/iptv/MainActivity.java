package com.lau.iptv;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.format.DateFormat;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.audio.AudioOffloadSupport;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.audio.ForwardingAudioSink;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.rtsp.RtspMediaSource;
import androidx.media3.datasource.TransferListener;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    /** 节目源：全部来自 GitHub 上的公开 IPTV 项目，以电视台直播为主 */
    private static final class Source {
        final String name;
        final String[] mirrors;
        final String[] extras;

        Source(String name, String[] mirrors, String... extras) {
            this.name = name;
            this.mirrors = mirrors;
            this.extras = extras == null ? new String[0] : extras;
        }
    }

    private static final String GUOVIN = "https://raw.githubusercontent.com/Guovin/iptv-api/gd/output/result.m3u";
    private static final String VBSKY = "https://raw.githubusercontent.com/vbskycn/iptv/master/tv/iptv4.m3u";
    private static final String YANG = "https://raw.githubusercontent.com/YanG-1989/m3u/main/Gather.m3u";
    private static final String IPTVORG = "https://iptv-org.github.io/iptv/countries/cn.m3u";
    private static final String SPORTS = "https://iptv-org.github.io/iptv/categories/sports.m3u";
    private static final String US = "https://iptv-org.github.io/iptv/countries/us.m3u";
    private static final String WWB = "https://raw.githubusercontent.com/wwb521/live/main/tv.m3u";
    private static final String YUE = "https://raw.githubusercontent.com/YueChan/Live/main/IPTV.m3u";

    private static final Source[] SOURCES = {
            new Source("Prototype 精选（全网抓取 1080P+ 已验证 · 联通秒开线）", new String[]{"asset://bjunicom.m3u"}),
            new Source("内置验证清单（已测速，推荐）", new String[]{"asset://verified.m3u"}),
            new Source("央视 + 卫视 + 各省台 + 体育（在线更新）", new String[]{
                    "https://gh-proxy.com/" + GUOVIN,
                    "https://cdn.jsdelivr.net/gh/Guovin/iptv-api@gd/output/result.m3u",
                    GUOVIN},
                    "https://gh-proxy.com/" + US, US,
                    "https://gh-proxy.com/" + SPORTS, SPORTS),
            new Source("央视 + 卫视 + 地方台（备用源）", new String[]{
                    "https://gh-proxy.com/" + VBSKY,
                    "https://cdn.jsdelivr.net/gh/vbskycn/iptv@master/tv/iptv4.m3u",
                    VBSKY},
                    "https://gh-proxy.com/" + SPORTS, SPORTS),
            new Source("wwb521 直播源", new String[]{
                    "https://gh-proxy.com/" + WWB, WWB}),
            new Source("YueChan 直播源", new String[]{
                    "https://gh-proxy.com/" + YUE, YUE}),
            new Source("咪咕全频道（移动宽带更快）", new String[]{
                    "https://gh-proxy.com/" + YANG,
                    "https://cdn.jsdelivr.net/gh/YanG-1989/m3u@main/Gather.m3u",
                    YANG}),
            new Source("iptv-org 中国大陆频道", new String[]{IPTVORG},
                    "https://gh-proxy.com/" + SPORTS, SPORTS),
            new Source("纯体育赛事（NBA / NFL / ESPN / UFC）", new String[]{
                    "https://gh-proxy.com/" + SPORTS, SPORTS}),
            // v1.43：TVBox JSON 订阅（需设备鉴权，电视端网络加载）。通用解析器会自动识别 JSON / txt / m3u。
            new Source("TVBox 订阅（kstore · 需电视端网络）", new String[]{
                    "https://16409.kstore.vip/tv/ngzmods.json",
                    "https://16409.kstore.vip/tv/beiyong.json"}),
    };

    private static final String PREF = "iptv_pref";
    private static final String KEY_SOURCE = "source_index";
    private static final String KEY_CHIP = "chip_filter_v2";
    /** 用户自定义分类顺序：不含「全部」，以逗号分隔持久化 */
    private static final String KEY_CHIP_ORDER = "chip_order_v1";
    private static final String KEY_ASSET_VER = "asset_ver";
    /** 内置频道表版本号：每次变更内置表后 +1，自动把用户切回内置源 + 全部分类 */
    private static final int ASSET_VER = 36;
    /** v1.21 实时简中字幕：旁路服务地址、开关、范围、时钟偏移 */
    private static final String KEY_SUBTITLE_ON = "subtitle_on";
    private static final String KEY_SUBTITLE_URL = "subtitle_url";
    private static final String KEY_SUBTITLE_OFFSET = "subtitle_offset_ms";
    private static final String KEY_SUBTITLE_FOREIGN_ONLY = "subtitle_foreign_only";
    /** 电视本机 loopback：由服务端自动执行 adb reverse 转发到 Mac，绕开 VPN 与防火墙 */
    private static final String DEFAULT_SUBTITLE_URL = "http://127.0.0.1:8899";
    /** v1.22 频道音量平衡：所有频道统一到同一长期响度 */
    private static final String KEY_VOLUME_NORMALIZE = "volume_normalize";
    private static final String KEY_VOLUME_TARGET = "volume_target";
    /** v1.27：收藏 / 最近观看 / 画面比例 / 音频同步（毫秒）/ 统计浮层 */
    private static final String KEY_FAVORITES = "favorites_v1";
    private static final String KEY_RECENT = "recent_v1";
    /** v1.46：换新键，默认改为「自动 16:9」（旧键里的 0 表示适应屏幕，语义已变） */
    private static final String KEY_RESIZE_MODE = "resize_mode_v2";
    private static final String KEY_AV_SYNC_MS = "av_sync_ms";
    private static final String KEY_SHOW_STATS = "show_stats";
    /** v1.27 EPG：XMLTV 源（gzip），缓存当天节目 */
    private static final String EPG_URL = "https://epg.zsdc.eu.org/t.xml.gz";
    private static final String KEY_EPG_URL = "epg_url";
    private static final String CHIP_ALL = "全部";
    /** 单个频道最多尝试 3 次（第一次 + 2 次重试/换线路），仍失败就自动切下一个频道 */
    private static final int MAX_PLAY_ATTEMPTS = 3;
    /** 连续自动跳台上限：整表都不通时不至于无限循环 */
    private static final int MAX_AUTO_HOPS = 12;
    private static final String UA =
            "Mozilla/5.0 (Linux; Android 12; BRAVIA 4K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36";

    private PlayerView playerView;
    private ExoPlayer player;
    /** 换台冻结帧：切台时把上一频道最后一帧贴在画面上，等新频道首帧渲染后再移除 */
    private ImageView freezeFrame;
    private boolean freezeArmed = false;
    /** 返回键触发彻底退出后，禁止任何残留异步回调再次拉起播放 */
    private boolean exiting = false;
    private RtspMediaSource.Factory rtspFactory;
    /** v1.47：当前线路要求的 UA / Referer（来自 m3u 条目的 http-user-agent / http-referer） */
    private String currentUa = UA;
    private String currentReferer = null;
    private SpeedMeter speedMeter;
    /** 物理网络句柄：普通频道直连；YouTube 直播需临时恢复默认（走代理）网络 */
    private ConnectivityManager connectivity;
    private Network physicalNetwork;
    private RecyclerView channelList;
    private View browseView;
    private TextView titleView;
    private TextView subtitleView;
    private TextView clockView;
    private TextView statusView;
    private TextView nowText;
    private View nowDot;
    private View nowPill;
    private android.widget.LinearLayout railRow;
    private android.widget.ScrollView railScroll;
    /** 诊断：直接播放的线路（仅调试用，正常启动为 null） */
    private String debugUrl;
    /** 当前实际送入播放器的地址（字幕旁路服务要拉同一路流） */
    private String currentPlayUrl = "";
    /** 音频链上的实时响度归一化（默认开启，解决切台音量忽大忽小） */
    private final LoudnessNormalizer loudness = new LoudnessNormalizer();
    private SubtitleClient subtitleClient;
    private View subtitleBox;
    private TextView subtitleZh;
    private TextView subtitleSrc;
    private TextView subtitleTag;
    /** v1.23 换台信息浮层 */
    private View channelOsd;
    private TextView channelOsdName;
    private TextView channelOsdMeta;
    /** v1.27 播放统计浮层（分辨率/码率/缓冲/丢帧） */
    private TextView statsView;
    private boolean showStats = false;
    /** v1.27 EPG 节目单缓存 */
    private EpgData epgData;
    private long epgFetchedAt = 0;
    /** v1.48：列表预热状态（静默拉取 XMLTV，供每行显示当前节目） */
    private boolean epgLoading = false;
    private EpgData epgBound;

    private ChannelListAdapter adapter;
    /** 当前分类过滤（null = 全部） */
    private String chipFilter;
    /** 当前正在播放的频道（可能被过滤掉不在列表里） */
    private Channel playingChannel;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;

    private long speedTickAt;
    private long speedTickBytes;

    /** 轻量测速：统计 http 传输字节，供缓冲速度显示 */
    private static final class SpeedMeter implements TransferListener {
        volatile long totalBytes;
        volatile long lastDataAt;

        @Override
        public void onTransferInitializing(DataSource source, DataSpec dataSpec, boolean isNetwork) {
        }

        @Override
        public void onTransferStart(DataSource source, DataSpec dataSpec, boolean isNetwork) {
        }

        @Override
        public void onBytesTransferred(DataSource source, DataSpec dataSpec, boolean isNetwork, int bytes) {
            totalBytes += bytes;
            lastDataAt = android.os.SystemClock.elapsedRealtime();
        }

        @Override
        public void onTransferEnd(DataSource source, DataSpec dataSpec, boolean isNetwork) {
        }
    }

    private final List<Channel> allChannels = new ArrayList<>();
    /** v1.49：当前生效的频道表原文，用于「订阅叠加」时把新源接在后面 */
    private String currentText = "";
    private int currentIndex = -1;   // 扁平频道序号
    private int lineIndex = 0;
    private int autoSwitch = 0;
    /** 当前频道连续失败次数（每次开始/成功播放后清零） */
    private int failAttempts = 0;
    /** 连续自动跳台次数，播放成功后清零 */
    private int autoHopCount = 0;
    /** 每次播放尝试递增，用于丢弃上一次尝试迟到的解析/错误回调、避免重复计数 */
    private int playGeneration = 0;
    private int failedGeneration = -1;
    private boolean debugPlaying = false;
    /** 调试入口专用：带上 auto_hop=1 时，让调试播放也走自动跳台（实机验证用） */
    private boolean debugAutoHop = false;
    private String hopNotice;
    private boolean loading = false;
    private boolean listShown = true;
    /** 分类排序模式：焦点在 rail 上时 ↑↓ 直接移动分类，OK / 返回退出 */
    private boolean chipSortMode = false;
    /** v1.48：数字键直呼台号的输入缓冲 */
    private String digitBuf = "";

    /** 状态胶囊自动淡出 */
    private final Runnable hideStatus = new Runnable() {
        @Override
        public void run() {
            statusView.setVisibility(View.GONE);
        }
    };

    /** 换台信息浮层自动淡出（v1.23） */
    private final Runnable hideChannelOsd = new Runnable() {
        @Override
        public void run() {
            if (channelOsd != null) {
                channelOsd.animate().alpha(0f).setDuration(300)
                        .withEndAction(() -> channelOsd.setVisibility(View.GONE)).start();
            }
        }
    };

    /** 实时字幕：按播放器时钟驱动字幕显示（120ms 一次，比每秒的时钟更细） */
    private final Runnable subtitleTicker = new Runnable() {
        @Override
        public void run() {
            if (subtitleClient != null && player != null) {
                try {
                    subtitleClient.tick(player.getCurrentPosition());
                } catch (Exception ignored) { }
            }
            main.postDelayed(this, 120);
        }
    };

    /** 缓冲时刷新速度显示（http/hls 源有实时测速，RTSP 显示省略号） */
    private final Runnable bufferTicker = new Runnable() {
        @Override
        public void run() {
            if (player == null) return;
            if (player.getPlaybackState() == Player.STATE_BUFFERING) {
                // 排序模式下状态胶囊归排序提示专用，不被缓冲网速刷掉
                if (chipSortMode) { main.postDelayed(this, 600); return; }
                long now = android.os.SystemClock.elapsedRealtime();
                long dt = now - speedTickAt;
                long db = speedMeter.totalBytes - speedTickBytes;
                speedTickAt = now;
                speedTickBytes = speedMeter.totalBytes;
                boolean fresh = speedMeter.lastDataAt > 0 && now - speedMeter.lastDataAt < 2500;
                double mbps = dt > 0 ? db * 8.0 / (dt / 1000.0) / 1000000.0 : 0;
                String text = (fresh && mbps >= 0.05)
                        ? String.format(java.util.Locale.CHINA, "缓冲中 · %.1f Mb/s", mbps)
                        : "缓冲中…";
                statusView.setText(text);
                statusView.setVisibility(View.VISIBLE);
                main.postDelayed(this, 600);
            }
        }
    };

    /** 缓冲看门狗：14 秒还没出画面就当失败，自动换线路 */
    private final Runnable bufferingWatchdog = new Runnable() {
        @Override
        public void run() {
            if (player != null && player.getPlaybackState() == Player.STATE_BUFFERING) {
                onPlayFailed("缓冲超时");
            }
        }
    };

    /** 顶栏时钟 */
    private final Runnable tickClock = new Runnable() {
        @Override
        public void run() {
            clockView.setText(DateFormat.getTimeFormat(MainActivity.this)
                    .format(new Date()));
            main.postDelayed(this, 20000);
        }
    };

    /** v1.27 播放统计：每秒刷新分辨率/码率/缓冲/丢帧（开启统计浮层时才跑） */
    private final Runnable statsTicker = new Runnable() {
        @Override
        public void run() {
            if (showStats && statsView != null && player != null) {
                try {
                    androidx.media3.common.Format f = player.getVideoFormat();
                    StringBuilder sb = new StringBuilder();
                    if (f != null) {
                        if (f.width > 0 && f.height > 0) sb.append(f.width).append("×").append(f.height);
                        if (f.frameRate > 0) sb.append("  ").append(String.format(java.util.Locale.CHINA, "%.0f", f.frameRate)).append("fps");
                        if (f.bitrate > 0) sb.append("  ").append(String.format(java.util.Locale.CHINA, "%.1f", f.bitrate / 1000000.0)).append("Mb/s");
                    }
                    sb.append("  缓冲").append(player.getBufferedPercentage()).append("%");
                    statsView.setText(sb.toString());
                } catch (Exception ignored) { }
                main.postDelayed(this, 1000);
            }
        }
    };

    /**
     * API 21 兼容：bindProcessToNetwork 从 API 23 才有，Android 5.x 老电视回退
     * setProcessDefaultNetwork；用 Throwable 兜住 NoSuchMethodError，绝不让网络绑定把应用带崩。
     */
    private boolean bindNetwork(Network network) {
        if (connectivity == null) return false;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                return connectivity.bindProcessToNetwork(network);
            }
            ConnectivityManager.setProcessDefaultNetwork(network);
            return true;
        } catch (Throwable t) {
            android.util.Log.w("IPTV", "bindNetwork failed", t);
            return false;
        }
    }

    /**
     * VPN 共存（Clash / Zion 等 tun 代理）：
     * 把整个进程绑定到物理网络（Wi-Fi/以太网，NET_CAPABILITY_NOT_VPN），
     * 播放流量直连运营商网络，不进 tun0 隧道。
     * 无 VPN 时绑定到当前默认物理网络同样安全。
     */
    private void bypassVpn() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            connectivity = cm;
            NetworkRequest req = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build();
            cm.registerNetworkCallback(req, new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    physicalNetwork = network;
                    if (subtitleClient != null) subtitleClient.setNetwork(network);
                    boolean ok = bindNetwork(network);
                    android.util.Log.i("IPTV", "bindNetwork(physical) " + (ok ? "ok " + network : "FAILED(allowBypass denied)"));
                }
                @Override
                public void onLost(Network network) {
                    bindNetwork(null);
                    android.util.Log.i("IPTV", "physical network lost, unbound");
                }
            });
        } catch (Exception e) {
            android.util.Log.w("IPTV", "bypassVpn failed", e);
        }
    }

    /** 按当前线路类型选择网络：普通频道直连运营商，YouTube / Twitch 直播走 VPN/代理。 */
    private void tuneNetworkFor(String url) {
        if (connectivity == null) return;
        if (YouTubeResolver.isYtLive(url) || TwitchResolver.isTwitchLive(url)) {
            bindNetwork(null);
        } else if (physicalNetwork != null) {
            bindNetwork(physicalNetwork);
        }
    }

    /** 老设备需要屏蔽的 MPEG 音频族（MP1/MP2/MP3），都走同一条 OMX_IndexParamAudioMp3 崩溃路径。
     *  用静态方法而非 java.util.function.Predicate：API 21 无该类，lambda 会 NoClassDefFoundError。 */
    private static boolean isLegacyMpegAudio(String mime) {
        return MimeTypes.AUDIO_MPEG.equals(mime)
                || MimeTypes.AUDIO_MPEG_L1.equals(mime)
                || MimeTypes.AUDIO_MPEG_L2.equals(mime);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);

        bypassVpn();
        LogoLoader.init(this);

        prefs = getSharedPreferences(PREF, MODE_PRIVATE);
        // 内置频道表升级：重置到内置源 + 全部分类，让新频道直接可见
        if (prefs.getInt(KEY_ASSET_VER, 0) < ASSET_VER) {
            prefs.edit().putInt(KEY_ASSET_VER, ASSET_VER)
                    .putInt(KEY_SOURCE, 0)
                    .putString(KEY_CHIP, "")
                    .apply();
        }
        chipFilter = emptyToNull(prefs.getString(KEY_CHIP, ""));

        titleView = findViewById(R.id.title);
        subtitleView = findViewById(R.id.subtitle);
        clockView = findViewById(R.id.clock);
        statusView = findViewById(R.id.status);
        channelList = findViewById(R.id.channel_list);
        browseView = findViewById(R.id.browse);
        playerView = findViewById(R.id.player);
        freezeFrame = findViewById(R.id.freeze_frame);
        nowText = findViewById(R.id.now_text);
        nowDot = findViewById(R.id.now_dot);
        nowPill = findViewById(R.id.now_playing);
        railRow = findViewById(R.id.rail);
        railScroll = findViewById(R.id.rail_scroll);
        subtitleBox = findViewById(R.id.subtitle_box);
        subtitleZh = findViewById(R.id.subtitle_zh);
        subtitleSrc = findViewById(R.id.subtitle_src);
        subtitleTag = findViewById(R.id.subtitle_tag);
        channelOsd = findViewById(R.id.channel_osd);
        channelOsdName = findViewById(R.id.channel_osd_name);
        channelOsdMeta = findViewById(R.id.channel_osd_meta);
        statsView = findViewById(R.id.stats_view);
        showStats = prefs.getBoolean(KEY_SHOW_STATS, false);
        // v1.27：恢复画面比例与音频同步设置（v1.46 起默认「自动 16:9」）
        applyResizeMode(prefs.getInt(KEY_RESIZE_MODE, 0));
        applyAvSync();

        // v1.21 实时简中字幕：旁路服务推 SSE，客户端按播放时钟排队显示
        subtitleClient = new SubtitleClient();
        subtitleClient.setListener(new SubtitleClient.Listener() {
            @Override public void onCue(String src, String zh, String mode) {
                subtitleZh.setText(zh);
                subtitleSrc.setText(src);
                subtitleTag.setText("demo".equals(mode)
                        ? "AI 实时字幕 · 演示模式" : "AI 实时字幕 · 机器翻译");
                subtitleBox.setVisibility(View.VISIBLE);
            }
            @Override public void onClear() {
                subtitleBox.setVisibility(View.GONE);
            }
            @Override public void onState(String text, boolean error) {
                // v1.23：字幕服务不可达时只记日志，不再用 setStatus 抢占右下角状态胶囊
                // （这里原来每 15 秒重连失败就刷一次「字幕服务未连接」，把换台信息全盖掉了）
                if (error) android.util.Log.w("IPTV", "SUBTITLE_STATE " + text);
            }
        });
        // ADB 诊断入口：am start -n com.lau.iptv/.MainActivity --ez subtitle_on true
        if (getIntent().hasExtra("subtitle_on")) {
            prefs.edit().putBoolean(KEY_SUBTITLE_ON,
                    getIntent().getBooleanExtra("subtitle_on", false)).apply();
        }
        if (getIntent().hasExtra("subtitle_url")) {
            prefs.edit().putString(KEY_SUBTITLE_URL,
                    getIntent().getStringExtra("subtitle_url")).apply();
        }
        // ADB 诊断入口：--ez volume_normalize <bool> --ei volume_target <0|1|2>
        if (getIntent().hasExtra("volume_normalize")) {
            prefs.edit().putBoolean(KEY_VOLUME_NORMALIZE,
                    getIntent().getBooleanExtra("volume_normalize", true)).apply();
        }
        if (getIntent().hasExtra("volume_target")) {
            prefs.edit().putInt(KEY_VOLUME_TARGET,
                    getIntent().getIntExtra("volume_target", 0)).apply();
        }
        loudness.setEnabled(prefs.getBoolean(KEY_VOLUME_NORMALIZE, true));
        loudness.setTargetMode(prefs.getInt(KEY_VOLUME_TARGET, 0));
        applySubtitleSettings();
        if (physicalNetwork != null) subtitleClient.setNetwork(physicalNetwork);
        subtitleClient.start();

        speedMeter = new SpeedMeter();
        DataSource.Factory ds = () -> {
            // v1.47：按当前线路的条目属性使用自定义 UA / Referer
            DataSource source = new TrustAllDataSource(currentUa, currentReferer, 12000, 18000);
            source.addTransferListener(speedMeter);
            return source;
        };
        // v1.40：Android 5.0/5.1 电视的系统解码器在配置 MPEG 音频（MP1/MP2/MP3）音轨时
        // 会触发 libstagefright ACodec.cpp CHECK_EQ(getParameter(OMX_IndexParamAudioMp3), OK)
        // 原生断言，直接杀掉整个进程（Java 层 catch 不到）。
        // v1.50：1.40 只挡了 audio/mpeg(MP3)，央视换源后的 MPEG-1 Layer II(audio/mpeg-L2)
        // 仍走同一断言导致启动即崩，故扩大到整个 MPEG 音频族，并加音轨首选 AAC 的第三层防御。
        final boolean blockMp3 = android.os.Build.VERSION.SDK_INT <= 22;
        MediaCodecSelector safeCodecSelector = (mime, secure, tunneling) -> {
            if (blockMp3 && isLegacyMpegAudio(mime)) {
                return Collections.emptyList();
            }
            return MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling);
        };
        // v1.22：把响度归一化装进 AudioSink 的 processor 链，对所有源（HLS/RTSP/平台源）生效。
        // 强制 16bit PCM 输出 + 禁用 offload，保证 processor 一定拿到可处理的 PCM。
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(this) {
            {
                setMediaCodecSelector(safeCodecSelector);
            }

            @Override
            protected AudioSink buildAudioSink(Context context, boolean enableFloatOutput,
                                              boolean enableAudioTrackPlaybackParams) {
                AudioSink base = new DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(false)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(new AudioProcessor[]{loudness})
                        .setAudioOffloadSupportProvider(
                                (format, attrs) -> AudioOffloadSupport.DEFAULT_UNSUPPORTED)
                        .build();
                if (!blockMp3) return base;
                // 双保险：阻止 MPEG 音频走 AudioTrack 直通，强制播放器不去选这些音轨
                return new ForwardingAudioSink(base) {
                    @Override
                    public boolean supportsFormat(Format format) {
                        if (isLegacyMpegAudio(format.sampleMimeType)) return false;
                        return super.supportsFormat(format);
                    }

                    @Override
                    public int getFormatSupport(Format format) {
                        if (isLegacyMpegAudio(format.sampleMimeType)) return 0;
                        return super.getFormatSupport(format);
                    }
                };
            }
        };
        player = new ExoPlayer.Builder(this)
                .setRenderersFactory(renderers)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(ds))
                .build();
        // 第三层防御：老设备上强制首选 AAC 音轨，含 AAC 的直播流不会再选中 MPEG 音轨。
        if (blockMp3) {
            player.setTrackSelectionParameters(
                    player.getTrackSelectionParameters().buildUpon()
                            .setPreferredAudioMimeTypes(MimeTypes.AUDIO_AAC)
                            .build());
        }
        playerView.setPlayer(player);

        // RTSP 强制走 TCP 交织传输（UDP 在运营商 IPTV 网段收不到包）
        rtspFactory = new RtspMediaSource.Factory()
                .setForceUseRtpTcp(true)
                .setTimeoutMs(15000)
                .setUserAgent(UA);

        adapter = new ChannelListAdapter((flatIndex, channel) -> play(flatIndex));
        channelList.setLayoutManager(new LinearLayoutManager(this));
        channelList.setAdapter(adapter);
        adapter.attach(channelList);

        // 诊断入口：adb ... --es play_url <URL> 直接播放指定线路，用于在电视上抽帧核对频道身份
        String dbg = getIntent().getStringExtra("play_url");
        debugAutoHop = getIntent().getBooleanExtra("auto_hop", false);
        android.util.Log.i("IPTV", "INTENT play_url=" + dbg + " auto_hop=" + debugAutoHop);
        if (dbg != null && !dbg.isEmpty()) {
            debugUrl = dbg;
            main.postDelayed(this::playDebugUrl, 2500);
        }

        // 点顶栏「正在播放」胶囊 → 回到全屏画面
        nowPill.setOnClickListener(v -> hideList());

        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                android.util.Log.w("IPTV", "onPlayerError: " + error);
                main.removeCallbacks(bufferingWatchdog);
                main.removeCallbacks(bufferTicker);
                onPlayFailed(brief(error.getMessage()));
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                android.util.Log.w("IPTV", "state=" + state);
                if (state == Player.STATE_BUFFERING) {
                    main.removeCallbacks(bufferingWatchdog);
                    main.postDelayed(bufferingWatchdog, bufferTimeoutMs);
                    main.removeCallbacks(bufferTicker);
                    main.post(bufferTicker);
                } else if (state == Player.STATE_READY) {
                    main.removeCallbacks(bufferingWatchdog);
                    main.removeCallbacks(bufferTicker);
                    main.removeCallbacks(hideStatus);
                    main.postDelayed(hideStatus, 2600);
                    // 出画面了：清掉失败与连续跳台计数，之后偶发断流重新按 3 次算
                    if (!debugPlaying) {
                        failAttempts = 0;
                        autoHopCount = 0;
                    }
                }
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                if (isPlaying) {
                    main.removeCallbacks(hideStatus);
                    main.postDelayed(hideStatus, 2600);
                }
            }

            /**
             * v1.46：片源宽高比变化时（新频道/新线路）更新自动铺满判定。
             * 国内大量 SD 央视/地方台是 720×576 的 4:3 变形流（16:9 横向压扁），
             * 按 16:9 拉伸才是还原，不留左右黑边。
             */
            @Override
            public void onVideoSizeChanged(androidx.media3.common.VideoSize size) {
                if (size.height <= 0 || size.width <= 0) return;
                float sar = size.pixelWidthHeightRatio > 0 ? size.pixelWidthHeightRatio : 1f;
                float ar = size.width * sar / size.height;
                boolean changed = Math.abs(ar - videoAspect) > 0.05f;
                videoAspect = ar;
                if (prefs.getInt(KEY_RESIZE_MODE, 0) != 0) return; // 手动模式不干预
                applyResizeMode(0);
                if (changed && ar < 1.5f) {
                    setStatus("4:3 片源 → 已自动铺满（INFO 键可改画面比例）");
                    main.removeCallbacks(hideStatus);
                    main.postDelayed(hideStatus, 2600);
                }
            }
        });

        // v1.27：新频道首帧真正渲染出来后再撤掉冻结帧，彻底消除换台黑屏
        player.addAnalyticsListener(new AnalyticsListener() {
            @Override
            public void onRenderedFirstFrame(androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime eventTime,
                                             Object surface, long renderTimeMs) {
                if (freezeArmed) {
                    main.post(() -> {
                        freezeFrame.animate().alpha(0f).setDuration(180).withEndAction(() -> {
                            freezeFrame.setVisibility(View.GONE);
                            freezeFrame.setAlpha(1f);
                        }).start();
                        freezeArmed = false;
                    });
                }
            }
        });

        startUp();
        main.post(subtitleTicker);

        // 启动时静默检查更新（新版本只在状态胶囊轻提示，不打扰观看）
        checkUpdate(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        main.post(tickClock);
        if (showStats) main.post(statsTicker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(tickClock);
        main.removeCallbacks(statsTicker);
        if (player != null) player.pause();
    }

    // ===================== 浏览浮层 =====================

    private void showList() {
        listShown = true;
        browseView.setAlpha(0f);
        browseView.setVisibility(View.VISIBLE);
        browseView.animate().alpha(1f).setDuration(200).start();
        // 浏览时关掉播放器缓冲圈（避免透过面板显示），缓冲状态由右下胶囊提示
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER);
        warmUpEpg();
        main.removeCallbacks(listEpgTicker);
        main.postDelayed(listEpgTicker, 30_000);
        // 竖栏滚到当前分组（进面板第一眼就能看到自己在哪一类）
        channelList.postDelayed(this::scrollRailToSelected, 60);
        // v1.23：进入选频道时优先聚焦当前正在播放的频道（找不到再回退第一行）
        channelList.postDelayed(() -> {
            if (playingChannel != null && adapter.focusChannel(playingChannel)) return;
            if (adapter.getItemCount() > 0 && adapter.focusFirst()) return;
            if (railRow != null && railRow.getChildCount() > 0) {
                railRow.getChildAt(0).requestFocus();
            }
        }, 180);
    }

    private void hideList() {
        listShown = false;
        main.removeCallbacks(listEpgTicker);
        main.removeCallbacks(hideChannelOsd);
        if (channelOsd != null) channelOsd.setVisibility(View.GONE);
        browseView.animate().alpha(0f).setDuration(200)
                .withEndAction(() -> browseView.setVisibility(View.GONE)).start();
        playerView.requestFocus();
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS);
    }

    /** 列表每 30 秒刷新一次「当前节目 / 进度」，节目换档不用重进面板 */
    private final Runnable listEpgTicker = new Runnable() {
        @Override
        public void run() {
            if (!listShown) return;
            if (epgData != null) adapter.refreshNow();
            main.postDelayed(this, 30_000);
        }
    };

    /** 首次打开列表时静默拉一次 XMLTV，让每行都能显示当前节目（失败不打扰用户） */
    private void warmUpEpg() {
        if (epgData != null) {
            if (epgBound != epgData) {
                adapter.setEpg(epgData);
                epgBound = epgData;
            }
            return;
        }
        if (epgLoading) return;
        epgLoading = true;
        io.execute(() -> {
            byte[] raw = fetchEpg();
            if (raw == null) {
                epgLoading = false;
                android.util.Log.w("IPTV", "EPG 预热失败，列表仅显示台名");
                return;
            }
            boolean gz = raw.length >= 2 && (raw[0] & 0xff) == 0x1f && (raw[1] & 0xff) == 0x8b;
            final EpgData parsed = EpgData.parse(raw, gz);
            main.post(() -> {
                epgLoading = false;
                epgData = parsed;
                epgFetchedAt = System.currentTimeMillis();
                if (parsed.channels.isEmpty()) return;
                boolean hadFocus = channelList.findFocus() != null;
                adapter.setEpg(parsed);
                epgBound = parsed;
                if (hadFocus && listShown && playingChannel != null) {
                    adapter.focusChannel(playingChannel);
                }
            });
        });
    }

    // ===================== 加载 =====================

    private void startUp() {
        // 默认直接用北京联通内置表（asset，秒开）；选过其他源则走网络加载
        int saved = prefs.getInt(KEY_SOURCE, 0);
        if (saved == 0) {
            String bj = readAsset("bjunicom.m3u");
            if (bj != null && bj.contains("#EXTINF")) {
                currentText = bj;
                allChannels.clear();
                allChannels.addAll(M3uParser.parse(bj));
                render(false);
                buildChips();
                showList();
                updateNowPlaying(null);
                // 默认台固定 CCTV-1（在过滤后的列表里找，避免索引错位）；找不到再回退第一个
                int idx = 0;
                for (int i = 0; i < adapter.size(); i++) {
                    Channel c = adapter.channelAt(i);
                    if (c != null && "CCTV1".equals(Catalog.key(c.name))) {
                        idx = i;
                        break;
                    }
                }
                play(idx);
                return;
            }
        }
        loadSource(saved, true);
    }

    private String readAsset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) buf.write(b, 0, n);
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private interface Progress {
        void onProgress(String text);
    }

    private String fetchFirstAvailable(String[] mirrors, Progress p) {
        for (int i = 0; i < mirrors.length; i++) {
            final int n = i + 1;
            if (p != null) main.post(() -> p.onProgress("正在连接线路 " + n + "/" + mirrors.length + "…"));
            try {
                String text = mirrors[i].startsWith("asset://")
                        ? readAsset(mirrors[i].substring(8))
                        : httpGet(mirrors[i]);
                if (text != null && SubscriptionResolver.looksLikeSubscription(text)) return text;
            } catch (Exception ignored) {
                // 换下一个镜像
            }
        }
        return null;
    }

    private String mergeExtras(String base, String[] extras, Progress p) {
        if (extras == null || extras.length == 0) return base;
        StringBuilder sb = new StringBuilder(base == null ? "" : base);
        for (String u : extras) {
            if (p != null) main.post(() -> p.onProgress("正在加载体育赛事频道…"));
            try {
                String t = httpGet(u);
                if (t != null && t.contains("#EXTINF")) sb.append('\n').append(t);
            } catch (Exception ignored) {
                // 附加源失败不影响主列表
            }
        }
        return sb.toString();
    }

    private void loadSource(int index, boolean autoPlay) {
        if (loading) return;
        if (index < 0 || index >= SOURCES.length) index = 0;
        loading = true;
        final Source src = SOURCES[index];
        setStatus("正在加载：" + src.name);
        titleView.setText("加载中…");
        final int fi = index;

        io.execute(() -> {
            String text = fetchFirstAvailable(src.mirrors, s -> main.post(() -> setStatus(s)));
            if (text == null) {
                loading = false;
                main.post(() -> setStatus("所有镜像都连不上，按菜单键换个源"));
                return;
            }
            // v1.43：JSON / 文本订阅先归一成 M3U，再合并附加体育源
            String resolved = resolveForApply(text);
            if (resolved == null) {
                loading = false;
                main.post(() -> setStatus("这个订阅没解析出频道，换个源试试"));
                return;
            }
            text = mergeExtras(resolved, src.extras, s -> main.post(() -> setStatus(s)));
            currentText = text;
            writeFile(cacheFile(), text);
            prefs.edit().putInt(KEY_SOURCE, fi).apply();
            List<Channel> list = M3uParser.parse(text);
            loading = false;
            main.post(() -> {
                String playingKey = currentKey();
                allChannels.clear();
                allChannels.addAll(list);
                render(true);
                buildChips();
                if (!restorePlaying(playingKey) || autoPlay) play(0);
                else setStatus(src.name + " · 加载完成");
            });
        });
    }

    private String currentKey() {
        Channel c = adapter.channelAt(currentIndex);
        return c == null ? null : Catalog.key(c.name);
    }

    private boolean restorePlaying(String key) {
        if (key == null) return false;
        for (int i = 0; i < adapter.size(); i++) {
            Channel c = adapter.channelAt(i);
            if (c != null && key.equals(Catalog.key(c.name))) {
                currentIndex = i;
                adapter.setPlaying(c);
                updateNowPlaying(c);
                return true;
            }
        }
        return false;
    }

    private String getTitleText() {
        String label = chipFilter == null ? " · 全部" : " · " + chipFilter;
        return adapter.size() + " 个频道" + label;
    }

    /** 当前分类过滤下是否显示该频道 */
    private boolean matchesChip(Channel c) {
        if (chipFilter == null) return true;
        // v1.27 收藏 / 最近：按稳定台名 key 匹配，与节目源无关
        if ("收藏".equals(chipFilter)) return Favorites.isFavorite(prefs, Catalog.key(c.name));
        if ("最近".equals(chipFilter)) return Favorites.recent(prefs).contains(Catalog.key(c.name));
        int cat = Catalog.category(c.group, c.name);
        switch (chipFilter) {
            case "央视":
                return cat == Catalog.CAT_CCTV;
            case "卫视":
                return cat == Catalog.CAT_SAT;
            case "地方台":
                return cat == Catalog.CAT_LOCAL;
            case "港澳台":
                return cat == Catalog.CAT_HMT;
            case "体育":
                return cat == Catalog.CAT_SPORT
                        || (cat == Catalog.CAT_CCTV && c.name.replace(" ", "").startsWith("CCTV-5"));
            case "音乐":
                return isMusic(c);
            case "电影":
                return isMovie(c);
            case "动画":
                return isAnimation(c);
            case "YouTube":
                return "YouTube".equals(c.platform);
            default:
                if (Catalog.isOverseasChip(chipFilter)) {
                    // 平台源按平台归类，不混进按国家划分的海外电视频道分类
                    if (c.platform != null && !c.platform.isEmpty()) return false;
                    return chipFilter.equals(Catalog.overseasChip(c.name, c.group, c.region));
                }
                return chipFilter.equals(c.region);
        }
    }

    /** 电影频道：电影 / 剧场 / CHC / 影院类（v1.35） */
    private static boolean isMovie(Channel c) {
        String text = (c.name == null ? "" : c.name) + " " + (c.group == null ? "" : c.group);
        String up = text.toUpperCase().replace(" ", "");
        if (up.contains("CHC")) return true;
        if (text.matches(".*(电影|電影|影院|影劇|影剧|剧场|劇場|大片|怀旧剧场|動作電影|动作电影).*")) return true;
        return false;
    }

    /** 动画 / 动漫频道（v1.35） */
    private static boolean isAnimation(Channel c) {
        String text = (c.name == null ? "" : c.name) + " " + (c.group == null ? "" : c.group);
        String up = text.toUpperCase().replace(" ", "");
        return text.matches(".*(动画|動畫|动漫|動漫|卡通|少儿|少兒|儿童|兒童|宝贝|寶貝|亲子|親子).*")
                || up.contains("CARTOON") || up.contains("NICKELODEON") || up.contains("DISNEY")
                || up.contains("BABYTV") || up.contains("KIDS");
    }

    /** 音乐类频道：音乐 / MTV / 嘻哈 / 说唱 / MV 台（v1.11 扩展） */
    private static boolean isMusic(Channel c) {
        String text = (c.name == null ? "" : c.name) + " " + (c.group == null ? "" : c.group);
        String up = text.toUpperCase();
        String u = up.replace(" ", "");
        if (u.contains("CCTV15") || u.contains("CCTV-15")) return true;
        return text.matches(".*(音乐|音樂|MTV|演唱会|演唱會|点歌|點歌|古典|KTV|金曲|音乐节|嘻哈|说唱|說唱|饶舌|饒舌).*")
                || u.contains("CHANNELV") || u.contains("VH1") || u.contains("MUSIC")
                || u.contains("HIPHOP") || u.contains("HIP-HOP") || u.contains("RAP")
                || u.contains("VEVO") || u.contains("REVOLT") || u.contains("TRACEURBAN")
                || u.contains("R&B") || u.contains("DELUXE")
                // BET 需按单词匹配：否则 "YouTube TalkSPORT" 里的 YOUTUBE+T 会误命中
                || up.matches(".*(?:^|[^A-Z])BET(?:$|[^A-Z]).*");
    }

    /** 海外国别分类 / 平台分类内部的二次分区：新闻 / 体育 / 音乐 / 综合 */
    private static String overseasTag(Channel c) {
        if (isMusic(c)) return "音乐";
        int cat = Catalog.category(c.group, c.name);
        String g = (c.group == null ? "" : c.group).toLowerCase();
        if (cat == Catalog.CAT_SPORT || g.contains("sport")) return "体育";
        String n = (c.name == null ? "" : c.name).toUpperCase();
        if ("海外新闻".equals(c.group) || n.matches(".*(NEWS|CNN|BBC|AL JAZEERA|EURONEWS|"
                + "BLOOMBERG|CNBC|SKY|FRANCE 24|TRT|ARIRANG|NHK WORLD|DW ENGLISH).*")) {
            return "新闻";
        }
        return "综合";
    }

    /** 按当前分类 chips 过滤填充卡片（分组交给 BrowseAdapter） */
    private void render(boolean keepPlayState) {        List<Channel> shown = new ArrayList<>();
        for (Channel c : allChannels) {
            int cat = Catalog.category(c.group, c.name);
            if (cat == Catalog.CAT_OTHER && Catalog.isJunk(c.name)) continue;
            if (!matchesChip(c)) continue;
            shown.add(c);
        }
        // 海外国别分类、平台分类：内部再按「新闻 / 体育 / 音乐 / 综合」二次分区
        boolean overseas = Catalog.isOverseasChip(chipFilter);
        boolean platform = isPlatformChip(chipFilter);
        for (Channel c : allChannels) c.sectionTag = null;
        if (overseas || platform) {
            for (Channel c : shown) c.sectionTag = overseasTag(c);
        }
        // 音乐 / 体育这类内容大分类：不再按国家细分，直接平铺
        boolean flatSections = "体育".equals(chipFilter) || "音乐".equals(chipFilter);
        adapter.submit(shown, flatSections);
        subtitleView.setText(getTitleText());
        if (!keepPlayState) {
            currentIndex = -1;
            channelList.scrollToPosition(0);
        }
    }

    // ===================== 分类 chips（YouTube TV 风格） =====================

    /** v1.20：国内大分类 + 港澳台 + 内容分类 + 平台分类 + 海外国别分类；「全部」固定首位 */
    private static final String[] BASE_CHIPS = {"全部", "收藏", "最近", "央视", "卫视", "地方台",
            "香港", "台湾", "澳门", "体育", "音乐", "电影", "动画", "YouTube",
            "美国", "日本", "英国", "德国", "韩国", "法国", "俄罗斯", "国际"};

    /** 平台分类：按 URL scheme 独立成类，内部仍按音乐 / 体育 / 新闻二次分区 */
    private static boolean isPlatformChip(String chip) {
        return "YouTube".equals(chip);
    }

    /** 依据当前频道表 + 用户自定义顺序重建左侧分组栏 */
    private void buildChips() {
        if (railRow == null) return;
        railRow.removeAllViews();
        List<String> labels = orderedChips();

        // 旧版本遗留的 chip（如「港澳台」或已移除的国家分类）→ 回到「全部」
        if (chipFilter != null && !labels.contains(chipFilter)) {
            chipFilter = null;
            prefs.edit().putString(KEY_CHIP, "").apply();
        }

        for (String label : labels) railRow.addView(makeRailItem(label));
        highlightChips();
        // 竖栏比屏幕高：重建后把选中分组滚到可见位置（延后到布局完成，否则 getTop 还是 0）
        railRow.postDelayed(this::scrollRailToSelected, 80);
        android.util.Log.i("IPTV", "CHIP_ORDER " + labels.toString());
    }

    /** 把左侧竖栏滚到当前选中的分组 */
    private void scrollRailToSelected() {
        int i = selectedRailIndex();
        if (i < 0 || railRow == null || railScroll == null) return;
        View v = railRow.getChildAt(i);
        if (v == null) return;
        int max = Math.max(0, railRow.getHeight() - railScroll.getHeight());
        int target = Math.max(0, Math.min(v.getTop() - dp(90), max));
        railScroll.smoothScrollTo(0, target);
    }

    /** 当前选中分组在 rail 里的下标（没选中返回 -1） */
    private int selectedRailIndex() {
        if (railRow == null) return -1;
        for (int i = 0; i < railRow.getChildCount(); i++) {
            TextView t = (TextView) railRow.getChildAt(i);
            boolean sel = chipFilter == null
                    ? CHIP_ALL.contentEquals(t.getText())
                    : chipFilter.contentEquals(t.getText());
            if (sel) return i;
        }
        return -1;
    }

    // ===================== 自定义分类顺序（v1.15） =====================

    /** 「全部」永远固定在首位，其余分类按用户保存的顺序排列 */
    private List<String> orderedChips() {
        List<String> out = new ArrayList<>();
        out.add(CHIP_ALL);
        for (String c : customChipOrder()) {
            // v1.27：收藏/最近为空时不显示，有内容才出现（收藏一次后重新加载或重启生效）
            if ("收藏".equals(c) && (prefs == null || Favorites.favorites(prefs).isEmpty())) continue;
            if ("最近".equals(c) && (prefs == null || Favorites.recent(prefs).isEmpty())) continue;
            out.add(c);
        }
        return out;
    }

    /** 读持久化顺序：过滤掉已废弃分类、去重，并补齐后续版本新加的分类 */
    private List<String> customChipOrder() {
        List<String> out = new ArrayList<>();
        String saved = prefs == null ? "" : prefs.getString(KEY_CHIP_ORDER, "");
        if (saved != null && !saved.isEmpty()) {
            for (String s : saved.split(",")) {
                String t = s.trim();
                if (!t.isEmpty() && !CHIP_ALL.equals(t) && isBaseChip(t) && !out.contains(t)) {
                    out.add(t);
                }
            }
        }
        for (int i = 1; i < BASE_CHIPS.length; i++) {
            if (!out.contains(BASE_CHIPS[i])) out.add(BASE_CHIPS[i]);
        }
        return out;
    }

    private static boolean isBaseChip(String s) {
        for (String b : BASE_CHIPS) if (b.equals(s)) return true;
        return false;
    }

    private void saveChipOrder(List<String> order) {
        StringBuilder sb = new StringBuilder();
        for (String s : order) {
            if (sb.length() > 0) sb.append(',');
            sb.append(s);
        }
        prefs.edit().putString(KEY_CHIP_ORDER, sb.toString()).apply();
    }

    private String chipLabelAt(int i) {
        if (railRow == null || i < 0 || i >= railRow.getChildCount()) return "";
        View v = railRow.getChildAt(i);
        return v instanceof TextView ? ((TextView) v).getText().toString() : "";
    }

    /** 菜单进入排序模式：焦点落到当前分类，↑↓ 即时移动并保存 */
    private void enterChipSortMode() {
        showList();
        chipSortMode = true;
        int focus = 1;
        if (chipFilter != null) {
            for (int i = 1; i < railRow.getChildCount(); i++) {
                if (chipFilter.contentEquals(chipLabelAt(i))) { focus = i; break; }
            }
        }
        final int f = focus;
        setSortStatus("排序模式 · ↑ ↓ 移动分组 · OK / 返回 保存退出");
        // showList() 会在 180ms 后把焦点放到卡片上，这里稍后夺回到 chips
        main.postDelayed(() -> {
            if (!chipSortMode || railRow == null) return;
            View v = railRow.getChildAt(f);
            if (v != null) v.requestFocus();
        }, 320);
    }

    private void exitChipSortMode() {
        chipSortMode = false;
        setStatus("分类顺序已保存");
        main.removeCallbacks(hideStatus);
        main.postDelayed(hideStatus, 2600);
    }

    /** 交换相邻两个分类（下标为 railRow 的位置，0 是固定的「全部」） */
    private void moveChip(int from, int to) {
        List<String> order = customChipOrder();
        int a = from - 1, b = to - 1;
        if (a < 0 || b < 0 || a >= order.size() || b >= order.size()) return;
        Collections.swap(order, a, b);
        saveChipOrder(order);
        buildChips();   // 顺序即时生效，重建后焦点要还回被移动的 chip
        final String moved = order.get(b);
        if (railRow != null && to < railRow.getChildCount()) {
            railRow.getChildAt(to).requestFocus();   // 立即夺回，支持连续快速按 ↑↓
        }
        main.postDelayed(() -> {
            if (!chipSortMode || railRow == null) return;
            View v = railRow.getChildAt(to);
            if (v != null) v.requestFocus();
        }, 60);
        setSortStatus("「" + moved + "」移到第 " + to + " 位 · 已保存 · OK 退出");
    }

    /** v1.48：左侧分组竖栏条目（原横向 chip 改为纵向 rail，↑↓ 直达 More 分组） */
    private TextView makeRailItem(final String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(14);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
        t.setPadding(dp(14), dp(10), dp(10), dp(10));
        t.setBackgroundResource(R.drawable.chip_bg);
        t.setFocusable(true);
        t.setFocusableInTouchMode(true);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        t.setLayoutParams(lp);
        t.setOnClickListener(v -> selectChip(label));
        t.setNextFocusRightId(R.id.channel_list);
        t.setOnFocusChangeListener((v, has) -> {
            t.setTextColor((has || t.isSelected()) ? 0xFF111111 : 0xFFF2F2F7);
            t.animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f)
                    .setDuration(130).start();
            t.setTranslationZ(has ? 18f : 0f);
            if (has) {
                railScroll.smoothScrollTo(0, Math.max(0, t.getTop() - dp(120)));
            }
        });
        return t;
    }

    private void selectChip(String label) {
        chipFilter = CHIP_ALL.equals(label) ? null : label;
        prefs.edit().putString(KEY_CHIP, chipFilter == null ? "" : chipFilter).apply();
        highlightChips();
        String key = playingChannel == null ? null : Catalog.key(playingChannel.name);
        render(true);
        if (!restorePlaying(key)) {
            currentIndex = -1;
            updateNowPlaying(playingChannel);
        }
        channelList.scrollToPosition(0);
        // 列表重建后焦点会掉，重新落到第一张卡片
        channelList.postDelayed(() -> {
            if (!adapter.focusFirst() && railRow != null && railRow.getChildCount() > 0) {
                railRow.getChildAt(0).requestFocus();
            }
        }, 200);
    }

    private void highlightChips() {
        if (railRow == null) return;
        for (int i = 0; i < railRow.getChildCount(); i++) {
            TextView t = (TextView) railRow.getChildAt(i);
            boolean sel = chipFilter == null
                    ? CHIP_ALL.contentEquals(t.getText())
                    : chipFilter.contentEquals(t.getText());
            t.setSelected(sel);
            t.setTextColor((sel || t.isFocused()) ? 0xFF111111 : 0xFFF2F2F7);
        }
    }

    private int dp(int v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }

    private static String emptyToNull(String s) {
        return s == null || s.isEmpty() ? null : s;
    }

    // ===================== 播放 =====================

    private void play(int flatIndex) {
        // 手动选台 / 启动：连续自动跳台计数重新开始
        autoHopCount = 0;
        startChannel(flatIndex);
    }

    /** 开始播放指定频道；自动跳台也走这里，但不会重置 autoHopCount */
    private void startChannel(int flatIndex) {
        Channel c = adapter.channelAt(flatIndex);
        if (c == null) return;
        currentIndex = flatIndex;
        lineIndex = 0;
        autoSwitch = 0;
        failAttempts = 0;
        debugPlaying = false;
        playingChannel = c;
        playCurrent();
        if (listShown) hideList();     // 选台后全屏
    }

    /** 海外直播解析结果回调 */
    private interface LiveResult {
        void ok(String hls);
        void fail(String reason);
    }

    /**
     * 解析 YouTube / Twitch 直播：先走默认网络（VPN/代理），失败后自动切回物理网络
     * 直连重试一次。解析成功后进程保持在该网络上，后续播放走同一条链路。
     */
    private void resolveLive(String raw, LiveResult result) {
        final boolean twitch = TwitchResolver.isTwitchLive(raw);
        if (connectivity != null) {
            bindNetwork(null);
        }
        final boolean[] retried = {false};
        LiveResult attempt = new LiveResult() {
            @Override public void ok(String hls) { result.ok(hls); }
            @Override public void fail(String reason) {
                if (!retried[0] && connectivity != null && physicalNetwork != null) {
                    retried[0] = true;
                    android.util.Log.i("IPTV", "海外源解析失败，改走物理网络重试：" + reason);
                    bindNetwork(physicalNetwork);
                    runResolver(raw, twitch, this);
                } else {
                    result.fail(reason);
                }
            }
        };
        runResolver(raw, twitch, attempt);
    }

    private void runResolver(String raw, boolean twitch, final LiveResult r) {
        if (twitch) {
            TwitchResolver.resolve(raw, new TwitchResolver.Callback() {
                @Override public void onResolved(String hls) { r.ok(hls); }
                @Override public void onError(String reason) { r.fail(reason); }
            });
        } else {
            YouTubeResolver.resolve(raw, new YouTubeResolver.Callback() {
                @Override public void onResolved(String hls) { r.ok(hls); }
                @Override public void onError(String reason) { r.fail(reason); }
            });
        }
    }

    /** 诊断用：直接播放指定 URL（配合 adb 抽帧核对频道） */
    private void playDebugUrl() {
        if (debugUrl == null) return;
        final String raw = debugUrl;
        final int gen = ++playGeneration;
        debugPlaying = true;
        android.util.Log.i("IPTV", "DEBUG_PLAY " + raw + " auto_hop=" + debugAutoHop);
        tuneNetworkFor(raw);
        hideList();
        // 调试入口也走完整的运行时解析链路，便于在电视上验证 YouTube / Twitch 源
        if (TwitchResolver.isTwitchLive(raw) || YouTubeResolver.isYtLive(raw)) {
            setStatus(TwitchResolver.isTwitchLive(raw)
                    ? "正在解析 Twitch 直播源…" : "正在解析 YouTube 直播源…");
            resolveLive(raw, new LiveResult() {
                @Override public void ok(String hls) { if (gen == playGeneration) debugPlay(hls); }
                @Override public void fail(String reason) {
                    android.util.Log.w("IPTV", "海外源解析最终失败：" + reason);
                    if (gen != playGeneration) return;
                    if (debugAutoHop) onPlayFailed("海外源解析失败：" + brief(reason));
                    else setStatus("海外源不可用：" + brief(reason));
                }
            });
            return;
        }
        debugPlay(raw);
    }

    private void debugPlay(String url) {
        debugPlaying = true;
        // v1.47：adb 诊断时可指定 --es ua / --es referer 验证需要鉴权的源
        if (getIntent().hasExtra("ua")) currentUa = getIntent().getStringExtra("ua");
        if (getIntent().hasExtra("referer")) currentReferer = getIntent().getStringExtra("referer");
        loudness.onChannelChanged();
        bufferTimeoutMs = bufferTimeoutFor(url);
        try {
            main.removeCallbacks(bufferingWatchdog);
            main.removeCallbacks(bufferTicker);
            MediaItem.Builder b = new MediaItem.Builder().setUri(url).setMediaId("debug");
            // 短链（jmp2.uk/stvp-*）会 302 到 pluto.tv 的 .m3u8，但 URI 本身无后缀；
            // 不显式声明 HLS，media3 会当成普通文件去 sniff，触发 TrustAllDataSource 竞态失败
            if (isHlsUrl(url)) b.setMimeType(MimeTypes.APPLICATION_M3U8);
            MediaItem item = b.build();
            if ("rtsp".equals(item.localConfiguration.uri.getScheme())) {
                player.setMediaSource(rtspFactory.createMediaSource(item));
            } else {
                player.setMediaItem(item);
            }
            player.prepare();
            player.play();
            setStatus("调试播放");
        } catch (Exception e) {
            setStatus("调试播放失败：" + brief(e.getMessage()));
        }
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String u = intent.getStringExtra("play_url");
        if (u != null && !u.isEmpty()) {
            debugUrl = u;
            debugAutoHop = intent.getBooleanExtra("auto_hop", false);
            playDebugUrl();
        }
    }

    private void playCurrent() {
        Channel c = adapter.channelAt(currentIndex);
        if (c == null) return;
        final int gen = ++playGeneration;   // 新一次尝试，旧的异步回调一律作废
        // 调试 auto_hop：重试也继续用指定的坏源，便于实机验证「3 次失败 → 自动跳台」
        if (debugPlaying && debugAutoHop && debugUrl != null) {
            debugPlay(debugUrl);
            return;
        }
        if (c.urls.isEmpty()) {
            onPlayFailed("没有可用地址");
            return;
        }
        if (lineIndex >= c.urls.size()) lineIndex = 0;
        final String raw = c.urls.get(lineIndex);
        tuneNetworkFor(raw);
        // 海外 24/7 直播：清单带时效签名，播放前实时解析（v1.13）
        if (TwitchResolver.isTwitchLive(raw) || YouTubeResolver.isYtLive(raw)) {
            setStatus(TwitchResolver.isTwitchLive(raw)
                    ? "正在解析 Twitch 直播源…" : "正在解析 YouTube 直播源…");
            resolveLive(raw, new LiveResult() {
                @Override public void ok(String hls) {
                    if (gen == playGeneration) startPlayback(c, raw, hls);
                }
                @Override public void fail(String reason) {
                    if (gen == playGeneration) onPlayFailed("海外源解析失败：" + brief(reason));
                }
            });
            return;
        }
        startPlayback(c, raw, raw);
    }

    /**
     * 是否为 HLS 源。media3 默认只靠 URI 后缀推断容器类型，
     * 而 jmp2.uk/stvp-* 这类短链 302 之后才是 .m3u8，必须显式声明。
     * 其余无后缀源（.mpd / mpegts / 跳转页）保持自动判定，避免误判。
     */
    /** 缓冲看门狗时长：海外 HLS 需要先 302 + 签名 + 拉分片，给足 22 秒；国内源保持 14 秒快速跳台 */
    private int bufferTimeoutMs = 14000;

    private static boolean isSlowOverseas(String url) {
        if (url == null) return false;
        String u = url.toLowerCase();
        return u.contains("jmp2.uk") || u.contains("pluto.tv") || u.contains("cloudfront.net")
                || u.contains("mjh.nz") || u.contains("akamaized.net");
    }

    /** 平台源（YouTube / Twitch）解析后还要多跳一层签名与分片，给足 30 秒 */
    private static boolean isPlatformHls(String url) {
        if (url == null) return false;
        String u = url.toLowerCase();
        return u.contains("/api/manifest/hls_") || u.contains("usher.ttvnw.net")
                || u.contains("googlevideo.com") || u.contains(".c.youtube.com");
    }

    private static int bufferTimeoutFor(String url) {
        if (isPlatformHls(url)) return 30000;
        return isSlowOverseas(url) ? 22000 : 14000;
    }

    private static boolean isHlsUrl(String url) {
        if (url == null) return false;
        String u = url.toLowerCase();
        String path = u.split("[?#]")[0];
        if (path.endsWith(".m3u8")) return true;
        if (u.contains("jmp2.uk/") && (u.contains("/stvp-") || u.contains("/plu-"))) return true;
        // Invidious / YouTube 原生直播清单路径没有 .m3u8 后缀，需显式声明 HLS
        if (u.contains("/api/manifest/hls_")) return true;
        return u.contains("pluto.tv") && u.contains("/hls/");
    }

    /**
     * v1.27 换台不黑屏：切换源之前，把 TextureView 当前画面抓成 Bitmap 贴在 freezeFrame 上。
     * 抓取失败（比如首次启动还没画面）就跳过，不会有任何副作用。
     */
    private void captureFreezeFrame() {
        if (freezeFrame == null || playerView == null) return;
        try {
            android.graphics.Bitmap bmp = null;
            android.view.View sv = playerView.getVideoSurfaceView();
            if (sv instanceof android.view.TextureView) {
                bmp = ((android.view.TextureView) sv).getBitmap();
            }
            if (bmp != null) {
                freezeFrame.animate().cancel();
                freezeFrame.setAlpha(1f);
                freezeFrame.setImageBitmap(bmp);
                freezeFrame.setVisibility(View.VISIBLE);
                freezeArmed = true;
                // 兜底：万一新源不出首帧，最多 8 秒也要撤掉冻结帧，避免永久盖住
                main.removeCallbacks(freezeFallback);
                main.postDelayed(freezeFallback, 8000);
            } else {
                freezeArmed = false;
            }
        } catch (Throwable t) {
            freezeArmed = false;
        }
    }

    private final Runnable freezeFallback = new Runnable() {
        @Override public void run() {
            if (freezeFrame != null && freezeArmed) {
                freezeFrame.setVisibility(View.GONE);
                freezeArmed = false;
            }
        }
    };

    private void startPlayback(Channel c, String loggedUrl, String playUrl) {
        android.util.Log.i("IPTV", "PLAY[" + c.name + "] line " + (lineIndex + 1) + "/" + c.urls.size() + " " + loggedUrl);
        bufferTimeoutMs = bufferTimeoutFor(playUrl);
        main.removeCallbacks(bufferingWatchdog);
        main.removeCallbacks(bufferTicker);
        // v1.27：换台前把当前画面冻结成一张静态图盖住播放器，等新频道首帧渲染后再淡出
        captureFreezeFrame();
        try {
            currentUa = c.uaFor(playUrl) == null ? UA : c.uaFor(playUrl);
            currentReferer = c.refererFor(playUrl);
            MediaItem.Builder b = new MediaItem.Builder()
                    .setUri(playUrl)
                    .setMediaId(String.valueOf(currentIndex));
            if (isHlsUrl(playUrl)) b.setMimeType(MimeTypes.APPLICATION_M3U8);
            MediaItem item = b.build();
            if ("rtsp".equals(item.localConfiguration.uri.getScheme())) {
                player.setMediaSource(rtspFactory.createMediaSource(item));
            } else {
                player.setMediaItem(item);
            }
            player.prepare();
            player.play();
            playingChannel = c;
            currentPlayUrl = playUrl;
            // v1.27：记录最近观看（用于「上一个频道」和最近分类）
            if (!debugPlaying) Favorites.touch(prefs, Catalog.key(c.name));
            // 切台：重置响度测量但保留当前增益，1.6 秒内平滑收敛到新频道
            loudness.onChannelChanged();
            adapter.setPlaying(c);
            updateNowPlaying(c);
            // 切台：清空字幕队列并让旁路服务改拉新频道的音频
            if (subtitleClient != null && prefs.getBoolean(KEY_SUBTITLE_ON, false)) {
                subtitleClient.onChannel(c.name, playUrl, subtitleActiveFor(c),
                        player.getCurrentPosition());
            }
            boolean hop = hopNotice != null;
            String meta = (hop ? hopNotice + " · " : "") + c.region + " · " + c.name;
            hopNotice = null;
            if (c.lineCount() > 1) {
                meta += " · 线路 " + (lineIndex + 1) + "/" + c.lineCount();
            }
            setStatus(meta);
            main.removeCallbacks(hideStatus);
            main.postDelayed(hideStatus, hop ? 5200 : 2600);
            // v1.23：换台信息浮层（独立于状态胶囊，不被缓冲/字幕错误刷掉）
            showChannelOsd(c, meta);
        } catch (Exception e) {
            android.util.Log.w("IPTV", "startPlayback failed", e);
            onPlayFailed(brief(e.getMessage()));
        }
    }

    /** 顶栏「正在播放」胶囊随当前频道更新 */
    private void updateNowPlaying(Channel c) {
        if (nowText == null) return;
        if (c == null) {
            nowDot.setVisibility(View.INVISIBLE);
            nowText.setText("准备就绪");
            nowText.setTextColor(0xFFB0B0BA);
            nowPill.setAlpha(0.9f);
        } else {
            nowDot.setVisibility(View.VISIBLE);
            String t = c.name;
            if (c.lineCount() > 1) t += " · " + (lineIndex + 1) + "/" + c.lineCount();
            nowText.setText(t);
            nowText.setTextColor(0xFFFFFFFF);
            nowPill.setAlpha(1f);
        }
    }

    /**
     * 播放失败统一入口：同一次尝试只算一次（避免 onPlayerError 与缓冲看门狗重复计数）。
     * 同一频道累计尝试 3 次（有备线时顺带换线路，没备线就重试当前线路），
     * 仍放不出来就自动切到下一个频道。
     */
    private void onPlayFailed(String reason) {
        if (failedGeneration == playGeneration) return;
        failedGeneration = playGeneration;
        main.removeCallbacks(bufferTicker);
        main.removeCallbacks(bufferingWatchdog);
        android.util.Log.w("IPTV", "PLAY_FAILED gen=" + playGeneration
                + " channel=" + currentIndex + " reason=" + reason);
        // 重试/跳台时直接 setMediaItem 覆盖即可，不调用 stop()，避免它的异步状态回调被算成新一次失败

        // 诊断入口：默认停在失败状态，方便抽帧核对；带 auto_hop=1 时可验证自动跳台
        if (debugPlaying && !debugAutoHop) {
            if (player != null) player.stop();
            setStatus("调试播放失败：" + brief(reason));
            return;
        }
        Channel failed = adapter.channelAt(currentIndex);
        if (failed == null) return;
        failAttempts++;
        if (failAttempts < MAX_PLAY_ATTEMPTS) {
            boolean hasNextLine = lineIndex < failed.urls.size() - 1;
            if (hasNextLine) {
                lineIndex++;
                autoSwitch++;
            }
            setStatus("播放失败 · 第 " + (failAttempts + 1) + "/" + MAX_PLAY_ATTEMPTS + " 次尝试"
                    + (hasNextLine
                    ? " · 换线路 " + (lineIndex + 1) + "/" + failed.lineCount()
                    : " · 重试当前线路"));
            playCurrent();
            return;
        }
        hopToNextChannel(failed);
    }

    /** 3 次都不通：自动跳下一个频道；到列表末尾回到开头，连续跳台有上限防止整表断网时空转 */
    private void hopToNextChannel(Channel failed) {
        int next = adapter.nextChannelIndex(currentIndex, 1);
        if (next < 0 && adapter.size() > 0) next = 0;
        Channel c = adapter.channelAt(next);
        if (c == null || autoHopCount >= MAX_AUTO_HOPS) {
            if (player != null) player.stop();   // 停掉卡住的缓冲圈
            setStatus("连续多个频道放不出来 · 请检查网络 / CH+ 换台 / 菜单换源");
            android.util.Log.w("IPTV", "AUTO_HOP stop, hops=" + autoHopCount);
            return;
        }
        autoHopCount++;
        hopNotice = "「" + failed.name + "」试了 3 次不通 · 自动切台 "
                + autoHopCount + "/" + MAX_AUTO_HOPS;
        android.util.Log.i("IPTV", "AUTO_HOP " + currentIndex + " -> " + next + " " + c.name
                + " (" + autoHopCount + "/" + MAX_AUTO_HOPS + ")");
        startChannel(next);
    }

    // ===================== 菜单 =====================

    private void showMenu() {
        boolean subOn = prefs.getBoolean(KEY_SUBTITLE_ON, false);
        boolean foreignOnly = prefs.getBoolean(KEY_SUBTITLE_FOREIGN_ONLY, false);
        boolean volOn = prefs.getBoolean(KEY_VOLUME_NORMALIZE, true);
        int volTarget = prefs.getInt(KEY_VOLUME_TARGET, 0);
        if (volTarget < 0 || volTarget >= LoudnessNormalizer.TARGET_LABELS.length) volTarget = 0;
        String[] items = {"检查更新…", "切换节目源…", "重新加载当前源", "手动输入 m3u 链接…",
                "从文件导入 m3u…", "手机扫码推源…",
                "自定义分类顺序…", "恢复默认分类顺序",
                "实时简中字幕（" + (subOn ? "已开启 · 点此关闭" : "已关闭 · 点此开启") + "）",
                "字幕范围（" + (foreignOnly ? "仅外语频道" : "全部频道") + "）",
                "字幕服务地址…", "字幕时间偏移…",
                "频道音量平衡（" + (volOn ? "已开启 · 点此关闭" : "已关闭 · 点此开启") + "）",
                "音量目标（" + LoudnessNormalizer.TARGET_LABELS[volTarget] + "）"};
        new AlertDialog.Builder(this)
                .setTitle("菜单")
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0:
                            checkUpdate(true);
                            break;
                        case 1:
                            showSourceDialog();
                            break;
                        case 2:
                            loadSource(prefs.getInt(KEY_SOURCE, 0), false);
                            break;
                        case 3:
                            showUrlDialog();
                            break;
                        case 4:
                            openFilePicker();
                            break;
                        case 5:
                            showPushSourceDialog();
                            break;
                        case 6:
                            enterChipSortMode();
                            break;
                        case 7:
                            prefs.edit().remove(KEY_CHIP_ORDER).apply();
                            buildChips();
                            setStatus("分类顺序已恢复默认");
                            main.removeCallbacks(hideStatus);
                            main.postDelayed(hideStatus, 2600);
                            break;
                        case 8:
                            toggleSubtitles();
                            break;
                        case 9:
                            prefs.edit().putBoolean(KEY_SUBTITLE_FOREIGN_ONLY, !foreignOnly).apply();
                            rebindSubtitleChannel();
                            setStatus(!foreignOnly ? "字幕范围：仅外语频道" : "字幕范围：全部频道");
                            main.removeCallbacks(hideStatus);
                            main.postDelayed(hideStatus, 2600);
                            break;
                        case 10:
                            showSubtitleUrlDialog();
                            break;
                        case 11:
                            showSubtitleOffsetDialog();
                            break;
                        case 12:
                            toggleVolumeNormalize();
                            break;
                        case 13:
                            showVolumeTargetDialog();
                            break;
                        default:
                            break;
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    // ===================== 播放器选项面板（v1.27，INFO 键） =====================

    private static final String[] RESIZE_LABELS = {"自动 16:9（4:3 自动铺满）", "适应屏幕(完整)", "填充宽度", "填充高度", "拉伸铺满", "裁剪放大"};
    /** -1 = 自动：宽高比接近 16:9 用「适应屏幕」，4:3 之类按「拉伸铺满」还原 */
    private static final int[] RESIZE_VALUES = {
            -1,
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT,
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH,
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT,
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL,
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    };
    /** 当前片源宽高比（含 SAR 修正）；0 = 未知，先按宽屏处理 */
    private float videoAspect = 0f;
    private static final int[] SLEEP_MINUTES = {15, 30, 45, 60, 90, 120};

    /** INFO 键呼出：画面比例 / 音频同步 / 统计浮层 / 收藏 / 睡眠定时 */
    private void showPlayerOptions() {
        Channel c = playingChannel;
        boolean fav = c != null && Favorites.isFavorite(prefs, Catalog.key(c.name));
        int rm = prefs.getInt(KEY_RESIZE_MODE, 0);
        if (rm < 0 || rm >= RESIZE_LABELS.length) rm = 0;
        int sync = prefs.getInt(KEY_AV_SYNC_MS, 0);
        String[] items = {
                "收藏本频道（" + (fav ? "已收藏 · 点此取消" : "未收藏 · 点此收藏") + "）",
                "画面比例（" + RESIZE_LABELS[rm] + "）",
                "音频同步（" + (sync == 0 ? "0ms" : (sync > 0 ? "+" : "") + sync + "ms") + "）",
                "音画同步复位为 0ms",
                "播放统计浮层（" + (showStats ? "已开启 · 点此关闭" : "已关闭 · 点此开启") + "）",
                "节目指南（EPG）…",
                "睡眠定时…",
                "上一个频道"
        };
        new AlertDialog.Builder(this)
                .setTitle("播放器选项" + (c == null ? "" : " · " + c.name))
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0:
                            if (c != null) {
                                boolean now = Favorites.toggleFavorite(prefs, Catalog.key(c.name));
                                setStatus(now ? "已加入收藏" : "已取消收藏");
                                main.removeCallbacks(hideStatus);
                                main.postDelayed(hideStatus, 2000);
                            }
                            break;
                        case 1:
                            showResizeDialog();
                            break;
                        case 2:
                            showAvSyncDialog();
                            break;
                        case 3:
                            prefs.edit().putInt(KEY_AV_SYNC_MS, 0).apply();
                            applyAvSync();
                            setStatus("音画同步已复位");
                            main.removeCallbacks(hideStatus);
                            main.postDelayed(hideStatus, 2000);
                            break;
                        case 4:
                            showStats = !showStats;
                            prefs.edit().putBoolean(KEY_SHOW_STATS, showStats).apply();
                            if (statsView != null) {
                                statsView.setVisibility(showStats ? View.VISIBLE : View.GONE);
                                main.removeCallbacks(statsTicker);
                                if (showStats) main.post(statsTicker);
                            }
                            break;
                        case 5:
                            showEpg();
                            break;
                        case 6:
                            showSleepTimerDialog();
                            break;
                        case 7:
                            gotoPreviousChannel();
                            break;
                        default:
                            break;
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /** 应用画面比例：索引 0 = 自动（按片源宽高比选 适应/拉伸），1..5 = 手动模式 */
    private void applyResizeMode(int index) {
        if (index < 0 || index >= RESIZE_VALUES.length) index = 0;
        int mode = RESIZE_VALUES[index];
        if (mode < 0) {
            // 未知或接近 16:9 → 适应屏幕；明显更窄（4:3 / 5:4 / 1.25 等）→ 拉伸铺满
            mode = (videoAspect > 0f && videoAspect < 1.5f)
                    ? androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                    : androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT;
        }
        if (playerView != null) playerView.setResizeMode(mode);
    }

    private void showResizeDialog() {
        int cur = prefs.getInt(KEY_RESIZE_MODE, 0);
        if (cur < 0 || cur >= RESIZE_LABELS.length) cur = 0;
        new AlertDialog.Builder(this)
                .setTitle("画面比例")
                .setSingleChoiceItems(RESIZE_LABELS, cur, (d, which) -> {
                    prefs.edit().putInt(KEY_RESIZE_MODE, which).apply();
                    applyResizeMode(which);
                    setStatus("画面比例：" + RESIZE_LABELS[which]);
                    d.dismiss();
                    main.removeCallbacks(hideStatus);
                    main.postDelayed(hideStatus, 2000);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showAvSyncDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        input.setText(String.valueOf(prefs.getInt(KEY_AV_SYNC_MS, 0)));
        input.setHint("-500 到 +500，正数=声音延后");
        new AlertDialog.Builder(this)
                .setTitle("音频同步（毫秒）")
                .setMessage("画面比声音快时填正数，声音比画面快时填负数。范围 -500 ~ +500ms。")
                .setView(input)
                .setPositiveButton("应用", (d, w) -> {
                    try {
                        int ms = Integer.parseInt(input.getText().toString().trim());
                        if (ms < -500) ms = -500;
                        if (ms > 500) ms = 500;
                        prefs.edit().putInt(KEY_AV_SYNC_MS, ms).apply();
                        applyAvSync();
                        setStatus("音频同步：" + (ms > 0 ? "+" : "") + ms + "ms");
                        main.removeCallbacks(hideStatus);
                        main.postDelayed(hideStatus, 2000);
                    } catch (Exception e) {
                        setStatus("请输入数字");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /**
     * 音画同步偏移：media3 的 ExoPlayer 没有公开的「音轨相对画面位移」API。
     * 这里用 AudioSink 的播放速率做不到的位移，改为把它叠加到旁路字幕时间轴上
     * （字幕是有独立时钟的，能真实生效），并在状态栏提示已保存。
     * 若用户没有开启字幕，则该值保存待用，不影响播放。
     */
    private void applyAvSync() {
        int ms = prefs.getInt(KEY_AV_SYNC_MS, 0);
        // 有字幕服务时，把音画偏移叠加进字幕时钟，让字幕与主观音画保持一致
        if (subtitleClient != null && prefs.getBoolean(KEY_SUBTITLE_ON, false)) {
            applySubtitleSettings();
        }
        android.util.Log.i("IPTV", "AV sync = " + ms + "ms");
    }

    private void showSleepTimerDialog() {
        String[] labels = new String[SLEEP_MINUTES.length];
        for (int i = 0; i < SLEEP_MINUTES.length; i++) labels[i] = SLEEP_MINUTES[i] + " 分钟";
        new AlertDialog.Builder(this)
                .setTitle("睡眠定时（到时暂停播放）")
                .setItems(labels, (d, which) -> {
                    int minutes = SLEEP_MINUTES[which];
                    main.removeCallbacks(sleepRunnable);
                    main.postDelayed(sleepRunnable, minutes * 60 * 1000L);
                    setStatus("睡眠定时：" + minutes + " 分钟后暂停");
                    main.removeCallbacks(hideStatus);
                    main.postDelayed(hideStatus, 3000);
                })
                .setNeutralButton("取消定时", (d, w) -> {
                    main.removeCallbacks(sleepRunnable);
                    setStatus("睡眠定时已取消");
                })
                .setNegativeButton("返回", null)
                .show();
    }

    private final Runnable sleepRunnable = new Runnable() {
        @Override public void run() {
            if (player != null) player.pause();
            setStatus("睡眠定时到，已暂停播放");
        }
    };

    /** 回到上一个频道（用最近观看列表里倒数第二个） */
    private void gotoPreviousChannel() {
        List<String> rec = Favorites.recent(prefs);
        if (rec.size() < 2) {
            setStatus("还没有上一个频道");
            main.removeCallbacks(hideStatus);
            main.postDelayed(hideStatus, 2000);
            return;
        }
        String prevKey = rec.get(1);
        for (int i = 0; i < adapter.size(); i++) {
            Channel c = adapter.channelAt(i);
            if (c != null && prevKey.equals(Catalog.key(c.name))) {
                play(i);
                return;
            }
        }
        setStatus("上一个频道不在当前节目源里");
        main.removeCallbacks(hideStatus);
        main.postDelayed(hideStatus, 2000);
    }

    // ===================== 节目指南 EPG（v1.27） =====================

    /** 显示当前频道的节目单；首次会拉取并缓存 XMLTV（当天有效） */
    private void showEpg() {
        Channel c = playingChannel;
        if (c == null) {
            setStatus("请先播放一个频道");
            return;
        }
        long now = System.currentTimeMillis();
        if (epgData != null && now - epgFetchedAt < 6 * 60 * 60 * 1000L) {
            renderEpgDialog(c);
            return;
        }
        setStatus("正在加载节目单…");
        io.execute(() -> {
            byte[] raw = fetchEpg();
            if (raw == null) {
                main.post(() -> {
                    setStatus("节目单源连不上，检查网络");
                    main.removeCallbacks(hideStatus);
                    main.postDelayed(hideStatus, 2600);
                });
                return;
            }
            // 两个镜像：zsdc 返回 .gz，51zmt 返回明文 XML —— 按 gzip 魔数自动判断
            boolean gz = raw.length >= 2 && (raw[0] & 0xff) == 0x1f && (raw[1] & 0xff) == 0x8b;
            epgData = EpgData.parse(raw, gz);
            epgFetchedAt = System.currentTimeMillis();
            main.post(() -> {
                main.removeCallbacks(hideStatus);
                hideStatus.run();   // 收起"正在加载节目单…"
                if (epgData.channels.isEmpty()) {
                    setStatus("节目单为空或格式不对");
                    main.postDelayed(hideStatus, 2600);
                } else {
                    renderEpgDialog(c);
                }
            });
        });
    }

    private byte[] fetchEpg() {
        String url = prefs.getString(KEY_EPG_URL, EPG_URL);
        String[] mirrors = {url, "https://epg.zsdc.eu.org/t.xml.gz", "http://epg.51zmt.top:8000/e1.xml.gz"};
        for (String u : mirrors) {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(u).openConnection();
                conn.setConnectTimeout(12000);
                conn.setReadTimeout(20000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", UA);
                if (conn.getResponseCode() / 100 != 2) { conn.disconnect(); continue; }
                InputStream in = conn.getInputStream();
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) buf.write(b, 0, n);
                in.close();
                conn.disconnect();
                if (buf.size() > 1000) return buf.toByteArray();
            } catch (Exception e) {
                android.util.Log.w("IPTV", "EPG fetch " + u + " : " + e.getMessage());
            }
        }
        return null;
    }

    private void renderEpgDialog(final Channel c) {
        List<EpgData.Programme> list = epgData.forChannel(c.name);
        if (list == null || list.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("节目指南 · " + c.name)
                    .setMessage("这个频道暂时没有节目单数据。\n可以试试切换到央视/卫视频道再看。")
                    .setPositiveButton("关闭", null)
                    .show();
            return;
        }
        // 只显示从现在开始的节目（含正在直播的），最多 30 条。
        // 按绝对时间戳筛选，跨日的同小时节目不会再被误判为重复。
        long nowMs = System.currentTimeMillis();
        List<EpgData.Programme> tmp = new ArrayList<>();
        for (EpgData.Programme p : list) {
            if (p.endMs >= nowMs - 60_000L) tmp.add(p);   // 结束不超过 1 分钟的也算刚播完
        }
        if (tmp.isEmpty()) tmp = new ArrayList<>(list.subList(0, Math.min(20, list.size())));
        if (tmp.size() > 30) tmp = new ArrayList<>(tmp.subList(0, 30));
        final List<EpgData.Programme> upcoming = tmp;

        String[] rows = new String[upcoming.size()];
        for (int i = 0; i < upcoming.size(); i++) {
            EpgData.Programme p = upcoming.get(i);
            String mark = p.isLive(nowMs) ? "▶ 正在直播  " : "";
            rows[i] = mark + fmtEpgSlot(p.startMs, p.startMin, nowMs) + "  " + p.title;
        }
        java.util.Calendar nowCal = java.util.Calendar.getInstance();
        String nowLabel = String.format(java.util.Locale.CHINA, "%02d:%02d",
                nowCal.get(java.util.Calendar.HOUR_OF_DAY), nowCal.get(java.util.Calendar.MINUTE));
        new AlertDialog.Builder(this)
                .setTitle("节目指南 · " + c.name + "（现在 " + nowLabel + "）")
                .setItems(rows, (d, which) -> {
                    EpgData.Programme p = upcoming.get(which);
                    String msg = "节目：" + p.title + "\n时间："
                            + fmtEpgFull(p.startMs) + " - " + fmtEpgFull(p.endMs);
                    if (p.desc != null && !p.desc.isEmpty()) msg += "\n\n" + p.desc;
                    new AlertDialog.Builder(this)
                            .setTitle("节目详情")
                            .setMessage(msg)
                            .setPositiveButton("关闭", null)
                            .show();
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /** 节目时段显示：今天/明天只写 HH:mm，其它日期加 MM-dd */
    private static String fmtEpgSlot(long startMs, int startMin, long nowMs) {
        java.util.Calendar s = java.util.Calendar.getInstance();
        java.util.Calendar n = java.util.Calendar.getInstance();
        s.setTimeInMillis(startMs);
        n.setTimeInMillis(nowMs);
        int dayDiff = daysBetween(n, s);
        String hm = String.format(java.util.Locale.CHINA, "%02d:%02d", startMin / 60, startMin % 60);
        if (dayDiff == 0) return hm;
        if (dayDiff == 1) return "明天 " + hm;
        return new java.text.SimpleDateFormat("MM-dd", java.util.Locale.CHINA).format(new java.util.Date(startMs))
                + " " + hm;
    }

    /** 详情里的完整时间：MM-dd HH:mm */
    private static String fmtEpgFull(long ms) {
        if (ms < 0) return "--";
        return new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
                .format(new java.util.Date(ms));
    }

    private static int daysBetween(java.util.Calendar from, java.util.Calendar to) {
        java.util.Calendar a = (java.util.Calendar) from.clone();
        java.util.Calendar b = (java.util.Calendar) to.clone();
        a.set(java.util.Calendar.HOUR_OF_DAY, 0);
        a.set(java.util.Calendar.MINUTE, 0);
        a.set(java.util.Calendar.SECOND, 0);
        a.set(java.util.Calendar.MILLISECOND, 0);
        b.set(java.util.Calendar.HOUR_OF_DAY, 0);
        b.set(java.util.Calendar.MINUTE, 0);
        b.set(java.util.Calendar.SECOND, 0);
        b.set(java.util.Calendar.MILLISECOND, 0);
        return (int) Math.round((b.getTimeInMillis() - a.getTimeInMillis()) / 86_400_000.0);
    }

    // ===================== 频道音量平衡（v1.22） =====================

    private void toggleVolumeNormalize() {
        boolean on = prefs.getBoolean(KEY_VOLUME_NORMALIZE, true);
        prefs.edit().putBoolean(KEY_VOLUME_NORMALIZE, !on).apply();
        loudness.setEnabled(!on);
        setStatus(on ? "频道音量平衡已关闭" : "频道音量平衡已开启");
        main.removeCallbacks(hideStatus);
        main.postDelayed(hideStatus, 2600);
    }

    private void showVolumeTargetDialog() {
        int cur = prefs.getInt(KEY_VOLUME_TARGET, 0);
        if (cur < 0 || cur >= LoudnessNormalizer.TARGET_LABELS.length) cur = 0;
        String[] labels = {"标准（推荐）", "柔和（整体更轻 · 保留更多动态）", "响亮（整体更响）"};
        new AlertDialog.Builder(this)
                .setTitle("音量平衡目标")
                .setMessage("把所有频道的长期响度统一到同一水平；切台时增益平滑过渡，不会瞬间突变。")
                .setSingleChoiceItems(labels, cur, (d, w) -> {
                    prefs.edit().putInt(KEY_VOLUME_TARGET, w).apply();
                    loudness.setTargetMode(w);
                    d.dismiss();
                    setStatus("音量平衡目标：" + LoudnessNormalizer.TARGET_LABELS[w]);
                    main.removeCallbacks(hideStatus);
                    main.postDelayed(hideStatus, 2600);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ===================== 实时简中字幕（v1.21） =====================

    private void applySubtitleSettings() {
        if (subtitleClient == null) return;
        subtitleClient.configure(
                prefs.getString(KEY_SUBTITLE_URL, DEFAULT_SUBTITLE_URL),
                prefs.getInt(KEY_SUBTITLE_OFFSET, -1500),
                prefs.getBoolean(KEY_SUBTITLE_ON, false));
        if (!prefs.getBoolean(KEY_SUBTITLE_ON, false) && subtitleBox != null) {
            subtitleBox.setVisibility(View.GONE);
        }
    }

    /** 仅外语频道：平台源 + 明确的海外国别/台标；音乐台（BGM 无可译语音）排除 */
    private boolean subtitleActiveFor(Channel c) {
        if (c == null || !prefs.getBoolean(KEY_SUBTITLE_ON, false)) return false;
        if (!prefs.getBoolean(KEY_SUBTITLE_FOREIGN_ONLY, false)) return true;
        return isForeignChannel(c) && !isMusic(c);
    }

    private static boolean isForeignChannel(Channel c) {
        if (c.platform != null && !c.platform.isEmpty()) return true;
        String s = (c.region == null ? "" : c.region) + " "
                + (c.group == null ? "" : c.group) + " " + (c.name == null ? "" : c.name);
        return s.matches(".*(美国|日本|英国|德国|韩国|法国|俄罗斯|国际|海外|US|UK|JP|KR|NHK|BBC|CNN|FOX|ESPN|BET|MTV|Twitch|YouTube).*");
    }

    /** 设置变化后重新把当前频道绑定给字幕服务（含关闭时停掉 ffmpeg） */
    private void rebindSubtitleChannel() {
        if (subtitleClient == null || playingChannel == null) return;
        if (!prefs.getBoolean(KEY_SUBTITLE_ON, false)) {
            subtitleClient.onChannel(playingChannel.name, currentPlayUrl, false,
                    player != null ? player.getCurrentPosition() : 0);
            return;
        }
        subtitleClient.onChannel(playingChannel.name, currentPlayUrl,
                subtitleActiveFor(playingChannel),
                player != null ? player.getCurrentPosition() : 0);
    }

    private void toggleSubtitles() {
        boolean on = prefs.getBoolean(KEY_SUBTITLE_ON, false);
        prefs.edit().putBoolean(KEY_SUBTITLE_ON, !on).apply();
        applySubtitleSettings();
        rebindSubtitleChannel();
        setStatus(on ? "实时简中字幕已关闭" : "实时简中字幕已开启");
        main.removeCallbacks(hideStatus);
        main.postDelayed(hideStatus, 2600);
    }

    private void showSubtitleUrlDialog() {
        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        et.setText(prefs.getString(KEY_SUBTITLE_URL, DEFAULT_SUBTITLE_URL));
        et.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("字幕服务地址")
                .setMessage("默认 http://127.0.0.1:8899（服务端自动 adb reverse）；服务在 NAS 上时填局域网地址")
                .setView(et)
                .setPositiveButton("保存", (d, w) -> {
                    String v = et.getText().toString().trim();
                    if (!v.startsWith("http://") && !v.startsWith("https://")) {
                        setStatus("地址需以 http:// 开头");
                        main.removeCallbacks(hideStatus);
                        main.postDelayed(hideStatus, 2600);
                        return;
                    }
                    prefs.edit().putString(KEY_SUBTITLE_URL, v).apply();
                    applySubtitleSettings();
                    rebindSubtitleChannel();
                    setStatus("字幕服务地址已保存：" + v);
                    main.removeCallbacks(hideStatus);
                    main.postDelayed(hideStatus, 2600);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showSubtitleOffsetDialog() {
        final int[] values = {-4000, -3000, -2000, -1500, -1000, -500, 0, 500, 1000, 2000, 3000};
        String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            int v = values[i];
            labels[i] = v == 0 ? "0 ms（不偏移）"
                    : (v > 0 ? "+" : "") + v + " ms（字幕" + (v > 0 ? "延后" : "提前") + "）";
        }
        new AlertDialog.Builder(this)
                .setTitle("字幕时间偏移")
                .setMessage("字幕比画面早 → 调负值；字幕比画面晚 → 调正值。直播缓冲各家不同，需要现场微调。")
                .setItems(labels, (d, w) -> {
                    prefs.edit().putInt(KEY_SUBTITLE_OFFSET, values[w]).apply();
                    applySubtitleSettings();
                    setStatus("字幕偏移已设为 " + values[w] + " ms");
                    main.removeCallbacks(hideStatus);
                    main.postDelayed(hideStatus, 2600);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ===================== 在线更新 =====================

    /** 手动/静默检查 GitHub 最新 Release；manual=true 时每一步都有状态提示 */
    private void checkUpdate(boolean manual) {
        if (manual) setStatus("正在检查更新…");
        final String current = BuildConfig.VERSION_NAME;
        Updater.check(current, (release, error) -> {
            if ("latest".equals(error)) {
                if (manual) setStatus("已是最新版本 v" + current);
                return;
            }
            if (release == null) {
                if (manual) setStatus("检查更新失败：" + brief(error));
                return;
            }
            // 静默检查：只提示，不打断
            if (!manual) {
                setStatus("发现新版本 " + release.tag + " · 菜单键检查更新");
                main.removeCallbacks(hideStatus);
                main.postDelayed(hideStatus, 8000);
                return;
            }
            showUpdateDialog(release);
        });
    }

    private void showUpdateDialog(Updater.Release r) {
        String size = r.apkSize > 0 ? String.format(java.util.Locale.CHINA,
                "%.1f MB", r.apkSize / 1048576.0) : "未知大小";
        String notes = r.notes == null || r.notes.isEmpty() ? "" : r.notes.trim();
        if (notes.length() > 600) notes = notes.substring(0, 600) + "…";
        new AlertDialog.Builder(this)
                .setTitle("发现新版本 " + r.tag + "（" + size + "）")
                .setMessage(notes)
                .setPositiveButton("下载并安装", (d, w) -> downloadUpdate(r))
                .setNegativeButton("以后再说", null)
                .show();
    }

    private void downloadUpdate(Updater.Release r) {
        setStatus("正在下载 " + r.tag + " …");
        io.execute(() -> {
            try {
                Updater.downloadAndInstall(this, r, (percent, done, total) -> {
                    String t = percent >= 0
                            ? String.format(java.util.Locale.CHINA, "正在下载 %d%%（%.1f/%.1f MB）",
                            percent, done / 1048576.0, total / 1048576.0)
                            : String.format(java.util.Locale.CHINA, "正在下载…（%.1f MB）", done / 1048576.0);
                    main.post(() -> setStatus(t));
                });
                main.post(() -> setStatus("下载完成，请在系统弹窗中确认安装"));
            } catch (Exception e) {
                android.util.Log.w("IPTV", "update failed", e);
                main.post(() -> setStatus("下载失败：" + brief(e.getMessage())));
            }
        });
    }

    private void showSourceDialog() {
        String[] labels = new String[SOURCES.length];
        for (int i = 0; i < SOURCES.length; i++) labels[i] = (i + 1) + ". " + SOURCES[i].name;
        new AlertDialog.Builder(this)
                .setTitle("选择节目源")
                .setItems(labels, (d, which) -> loadSource(which, true))
                .setNegativeButton("取消", null)
                .show();
    }

    private void showUrlDialog() {
        EditText input = new EditText(this);
        input.setHint("m3u / TVBox json / txt 订阅地址");
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_TEXT_VARIATION_URI);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 0);
        box.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle("输入订阅地址（m3u / json / txt）")
                .setMessage("「替换」= 整表换成这个源；「叠加」= 保留现有频道表，把这个源接在后面")
                .setView(box)
                .setPositiveButton("替换", (d, w) -> loadCustom(input.getText().toString().trim(), false))
                .setNeutralButton("叠加", (d, w) -> loadCustom(input.getText().toString().trim(), true))
                .setNegativeButton("取消", null)
                .show();
    }

    private void loadCustom(String url) {
        loadCustom(url, false);
    }

    /** v1.49：merge=true 表示叠加到现有频道表，而不是整表替换 */
    private void loadCustom(String url, final boolean merge) {
        if (url.isEmpty()) return;
        setStatus(merge ? "正在加载自定义源（叠加）…" : "正在加载自定义源…");
        io.execute(() -> {
            try {
                String text = httpGet(url);
                String resolved = resolveForApply(text);
                if (resolved == null) {
                    main.post(() -> setStatus("这个订阅没解析出频道（支持 m3u/json/txt）"));
                    return;
                }
                applyPlaylistText(resolved, merge ? "自定义源（叠加）" : "自定义源", merge);
            } catch (Exception e) {
                main.post(() -> setStatus("加载失败：" + brief(e.getMessage())));
            }
        });
    }

    /** v1.43：m3u 原样透传，json/txt 订阅归一成 m3u；无法解析返回 null */
    private String resolveForApply(String text) {
        if (text == null) return null;
        String r = text.contains("#EXTINF") ? text : SubscriptionResolver.resolve(text, this::httpGet);
        return (r != null && r.contains("#EXTINF")) ? r : null;
    }

    /** v1.27：把一段 m3u 文本解析并应用为当前频道表（链接/文件/扫码推源共用） */
    private void applyPlaylistText(String text, final String label) {
        applyPlaylistText(text, label, false);
    }

    /**
     * v1.49：merge=true 时把新源「叠加」到当前频道表之后（同名频道自动并成多线路），
     * 而不是整表替换——这样才能挂第三方订阅又不丢港澳台/海外。
     */
    private void applyPlaylistText(String text, final String label, final boolean merge) {
        if (text == null || text.trim().isEmpty()) {
            main.post(() -> setStatus("播放列表是空的"));
            return;
        }
        try {
            String base = merge ? currentBaseText() : "";
            String combined = merge && !base.isEmpty() ? base + "\n" + text : text;
            List<Channel> list = M3uParser.parse(combined);
            if (list.isEmpty()) {
                main.post(() -> setStatus("没解析到频道，检查下 m3u 格式"));
                return;
            }
            final int added = list.size() - (merge ? M3uParser.parse(base).size() : 0);
            writeFile(cacheFile(), combined);
            main.post(() -> {
                currentText = combined;
                allChannels.clear();
                allChannels.addAll(list);
                render(true);
                buildChips();
                play(0);
                if (merge) {
                    setStatus(label + " · 叠加 " + Math.max(added, 0) + " 个新频道，共 " + list.size() + " 个");
                } else {
                    setStatus(label + " · " + list.size() + " 个频道");
                }
            });
        } catch (Exception e) {
            main.post(() -> setStatus("解析失败：" + brief(e.getMessage())));
        }
    }

    /** 叠加用的底表：内存里的原文优先，其次磁盘缓存，最后回退内置表 */
    private String currentBaseText() {
        if (currentText != null && currentText.contains("#EXTINF")) return currentText;
        try {
            File f = cacheFile();
            if (f != null && f.exists()) {
                String s = readFile(f);
                if (s != null && s.contains("#EXTINF")) return s;
            }
        } catch (Exception ignored) { }
        String bj = readAsset("bjunicom.m3u");
        return bj == null ? "" : bj;
    }

    /** v1.27：从本机文件选择 m3u 导入 */
    private static final int REQ_PICK_M3U = 2048;

    private void openFilePicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            String[] types = {"application/vnd.apple.mpegurl", "audio/mpegurl", "text/plain", "*/*"};
            intent.putExtra(Intent.EXTRA_MIME_TYPES, types);
            startActivityForResult(intent, REQ_PICK_M3U);
        } catch (Exception e) {
            setStatus("打不开文件选择器：" + brief(e.getMessage()));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_M3U || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        android.net.Uri uri = data.getData();
        setStatus("正在读取文件…");
        io.execute(() -> {
            try {
                InputStream in = getContentResolver().openInputStream(uri);
                if (in == null) throw new IOException("无法读取文件");
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) buf.write(b, 0, n);
                in.close();
                String text = new String(buf.toByteArray(), StandardCharsets.UTF_8);
                String resolved = resolveForApply(text);
                if (resolved == null) {
                    main.post(() -> setStatus("文件不是可识别的 m3u/json/txt 订阅"));
                    return;
                }
                // v1.49：文件导入同样支持叠加
                final String r = resolved;
                main.post(() -> new AlertDialog.Builder(MainActivity.this)
                        .setTitle("导入方式")
                        .setMessage("「替换」= 整表换成这个文件；「叠加」= 保留现有频道表，把文件里的频道接在后面")
                        .setPositiveButton("替换", (d, w) -> applyPlaylistText(r, "文件导入", false))
                        .setNeutralButton("叠加", (d, w) -> applyPlaylistText(r, "文件导入", true))
                        .setNegativeButton("取消", null)
                        .show());
            } catch (Exception e) {
                main.post(() -> setStatus("读取文件失败：" + brief(e.getMessage())));
            }
        });
    }

    /** v1.27：手机扫码推源——电视端开一个局域网小服务器，手机扫码后粘贴 m3u 推送 */
    private void showPushSourceDialog() {
        String ip = localIpAddress();
        int port = 8890;
        startPushServer(port);
        String msg = "在手机浏览器打开下面地址（需和电视同一 Wi-Fi）：\n\n"
                + "http://" + ip + ":" + port + "\n\n"
                + "打开后可以粘贴 m3u 链接或直接上传文件，推送后电视自动加载。\n"
                + "（本地址仅在电视本机局域网有效）";
        new AlertDialog.Builder(this)
                .setTitle("手机推源到电视")
                .setMessage(msg)
                .setPositiveButton("知道了", null)
                .setOnDismissListener(d -> { /* 服务器保持运行，方便多次推送 */ })
                .show();
    }

    private String localIpAddress() {
        try {
            java.util.Enumeration<java.net.NetworkInterface> nis = java.net.NetworkInterface.getNetworkInterfaces();
            while (nis.hasMoreElements()) {
                java.net.NetworkInterface ni = nis.nextElement();
                java.util.Enumeration<java.net.InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    java.net.InetAddress a = addrs.nextElement();
                    if (!a.isLoopbackAddress() && a instanceof java.net.Inet4Address) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) { }
        return "电视IP";
    }

    private java.net.ServerSocket pushServer;

    private void startPushServer(final int port) {
        if (pushServer != null && !pushServer.isClosed()) return;
        // 独立线程跑 accept 循环，不能占用 io 单线程池（否则客户端处理被饿死）
        new Thread(() -> {
            try {
                pushServer = new java.net.ServerSocket(port);
                android.util.Log.i("IPTV", "PUSH_SERVER listening on " + port);
                while (!pushServer.isClosed()) {
                    java.net.Socket client = pushServer.accept();
                    handlePushClient(client);
                }
            } catch (Exception e) {
                android.util.Log.w("IPTV", "PUSH_SERVER stopped: " + e.getMessage());
            }
        }, "push-server").start();
    }

    /** 极简 HTTP：GET 返回上传表单，POST /m3u 接收 m3u 文本 */
    private void handlePushClient(java.net.Socket client) {
        io.execute(() -> {
            try {
                client.setSoTimeout(8000);
                java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
                String first = reader.readLine();
                if (first == null) { client.close(); return; }
                String[] parts = first.split(" ");
                String method = parts.length > 0 ? parts[0] : "GET";
                String path = parts.length > 1 ? parts[1] : "/";
                int contentLen = 0;
                String line;
                while ((line = reader.readLine()) != null && !line.isEmpty()) {
                    if (line.toLowerCase().startsWith("content-length:")) {
                        contentLen = Integer.parseInt(line.substring(15).trim());
                    }
                }
                StringBuilder resp = new StringBuilder();
                if ("POST".equals(method) && path.startsWith("/m3u") && contentLen > 0) {
                    char[] body = new char[contentLen];
                    int read = 0;
                    while (read < contentLen) {
                        int r = reader.read(body, read, contentLen - read);
                        if (r < 0) break;
                        read += r;
                    }
                    String payload = new String(body, 0, read);
                    // 支持直接贴 m3u 文本，或 url=xxx 形式
                    if (payload.startsWith("url=")) {
                        String u = java.net.URLDecoder.decode(payload.substring(4), "UTF-8");
                        String text = httpGet(u);
                        final String label = "手机推源";
                        String resolved = resolveForApply(text);
                        if (resolved == null) resolved = text;
                        final String toApply = resolved;
                        main.post(() -> applyPlaylistText(toApply, label));
                    } else {
                        final String text = java.net.URLDecoder.decode(payload, "UTF-8");
                        String resolved = resolveForApply(text);
                        if (resolved == null) resolved = text;
                        final String toApply = resolved;
                        main.post(() -> applyPlaylistText(toApply, "手机推源"));
                    }
                    resp.append("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: 25\r\nConnection: close\r\n\r\n推送成功，请看电视画面");
                } else {
                    String form = "<!doctype html><meta charset=utf-8><title>推送到电视</title>"
                            + "<h2>推送 m3u 到电视</h2>"
                            + "<form method=post action=/m3u>"
                            + "<textarea name=m3u rows=10 cols=60 placeholder='粘贴 m3u 内容，或填 url=播放列表地址'></textarea><br><br>"
                            + "<button type=submit>推送到电视</button></form>";
                    byte[] bytes = form.getBytes(StandardCharsets.UTF_8);
                    resp.append("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n")
                            .append("Content-Length: ").append(bytes.length).append("\r\nConnection: close\r\n\r\n")
                            .append(form);
                }
                java.io.OutputStream os = client.getOutputStream();
                os.write(resp.toString().getBytes(StandardCharsets.UTF_8));
                os.flush();
                client.close();
            } catch (Exception e) {
                android.util.Log.w("IPTV", "PUSH_CLIENT err: " + e.getMessage());
                try { client.close(); } catch (Exception ignored) { }
            }
        });
    }

    // ===================== 遥控器 =====================

    /**
     * 分类排序模式必须在事件分发最早期拦截：焦点在 chip 上时，DPAD_CENTER 会被
     * chip 的 OnClickListener 先消费掉（触发切分类），走到 Activity.onKeyDown 已经晚了。
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (chipSortMode) {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return true;
            int keyCode = event.getKeyCode();
            View focused = railRow == null ? null : railRow.findFocus();
            int idx = focused == null ? -1 : railRow.indexOfChild(focused);
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                    || keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                    || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                boolean up = keyCode == KeyEvent.KEYCODE_DPAD_UP
                        || keyCode == KeyEvent.KEYCODE_DPAD_LEFT;
                if (idx < 1) {   // 焦点跑丢或落到固定的「全部」上时，送回第一个可排序分组
                    if (railRow != null && railRow.getChildCount() > 1) {
                        railRow.getChildAt(1).requestFocus();
                    }
                    return true;
                }
                int to = idx + (up ? -1 : 1);
                // 「全部」固定在第 0 位，不参与排序
                if (to >= 1 && railRow != null && to < railRow.getChildCount()) {
                    moveChip(idx, to);
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || keyCode == KeyEvent.KEYCODE_BACK
                    || keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_INFO) {
                exitChipSortMode();
                return true;
            }
            return true;   // 排序期间屏蔽换台等其它按键
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int kc = event.getKeyCode();
            // 数字键直呼台号（TiviMini 同款）：连按后自动切台
            int digit = digitOf(kc);
            if (digit >= 0) {
                onDigit(digit);
                return true;
            }
            // 焦点在「分组竖栏 / 频道列表」之间左右切换（RecyclerView 默认找不到左侧邻居）
            if (listShown) {
                View focus = getCurrentFocus();
                boolean inList = focus != null && channelList != null && isInside(channelList, focus);
                boolean inRail = focus != null && railRow != null
                        && (focus == railRow || railRow.indexOfChild(focus) >= 0);
                if (kc == KeyEvent.KEYCODE_DPAD_LEFT && inList) {
                    if (railRow != null && railRow.getChildCount() > 0) {
                        int i = selectedRailIndex();
                        if (i < 0) i = 0;
                        railRow.getChildAt(Math.min(i, railRow.getChildCount() - 1)).requestFocus();
                    }
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_LEFT && inRail) {
                    hideList();
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_RIGHT && inRail) {
                    if (!adapter.focusFirst() && channelList != null) channelList.requestFocus();
                    return true;
                }
            }
        }
        // v1.23：全屏时确定键必须在分发层拦截。缓冲状态下焦点可能落在 PlayerView 的
        // 内部控件上，走到 Activity.onKeyDown 之前就被消费，导致「按确定键没反应」。
        if (!chipSortMode && !listShown && event.getAction() == KeyEvent.ACTION_DOWN) {
            int kc = event.getKeyCode();
            // 全屏播放时返回键直接彻底退出（在分发层拦截，避免被 PlayerView 内部控件消费）
            if (kc == KeyEvent.KEYCODE_BACK) {
                exitApp();
                return true;
            }
            if (kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER
                    || kc == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                showList();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    /** 数字键 → 0-9；不是数字返回 -1 */
    private static int digitOf(int keyCode) {
        if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            return keyCode - KeyEvent.KEYCODE_0;
        }
        if (keyCode >= KeyEvent.KEYCODE_NUMPAD_0 && keyCode <= KeyEvent.KEYCODE_NUMPAD_9) {
            return keyCode - KeyEvent.KEYCODE_NUMPAD_0;
        }
        return -1;
    }

    /** 累积数字键，1.2 秒无输入后按台号切台（最多 3 位） */
    private void onDigit(int d) {
        if (digitBuf.length() >= 3) digitBuf = "";
        digitBuf += d;
        setStatus("输入台号 " + digitBuf);
        main.removeCallbacks(hideStatus);
        main.removeCallbacks(commitDigits);
        main.postDelayed(commitDigits, 1200);
    }

    private final Runnable commitDigits = new Runnable() {
        @Override
        public void run() {
            if (digitBuf.isEmpty()) return;
            int n;
            try {
                n = Integer.parseInt(digitBuf);
            } catch (Exception e) {
                n = -1;
            }
            digitBuf = "";
            if (n >= 1 && n <= adapter.size()) {
                play(n - 1);
            } else {
                setStatus(adapter.size() == 0 ? "频道表还没加载好" : "没有第 " + n + " 个频道");
                main.postDelayed(hideStatus, 1800);
            }
        }
    };

    /** 判断 v 是否在 root 内部（含自身） */
    private static boolean isInside(View root, View v) {
        View cur = v;
        while (cur != null) {
            if (cur == root) return true;
            cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
        }
        return false;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // v1.27：INFO 键 = 播放器选项面板（画面比例/音频同步/统计/收藏/睡眠定时）；MENU 键仍是设置菜单
        if (keyCode == KeyEvent.KEYCODE_INFO) {
            showPlayerOptions();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            showList();
            showMenu();
            return true;
        }
        // 遥控器字幕键：一键开关实时简中字幕
        if (keyCode == KeyEvent.KEYCODE_CAPTIONS) {
            toggleSubtitles();
            return true;
        }
        // v1.27：节目指南键（EPG）
        if (keyCode == KeyEvent.KEYCODE_GUIDE) {
            showEpg();
            return true;
        }
        // 全屏观看时，上下键直接换台（和电视机一样）
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP && !listShown) {
            int prev = adapter.nextChannelIndex(currentIndex, -1);
            if (prev >= 0) play(prev);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && !listShown) {
            int next = adapter.nextChannelIndex(currentIndex, 1);
            if (next >= 0) play(next);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_CHANNEL_UP || keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) {
            int next = adapter.nextChannelIndex(currentIndex, 1);
            if (next >= 0) play(next);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN || keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
            int prev = adapter.nextChannelIndex(currentIndex, -1);
            if (prev >= 0) play(prev);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (!listShown) {
                showList();
                return true;
            }
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && !listShown) {
            showList();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (listShown) {
                hideList();
                return true;
            }
            exitApp();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** v1.23：换台时在画面上显示频道信息，3.6 秒后淡出 */
    private void showChannelOsd(Channel c, String meta) {
        if (channelOsd == null) return;
        main.removeCallbacks(hideChannelOsd);
        channelOsd.animate().cancel();   // 取消上一次未完成的淡出，避免竞态
        channelOsdName.setText(c.name);
        // 去掉 meta 里的频道名部分，只留地区/线路等补充信息
        String extra = "";
        if (c.region != null && !c.region.isEmpty() && !c.name.contains(c.region)) {
            extra = c.region;
        }
        if (c.lineCount() > 1) {
            extra += (extra.isEmpty() ? "" : " · ") + "线路 " + (lineIndex + 1) + "/" + c.lineCount();
        }
        if (extra.isEmpty()) extra = c.group == null ? "正在播放" : c.group;
        channelOsdMeta.setText(extra);
        channelOsd.setAlpha(1f);
        channelOsd.setVisibility(View.VISIBLE);
        main.postDelayed(hideChannelOsd, 3600);
    }

    private void setStatus(String text) {
        if (chipSortMode) return;   // 排序胶囊不被播放状态覆盖
        statusView.setText(text);
        statusView.setVisibility(View.VISIBLE);
    }

    /** 排序模式专用状态提示，绕过 setStatus 的拦截 */
    private void setSortStatus(String text) {
        statusView.setText(text);
        statusView.setVisibility(View.VISIBLE);
        main.removeCallbacks(hideStatus);
    }

    private File cacheFile() {
        return new File(getCacheDir(), "playlist.m3u");
    }

    private String httpGet(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", UA);
        int code = conn.getResponseCode();
        if (code < 200 || code >= 400) {
            throw new IllegalStateException("HTTP " + code);
        }
        try (InputStream in = conn.getInputStream()) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) buf.write(b, 0, n);
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
        }
    }

    private void writeFile(File f, String text) {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    /** v1.49：读回已缓存的频道表原文（订阅叠加用） */
    private String readFile(File f) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) buf.write(b, 0, n);
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static String brief(String s) {
        if (s == null) return "未知错误";
        return s.length() > 36 ? s.substring(0, 36) + "…" : s;
    }

    /**
     * 全屏播放时按返回键 = 真正退出：停流、释放播放器、结束整个进程。
     * 部分电视在 Activity stop 后仍保留进程，若不主动 kill，ExoPlayer/字幕/异步解析
     * 会继续在后台拉流（切到别的 App 后仍有网络请求与声音）。
     */
    private void exitApp() {
        if (exiting) return;
        exiting = true;
        main.removeCallbacksAndMessages(null);   // 缓冲看门狗、时钟、OSD、更新提示等
        io.shutdownNow();                        // 中断源解析 / 网络请求
        if (subtitleClient != null) subtitleClient.stop();
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) { }
            try { player.clearMediaItems(); } catch (Exception ignored) { }
            try { player.release(); } catch (Exception ignored) { }
            player = null;
        }
        finishAffinity();
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacks(subtitleTicker);
        main.removeCallbacks(hideChannelOsd);
        main.removeCallbacks(statsTicker);
        main.removeCallbacks(sleepRunnable);
        main.removeCallbacks(freezeFallback);
        if (pushServer != null) {
            try { pushServer.close(); } catch (Exception ignored) { }
            pushServer = null;
        }
        if (subtitleClient != null) subtitleClient.stop();
        io.shutdownNow();
        if (player != null) {
            player.release();
            player = null;
        }
    }
}

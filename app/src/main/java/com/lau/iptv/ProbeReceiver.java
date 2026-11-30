package com.lau.iptv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DataSpec;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.rtsp.RtspMediaSource;

/**
 * 线路探测广播（诊断用）：
 *   adb shell am broadcast -n com.lau.iptv/.ProbeReceiver -a com.lau.iptv.PROBE --es url <URL>
 * 结果写 logcat（IPTVPROBE tag）：
 *   IPTVPROBE: <url> | OK-HLS 1234ms   （拉到 m3u8 播放列表，可用）
 *   IPTVPROBE: <url> | OK 890ms        （连通但首段非 m3u8）
 *   IPTVPROBE: <url> | OK-RTSP 2100ms  （RTSP 握手 + 拉到首个媒体轨道，可用）
 *   IPTVPROBE: <url> | FAIL ...        （HTTP 4xx/5xx、超时、连接失败、RTSP 错误）
 *
 * http/https 用与播放器一致的网络栈（进程网络绑定 + 信任所有证书）实测；
 * rtsp 用与播放器一致的 RtspMediaSource 配置（强制 TCP 交织）实测。
 */
public class ProbeReceiver extends BroadcastReceiver {

    private static final int RTSP_TIMEOUT_MS = 25000;

    @Override
    public void onReceive(Context context, Intent intent) {
        final String url = intent.getStringExtra("url");
        if (url == null || url.isEmpty()) return;
        if (url.startsWith("rtsp://")) {
            boolean udp = "udp".equals(intent.getStringExtra("transport"));
            probeRtsp(context, url, udp);
        } else {
            probeHttp(url);
        }
    }

    private void probeHttp(final String url) {
        new Thread(() -> {
            long t0 = SystemClock.elapsedRealtime();
            String result;
            try {
                TrustAllDataSource ds = new TrustAllDataSource("Mozilla/5.0", 8000, 8000);
                ds.open(new DataSpec(android.net.Uri.parse(url)));
                byte[] buf = new byte[4096];
                int n = ds.read(buf, 0, buf.length);
                ds.close();
                String head = n > 0 ? new String(buf, 0, Math.min(n, 160),
                        java.nio.charset.StandardCharsets.UTF_8) : "";
                boolean hls = head.contains("#EXTM3U");
                result = (hls ? "OK-HLS" : "OK") + " " + (SystemClock.elapsedRealtime() - t0) + "ms";
            } catch (Exception e) {
                result = "FAIL " + e.getMessage() + " " + (SystemClock.elapsedRealtime() - t0) + "ms";
            }
            Log.i("IPTVPROBE", url + " | " + result);
        }, "probe").start();
    }

    /** RTSP 必须用播放器同款配置（默认 TCP 交织），UDP 在运营商网段常收不到包 */
    private void probeRtsp(Context context, final String url, final boolean udp) {
        new Handler(Looper.getMainLooper()).post(() -> {
            final long t0 = SystemClock.elapsedRealtime();
            final boolean[] finished = {false};
            final ExoPlayer player;
            try {
                androidx.media3.common.util.Log.setLogLevel(android.util.Log.VERBOSE);
                RtspMediaSource.Factory factory = new RtspMediaSource.Factory()
                        .setDebugLoggingEnabled(true)
                        .setForceUseRtpTcp(!udp)
                        .setTimeoutMs(RTSP_TIMEOUT_MS)
                        .setUserAgent("Mozilla/5.0");
                player = new ExoPlayer.Builder(context).build();
                player.setMediaSource(factory.createMediaSource(MediaItem.fromUri(url)));
            } catch (Throwable t) {
                Log.i("IPTVPROBE", url + " | FAIL init " + t.getMessage());
                return;
            }
            final Handler h = new Handler(Looper.getMainLooper());
            player.addListener(new Player.Listener() {
                @Override
                public void onPlaybackStateChanged(int state) {
                    if (finished[0]) return;
                    if (state == Player.STATE_READY) {
                        finished[0] = true;
                        Log.i("IPTVPROBE", url + " | OK-RTSP" + (udp ? "-udp " : " ")
                                + (SystemClock.elapsedRealtime() - t0) + "ms");
                        h.removeCallbacksAndMessages(null);
                        player.release();
                    }
                }

                @Override
                public void onPlayerError(PlaybackException error) {
                    if (finished[0]) return;
                    finished[0] = true;
                    Log.i("IPTVPROBE", url + " | FAIL " + error.getErrorCodeName()
                            + " " + (SystemClock.elapsedRealtime() - t0) + "ms");
                    h.removeCallbacksAndMessages(null);
                    player.release();
                }
            });
            player.prepare();
            player.play();
            h.postDelayed(() -> {
                if (finished[0]) return;
                finished[0] = true;
                Log.i("IPTVPROBE", url + " | FAIL timeout " + RTSP_TIMEOUT_MS + "ms");
                player.release();
            }, RTSP_TIMEOUT_MS + 3000);
        });
    }
}

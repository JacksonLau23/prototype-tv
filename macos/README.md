# Prototype TV for macOS

Prototype TV 的 macOS 原生版本：用 SwiftUI + AVFoundation 重写的桌面 IPTV 播放器，与 Android 版共用同一份频道表（`Resources/bjunicom.m3u`）和同一套分类 / 排序规则。

## 功能

- **频道表**：内置 395 个频道、511 条线路，同名频道自动合并成一条，多条线路互为备份
- **分类与安卓端一致**：全部 / 收藏 / 最近 / 央视 / 卫视 / 地方台 / 香港 / 台湾 / 澳门 / 体育 / 音乐 / 影视 / YouTube / 美国 / 日本 / 英国 / 德国 / 韩国 / 法国 / 俄罗斯 / 国际 / 其他；侧栏可直接拖动排序，自动持久化
- **分类与安卓端一致**：全部 / 收藏 / 最近 / 央视 / 卫视 / 地方台 / 香港 / 台湾 / 澳门 / 体育 / 音乐 / 影视 / YouTube / 美国 / 日本 / 英国 / 德国 / 韩国 / 法国 / 俄罗斯 / 国际 / 其他；侧栏可直接拖动排序，自动持久化
- **YouTube 直播**：11 个 24/7 频道（Lofi Girl、CNN 头条、NFL NBA 集锦…）播放前实时解析成 HLS 地址，缓存 15 分钟
- **分类浏览**：全部 / 收藏 / 最近观看 / 央视 / 卫视 / 地方台 / 港澳台 / 体育 / 海外 / 其他，侧栏实时显示数量
- **搜索**：按台名、分组、地区即时过滤
- **播放**：AVFoundation 硬解 HLS，1080P 起播；失败自动切到下一条线路，卡顿超过 12 秒自动换源
- **线路切换**：播放器底部菜单可手动切线路，信息栏显示当前线路数与分辨率、实时码率
- **收藏 / 最近观看**：本地持久化，按稳定台名记录，换源后仍能找回
- **导入自定义频道表**：侧栏底部「导入 M3U 频道表」，支持任意 m3u / m3u8
- **沉浸播放**：双击画面或点右上角按钮进入全屏，控制条自动隐藏

## 快捷键

| 操作 | 快捷键 |
| --- | --- |
| 播放 / 暂停 | `空格` |
| 重新连接当前频道 | `⌘R` |
| 静音 | `⌘M` |
| 重新载入内置频道表 | `⇧⌘R` |
| 全屏 | 双击画面 |

## 构建

需要 macOS 13+ 与 Command Line Tools（`xcode-select --install`），不需要 Xcode。

```bash
cd macos
./build.sh
```

产物：

- `build/Prototype TV.app`（universal，x86_64 + arm64，约 2.9 MB）
- `build/Prototype-TV-macOS-1.42.dmg`（推荐）/ `.zip`

脚本会先用 CoreGraphics 画出图标、生成 `AppIcon.icns`，再分别编译两个架构、`lipo` 合并，最后做 ad-hoc 签名。

单独跑一次编译自检：

```bash
swiftc -O -parse-as-library -swift-version 5 -target arm64-apple-macos13.0 Sources/*.swift -o /tmp/ptv
```

## 安装

把 `Prototype TV.app` 拖进「应用程序」即可。因为只做了 ad-hoc 签名、没有 Apple 开发者证书，从网络下载的压缩包会被 Gatekeeper 拦一次：

```bash
xattr -dr com.apple.quarantine "/Applications/Prototype TV.app"
```

或者右键点击 App → 打开 → 再点「打开」。

## 与 Android 版的差异

| | Android TV | macOS |
| --- | --- | --- |
| 播放内核 | Media3 / ExoPlayer 1.4.1 | AVFoundation |
| 频道表 | 同一份 `bjunicom.m3u` | 同一份 `bjunicom.m3u` |
| YouTube 源 | 内置解析器（`ytlive://`） | 支持：Invidious 实例解析 `hlsUrl` + `local=true` 代理 |
| RTSP 源 | 已在 v1.32 全部移除（MPEG-TS over RTP 不受支持） | 同样不支持 |
| 分组浏览 | 顶部 chip + 国别分区 | 侧栏智能分类 |
| EPG 节目单 | 支持（XMLTV） | 暂未实现 |
| 字幕 / 音量平衡 | 支持 | 暂未实现 |

## 目录结构

```
macos/
├── Sources/
│   ├── App.swift            # @main 入口与菜单
│   ├── Core.swift           # 频道模型、Catalog 分类规则、M3U 解析
│   ├── ChannelStore.swift   # 频道表加载、收藏、最近观看
│   ├── PlayerEngine.swift   # AVPlayer 封装、备用线路与卡顿看门狗
│   ├── YouTubeResolver.swift # ytlive:// → 实时 HLS 清单
│   ├── Theme.swift          # 配色与通用控件
│   └── UI.swift             # 三栏界面、播放页
├── Resources/bjunicom.m3u   # 与 Android 版同步的频道表
├── tools/gen_icon.swift     # CoreGraphics 图标生成
├── Info.plist
└── build.sh
```

## 免责声明

频道源来自公开网络，仅供个人学习与技术研究，请勿用于商业用途。所有内容版权归原 broadcaster 所有。

## YouTube 直播源（v1.33 起）

频道表里 YouTube 频道写成 `ytlive://<videoId>`，因为 YouTube 的 HLS 地址带 expire 签名、绑定请求方 IP，硬编码几小时就会失效。播放时由 `YouTubeResolver` 现场换取可播地址：

1. 依次请求 Invidious 实例的 `/api/v1/videos/<id>`，取 `hlsUrl`
2. 追加 `local=true`，让子清单与分片都走实例代理（否则签名对不上，客户端直连会 403）
3. 成功后缓存 15 分钟，重复换台不再重复请求
4. 全部失败则回落到下一条线路，并在播放器顶部提示原因

> 2026-12 实测：新版 YouTube 网页已不再内联 `hlsManifestUrl`，`youtubei/v1/player` 需要额外的反爬令牌，因此两者都只作兜底。目前 `yt.chocolatemoo53.com` 是唯一稳定的 Invidious 实例，脚本里另有 4 个备用域名。

## 更新记录

- **1.42**（2026-12-05）：央视官方 udrm HLS 在电视端严重花屏且解码报错，CCTV-1～16 全部改用电信 IPTV 线路（书房 Sony 逐台实测清晰）；CCTV-17 用 173.208 线路，CCTV-4 欧洲用 redge；移除无干净替代的 CCTV-4 美洲 / CCTV-5+
- **1.41**（2026-12）：全表清理 17 条已知购物/医疗广告黑产源（gslb / 74.91.26.218），CCTV-13/10 换央视网官方 HLS、东方卫视换 BESTV；保留 1.40 的 Android 5.x MP3 原生崩溃修复
- **1.39**（2026-12）：央视 1–17 / 5+ / 4K 与 4 欧洲、4 美洲全面改用央视网官方 HLS（VDN 接口实测 20 条主线可播）；CCTV-4 欧/美不再被合并为同名频道；双端频道表同步
- **1.38**（2026-12）：补回 CCTV-1 / 2 / 5 / 12 / 14 / 16 / 17（旧 204.12.221.218 与 107.150.60.122 线路已 404）；双端频道表同步
- **1.37**（2026-12）：香港分组补入 11 条 TVB 线路（翡翠台主备 / 4K / TVB Plus 主备 / 明珠台主备 / 无线新闻 / J1 主备 / 华丽台 / 娱乐新闻），移除港台电视 31–36；构建脚本版本号改为自动读取 Info.plist
- **1.36**（2026-12）：侧栏新增「电影」「动画」分类；香港频道补到 15 个；修复 TVBS 被误归到香港/其他；新增「检查更新」菜单（⇧⌘U）；安装包改为 DMG

- **1.35**（2026-12）：侧栏分类与安卓端对齐（新增香港/台湾/澳门、音乐、影视、8 个海外国别）；支持拖拽调整分类顺序并持久化

- **1.34**（2026-12）：「90s 嘻哈电台」原视频已下播（Invidious 返回 500），换成 *Check the Rhyme 24/7 Hip-Hop Radio*（`qst1GqiMBw0`），11 个 YouTube 频道全部实测可解析可播。
- **1.33**（2026-12）：新增 YouTube 直播源支持。

<img src="clients/logo.svg" align="right" width="76" alt="世界之声图标">

# 世界之声 · WanderDial

**转动旋钮，漫游世界。**<br>
Turn the dial. Wander the world.

**简体中文**　|　[English](README.en.md)　·　[官方网站](https://thehandsomecatwantsacutefish.github.io/WanderDial/)　·　[最新版本](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/latest)　·　[反馈问题](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/issues)

世界之声（WanderDial）是一款免费的网络收音机，收录全球 55,000 多个广播电台，支持 **Android、Windows、Chrome 和 Edge**。你可以在通勤时听本地交通广播，工作时打开法国 FIP，或在睡前听一会儿 Jazz24。无需注册，没有广告。界面支持简体中文和英文。

三个客户端共用一份电台目录。**同一个电台的多条播放地址会合并为备用线路**，连接失败时播放器自动尝试下一条。目录可离线搜索，收听直播需要联网。

<p align="center">
  <img src="docs/home.png" width="17%" alt="Android 版的发现电台页面">
  <img src="docs/windows.png" width="53%" alt="Windows 版正在播放 Jazz24，下面是电台列表">
  <img src="docs/extension.png" width="26%" alt="浏览器扩展正在收听 Jazz24">
</p>

## 0.1.11 更新

- **记住播通的线路**　如果第 1 条线路连不上，第 2 条能播，下次点这家电台时会优先尝试第 2 条。目录更新后会按地址重新匹配，原地址已移除时从主线路开始。
- **切台更顺手**　重复点击正在收听的电台不会中断直播。多线路电台会显示当前线路编号，例如 `2/3`。遇到明确的连接错误时会更快尝试备用线路。
- **安卓**　按上一台或下一台可以跨页浏览当前筛选结果。电台开始播放后才会记入「最近」。
- **Windows 和扩展**　连续点下一台时，每次点击都会生效。点「设置与更新」里的「键盘快捷键」可查看按键说明。

## 下载与安装

从旧版升级时，安卓直接覆盖安装。Windows 先退出旧版，再解压到新文件夹并打开 `WanderDial.exe`。浏览器扩展请解压到原文件夹并重新加载，以保留收藏和设置。

**[从世界之声官网下载最新正式版](https://thehandsomecatwantsacutefish.github.io/WanderDial/#downloads)**。官网会在发布新版后自动更新下载链接和校验值。下表保留 0.1.11 的 GitHub 直链。

| 平台 | 0.1.11 正式版 | 安装方法 |
| --- | --- | --- |
| Android 8.0 及以上 | [已签名 APK](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/v0.1.11/WanderDial-0.1.11.apk) | 在手机上打开 APK，按提示安装。 |
| Windows 10 / 11 x64 | [便携版 ZIP](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/v0.1.11/WanderDial-Windows-x64-0.1.11.zip) | 完整解压，双击 `WanderDial.exe`。请保留同目录的 DLL 和 `ui` 文件夹。 |
| Chrome / Edge 桌面版 | [扩展 ZIP](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/v0.1.11/WanderDial-Chrome-Edge-0.1.11.zip) | 解压到固定文件夹，按下方说明加载扩展。 |

[发布说明与源码](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/tag/v0.1.11) · [SHA-256 校验值](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/v0.1.11/SHA256SUMS.txt) · [电脑端详细指南](docs/desktop.md)

Windows 版需要 .NET Framework 4.8 和 [WebView2 运行时](https://developer.microsoft.com/microsoft-edge/webview2/)。程序尚未进行 Windows 代码签名，首次启动可能显示未知发布者提示。

**安装浏览器扩展**

1. 在地址栏打开 `chrome://extensions` 或 `edge://extensions`。
2. 开启「开发者模式」，点击「加载已解压的扩展程序」，选择直接包含 `manifest.json` 的文件夹。
3. 在工具栏固定「世界之声」。点击图标就能收听，点击右上角的展开按钮可打开完整播放器。扩展尚未上架商店，安装后请保留解压文件夹。

## 切换语言

应用默认跟随系统语言。中文环境显示简体中文，其他语言环境显示英文。浏览器扩展以浏览器的界面语言为准。

- **Android**　点右上角「＋」→「界面语言 · Language」，也可以点左上角应用名称进入「关于」后选择语言。
- **Windows 和浏览器扩展**　打开「设置与更新 / Settings」，在顶部选择语言。

可以选择「跟随系统」「简体中文」或「English」。每个客户端会记住自己的选择。地区、类型和操作提示随界面切换，电台原名、自建名称、收藏和历史保持不变。旧版用户需要先升级应用，单独更新目录不会增加语言选项。扩展升级时请将文件解压到原文件夹，再到扩展管理页重新加载。

## 开始收听

- **找电台**　点「全球」选择国家或地区，选择「中国」后可继续按地区筛选。地区列表中的中国香港、中国澳门、中国台湾均可按完整名称搜索。也可以搜索台名、地区或类型，试试 `英国 BBC`。电脑上按 `Ctrl+K` 可直接搜索。
- **切换播放源**　点播放器爱心右侧的双箭头（⇄），即可查看和选择同一电台的其他线路。开播或播放中连续 5 秒无响应时，播放器会尝试下一条线路。只有一个源时会重试一次。多条线路都失败时，可以点「重新连接」或「选择播放源」。仍可长按安卓电台或点击「···」查看详情。
- **收藏与定时**　点爱心收藏电台，在「最近」里找回听过的电台。点月亮可设置 15 至 120 分钟后停止播放。
- **后台播放**　Android 支持系统媒体控制。Windows 最小化后可在系统托盘控制播放。关闭扩展弹窗后，保持浏览器运行即可继续收听。
- **添加自己的电台**　点「＋」输入 HTTP 或 HTTPS 直播地址，或导入 UTF-8 编码的 M3U 电台列表。每次最多 1 MB、1,000 个电台。HLS 直播请直接粘贴播放地址。

### 电脑端快捷键

在播放器窗口或扩展弹窗中使用。输入或选择内容时，方向键和空格保留原来的作用。焦点在按钮上时，空格会按下该按钮。

| 按键 | 操作 |
| --- | --- |
| `←` / `→` | 上一台 / 下一台 |
| `空格` | 播放或停止 |
| `M` | 静音或恢复音量 |
| `Ctrl+K` | 定位到搜索框并选中已有内容 |

## 电台从哪里来

目录基于 [Radio Browser](https://www.radio-browser.info/) 社区的公开数据。下表是 **0.1.11 随包目录**在 2026 年 12 月 16 日的快照，在线更新后的数量会变化。

| 范围与检测记录 | 电台 | 播放线路 | 有备用线路的电台 |
| --- | ---: | ---: | ---: |
| [中国（CN）](docs/CN-check.md) | 1,412 | 2,332 | 517 |
| [其他地区](docs/world-check.md) | 54,036 | 59,715 | 4,505 |
| **合计** | **55,448** | **62,047** | **5,022** |

### 目录如何更新

[GitHub Actions](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/actions/workflows/catalog.yml) 计划在每周一北京时间 03:37 检查已有线路和新增候选。检测会尝试解码音频，对 HLS 直播还会检查分片是否更新。新线路通过检测后才会加入，已有线路一次失败会先降低优先级，连续多轮失败后才考虑移除。详见[检测与发布规则](docs/updates.md)。

从 0.1.3 起，应用在启动或回到前台时自动检查目录更新，每 24 小时最多一次。目录有变化时，客户端会下载约 6 MB 的文件，校验通过后再切换。更新失败时仍可使用本机目录。**更新电台列表无需重新安装应用**，升级应用本身仍需下载新版本。

各端都可以手动检查、查看上次检查时间或关闭自动更新。Android 用户点右上角「＋」或左上角「世界之声」，选择「播放源更新」。在 Windows 和浏览器扩展中，打开「设置与更新」即可。

**播放源更新**（0.1.8 起支持镜像和离线包）

- Android 点「＋」→「播放源更新」。Windows 和扩展打开「设置与更新」。点「立即更新」可以随时检查，关闭每日自动检查也能使用。
- 「自动切换」先连接 GitHub，失败后尝试 jsDelivr。也可以固定选「GitHub 直连」或「jsDelivr 镜像」。镜像有时会比 GitHub 稍晚同步，实际可用性取决于网络。
- 如果两条线路都不可用，请能访问 GitHub 的朋友[下载最新离线包](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/catalog-v1/WanderDial-stations.airdial)，把 `WanderDial-stations.airdial` 传给你。点「导入离线包」，选择收到的文件。只导入可信文件。导入不需要访问 GitHub，也不会覆盖自建电台。M3U 自建列表请从「＋」单独导入。

## 隐私与反馈

收藏、搜索、收听记录和自建电台都在本机处理，各设备独立保存。目录更新时，能匹配的收藏和历史记录会使用新线路。自建电台及未匹配的记录会保留。

- 设备直接连接电台，世界之声不存储或转播节目，也没有分析服务。电台及其服务商可收到 IP 地址等请求信息。部分线路使用未加密的 HTTP，请优先选择 HTTPS，只导入可信来源。
- 在线更新按所选线路访问 GitHub 及其文件服务器或 jsDelivr，它们会收到网络请求信息。扩展需要访问不同域名下的直播和分片，因此申请 HTTP 和 HTTPS 网站权限。扩展不读取网页内容或浏览历史。
- 电台可能临时停播或限制收听地区。分类由台名和标签推断，同名台偶尔会被误合并。遇到失效线路、错误归类或合并问题，请[提交 Issue](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/issues/new)，附上台名、地区、使用平台、线路域名和现象。请勿公开个人信息、私有地址或带令牌的完整网址。

## 构建与维护

源码包含 Android 客户端 `app/`、Windows 和扩展共用的界面与播放器 `clients/`，以及目录生成和检测脚本 `scripts/`。仓库已包含 `app/src/main/assets/stations.pack`，这是经 gzip 压缩的 SQLite 目录，构建客户端时无需重新检测电台。

<details>
<summary><strong>构建 Android、Windows 和浏览器扩展</strong></summary>

### Android

准备 JDK 17、Android SDK Platform 36 和 Build Tools 35.0.0。用 Android Studio 打开仓库根目录，或设置 `JAVA_HOME` 和 `ANDROID_HOME` 后运行以下命令。

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Linux 和 macOS 将命令开头换成 `./gradlew`。Robolectric 测试覆盖检索、翻页、导入、持久化、界面渲染、线路切换和定时停止。测试预览位于 `app/build/previews/`。

- 调试版位于 `app/build/outputs/apk/debug/app-debug.apk`，包名带 `.debug` 后缀。
- 待签名的发布包位于 `app/build/outputs/apk/release/app-release-unsigned.apk`。

### Windows 与扩展

Windows x64 需要 Node.js 24 和 .NET Framework 4.8。在仓库根目录运行以下命令，两个 ZIP 会生成在 `out/` 下。

```powershell
npm ci --prefix clients
./clients/build.ps1
```

只构建扩展时，在安装依赖后运行 `node clients/build.mjs`，从 `out/` 加载扩展文件夹。详见[构建与实播测试说明](docs/desktop.md)。

</details>

<details>
<summary><strong>从头重建电台目录</strong></summary>

日常更新由 [Radio catalog](.github/workflows/catalog.yml) 完成。以下命令用于重新生成内置快照，最后一步会写入 `app/src/main/assets/stations.pack`。使用 Python 3.11 或更高版本，通过 [Radio Browser API](https://api.radio-browser.info/) 获取社区标记可用的记录，先检测 CN，再检测其余地区。第一步也可加 `--input stations.json` 使用已有的 JSON 数组。

```sh
python scripts/catalog.py --save-export out/stations.json
python -m pip install aiohttp av numpy Babel
python scripts/probe_cn.py out/raw.pack out/check.jsonl
python scripts/probe_cn.py out/raw.pack out/check.jsonl --attempt 2 --all
python scripts/probe_cn.py out/raw.pack out/check.jsonl --attempt 3
python scripts/filter_cn.py out/raw.pack out/check.jsonl out/cn.pack out/report.csv
python scripts/probe_world.py out/cn.pack out/world.jsonl
python scripts/probe_world.py out/cn.pack out/world.jsonl --attempt 2 --jobs 48 --timeout 18 --connect 10
python scripts/probe_world.py out/cn.pack out/world.jsonl --attempt 3 --jobs 40 --timeout 20 --connect 12
python scripts/test_world.py
python scripts/filter_world.py out/cn.pack out/world.jsonl app/src/main/assets/stations.pack out/streams.csv out/regions.csv --export out/stations.json
```

每次重新生成请使用新的导出和日志文件名。同一范围的多轮检测共用一份日志，中断后可以按原命令续测。建议各轮间隔至少一分钟，必要时追加第 4 或第 5 轮。可降低 `--jobs` 和 `--host-jobs` 控制并发，`probe_world.py` 可加 `--system-proxy` 使用本机 HTTP 代理。

全量检测会读取第三方直播，流量较大，结果受网络和时段影响。发布前检查报告、别名、会话参数和变更地址，运行 `python scripts/update_catalog.py check`。同步更新 Android 测试的预期数量、`CatalogUpdates.BUNDLED_REVISION` 和 `clients/ui/catalog.js` 中的内置摘要及版本时间，再重新构建测试。原始导出、逐地址日志和明细请留在本地。

</details>

<details>
<summary><strong>签名与发布</strong></summary>

GitHub Actions 分开处理 [Android 构建](.github/workflows/android.yml)、[目录更新](.github/workflows/catalog.yml)和[安装包发布](.github/workflows/publish.yml)。发布密钥保留在本机。可使用 Android Studio 签名，或在 Windows 上运行 `./scripts/sign.ps1` 为已构建的发布包签名。

仅在为全新应用创建签名凭据时使用 `./scripts/sign.ps1 -Initialize`。后续更新请沿用原有凭据，递增 `app/build.gradle` 中的版本号。凭据默认保存在当前用户的 `.android/airdial-signing` 中，请加密备份密钥和密码文件，切勿提交或上传到 Releases。

正式发布前，在实体手机上复查锁屏播放、蓝牙耳机断开、来电、弱网切换和定时停止。签名通过后，核对安装包及 SHA-256 校验值。发布工作流中的版本、文件名、输入提交和摘要都需要与待发布文件一致。

</details>

## 致谢与权利说明

感谢 [Radio Browser 社区](https://www.radio-browser.info/) 提供公开目录。Android 使用 [AndroidX Media3](https://developer.android.com/media/media3/session/background-playback)，电脑端使用 WebView2、hls.js 和 sql.js 等组件。相关许可见[第三方说明](docs/NOTICE.md)。项目目前未为原创代码指定许可证。

目录数据的许可不涵盖广播节目、台名或商标。世界之声不绕过付费、登录或地区限制。请遵守所在地规则及电台条款，分发前核对所需授权。权利人可通过 [Issues](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/issues) 联系维护者更正或移除条目。

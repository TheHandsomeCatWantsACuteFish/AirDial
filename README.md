# 波间 · AirDial

波间是一款免费的中文网络收音机，可在 Android、Windows、Chrome 和 Edge 上收听。无需注册，没有广告。三个客户端共用电台目录，内置 55,448 个电台，支持在线更新、搜索、收藏、自动换线和睡眠定时。收听时设备直接连接电台。

## 下载安装

| 平台 | 0.1.3 正式版 | 使用方法 |
| --- | --- | --- |
| Android 8.0+ | [下载已签名 APK](https://github.com/TheHandsomeCatWantsACuteFish/AirDial/releases/download/v0.1.3/AirDial-0.1.3.apk) | 在手机上打开安装包 |
| Windows 10 / 11 x64 | [下载便携版 ZIP](https://github.com/TheHandsomeCatWantsACuteFish/AirDial/releases/download/v0.1.3/AirDial-Windows-x64-0.1.3.zip) | 完整解压，双击 `AirDial.exe`。最小化后在系统托盘继续播放 |
| Chrome / Edge 桌面版 | [下载扩展 ZIP](https://github.com/TheHandsomeCatWantsACuteFish/AirDial/releases/download/v0.1.3/AirDial-Chrome-Edge-0.1.3.zip) | 解压，打开扩展管理页面，启用开发者模式并加载解压后的文件夹 |

[发布页与源码](https://github.com/TheHandsomeCatWantsACuteFish/AirDial/releases/tag/v0.1.3) · [SHA-256 校验文件](https://github.com/TheHandsomeCatWantsACuteFish/AirDial/releases/download/v0.1.3/SHA256SUMS.txt) · [电脑端安装与构建说明](docs/desktop.md)

Windows 便携版未作 Authenticode 签名，首次运行可能收到未知发布者提示。浏览器扩展尚未上架商店，安装时请保留解压后的文件夹。应用程序升级需下载新版本，电台目录单独在线更新。

<img src="docs/windows.png" width="630" alt="波间 Windows 版的电台列表和播放器">
<img src="docs/extension.png" width="235" alt="浏览器扩展正在播放 Jazz24">

## Android 收听指南

<img src="docs/home.png" width="270" alt="波间首页，播放器下方可以按地区和节目类型挑选电台">

使用 Android 8.0 或更新版本。安装发布者提供的签名 APK 后，点一行电台即可播放。直播会消耗网络流量。

- 点「全球」选择国家或地区，进入「中国」后可继续选地区。类型栏可以左右滑动。
- 用放大镜搜索台名、地区或类型。例如在「发现」中输入 `英国 BBC`。
- 有备用线路的电台会在台名下方显示线路数。长按电台或点播放器的「···」可手动切换。连接失败时播放器会依次尝试剩余线路，单线路电台会重试一次。
- 点爱心收藏，点月亮设置 15 至 120 分钟的睡眠定时。支持后台播放和系统媒体控制。
- 点加号添加 HTTP 或 HTTPS 直播地址，也可导入 UTF-8 编码的 M3U、M3U8 电台列表。每次最多 1 MB、1,000 个电台。HLS 直播请直接输入播放网址，分片清单不能当作电台列表导入。

## 在线更新

从 0.1.3 开始，更新电台列表无需重新安装。Android 点右上角「＋」或左上角「波间」，进入「电台列表更新」。Windows 和浏览器扩展点「设置与更新」，可立即检查、查看上次检查时间或关闭自动更新。旧版需要先升级一次。

应用打开或回到前台时，每 24 小时最多自动检查一次。列表未变时只读取很小的版本清单。列表变化时，下载约 6 MB 并在后台校验，可能使用移动流量。无法访问 GitHub 或验证失败时继续使用本机目录。

GitHub Actions 计划每周一北京时间 03:37 检查线上目录的全部线路和新增候选。详见[自动检测与发布说明](docs/updates.md)及[运行记录](https://github.com/TheHandsomeCatWantsACuteFish/AirDial/actions/workflows/catalog.yml)。

## 目录与隐私

0.1.3 版使用 [Radio Browser](https://www.radio-browser.info/) 的公开目录，初始快照日期为 2026 年 12 月 16 日。内置 **55,448 个电台、62,047 条线路**，其中 5,022 个电台有备用线路。后续每次在线更新的数量以实际下载的目录为准。

| 目录范围 | 电台 | 线路 | 有备用线路的电台 |
| --- | ---: | ---: | ---: |
| [CN 目录的原始核验记录](docs/CN-check.md) | 1,412 | 2,332 | 517 |
| [其余地区的原始核验记录](docs/world-check.md) | 54,036 | 59,715 | 4,505 |

升级后，能匹配到新目录的收藏和收听历史会改用新线路。自建电台以及无法匹配的个人记录仍然保留。某些电台在不同国家、网络或时段的可用性会有变化。

第三方可能修改地址、暂停直播、限制收听地区。相同地区的同名台可能合并，分类由标签和台名推断。发现错误可向目录社区反馈，或在本仓库提 issue，注明台名、地区、线路域名和问题。请勿附上个人信息、私有链接、密钥或带令牌的完整网址。

- 电台检索、收藏和收听记录都在本机处理。应用不设账号系统、广告、分析服务或音频中转服务器。卸载会移除应用内的数据。
- 检查更新和下载目录时会连接 GitHub 及其文件服务器。它们会收到 IP 地址和请求信息。应用不会上传收藏、搜索、收听历史或自建地址。
- 播放时电台及其服务商会收到 IP 地址等网络请求信息。部分第三方线路只提供未加密的 HTTP，优先选 HTTPS。请只从可信来源导入电台。
- 目录数据的公开许可不涵盖广播节目、名称或商标。项目不提供节目文件，不绕过付费、登录或地区限制。请按所在地规则和电台条款收听。对外分发前请核对内容授权、资质和备案要求。权利人需要更正或移除条目时，可通过仓库 issue 联系维护者。

## 从源码构建

准备 JDK 17、Android SDK Platform 36 和 Build Tools 35.0.0。可在 Android Studio 中打开仓库根目录，或者设置 `JAVA_HOME` 和 `ANDROID_HOME` 后运行以下命令。首次构建需要下载依赖，无需重新获取电台目录。

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Linux 和 macOS 将命令开头换成 `./gradlew`。测试使用 Robolectric 运行，覆盖目录检索、翻页、导入、持久化、页面渲染、切换故障线路及定时停止。测试预览在 `app/build/previews/`。屏幕截图由 Android 测试环境渲染。

| 文件 | 用途 |
| --- | --- |
| `app/build/outputs/apk/debug/app-debug.apk` | 调试版，包名带 .debug 后缀 |
| `app/build/outputs/apk/release/app-release-unsigned.apk` | 待签名的发布包 |
| `app/src/main/assets/stations.pack` | 经 gzip 压缩的 SQLite 电台目录 |
| `scripts/catalog.py` | 生成目录的 Python 脚本 |

## 从头重建初始目录

日常更新由 [Radio catalog](.github/workflows/catalog.yml) 自动完成。以下步骤用于重新生成初始快照。发布前需清理会话参数、核验变化的地址，并运行 `python scripts/update_catalog.py check` 检查分发包。更换内置快照时，请同步更新安卓测试的预期数量。

使用 Python 3.11 或更高版本。以下命令通过 [Radio Browser API](https://api.radio-browser.info/) 获取社区标记可用的记录，先检测 CN，再检测其余地区。保留本轮的原始导出，便于区分不同地区的同名电台。也可在第一步加 `--input stations.json` 指定已有的 JSON 数组。客户端不会在后台下载目录。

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

请为每次更新指定新的导出文件名和记录文件名。同一范围内各轮共用一份日志。中断后可按原命令续测。建议给清单留出至少一分钟的刷新时间，再复测。必要时增加第 4 或第 5 轮，可降低 `--jobs` 和 `--host-jobs` 控制并发。已在系统中启用本机 HTTP 代理的环境，可为 `probe_world.py` 添加 `--system-proxy` 使用现有设置。

脚本会直接读取第三方直播，完整检测消耗较多流量，结果受网络和时段影响。生成后请核对报告、别名和数量，重新构建并测试。原始导出、检测日志和地址明细留在本地。

## 维护与发布

GitHub Actions 分开处理 Android 构建和目录更新。构建任务运行测试并保留调试 APK，不持有 Android 发布密钥。目录任务只发布电台数据。正式发布 APK 可使用 Android Studio 的签名功能，或在 Windows 上运行 `./scripts/sign.ps1` 为已构建的发布包签名。

首次建立**全新应用**的签名凭据时使用 `./scripts/sign.ps1 -Initialize`。后续更新务必沿用原有凭据，递增 `app/build.gradle` 里的版本号并重新构建。脚本默认将凭据保存在当前用户的 `.android/airdial-signing` 中。密钥和密码文件应一起加密备份，切勿提交到仓库或上传至 Releases。签名和校验通过后，发布 `out/` 中的 APK 与同名 SHA-256 校验文件。

发布前请用实体手机复查锁屏收听、蓝牙耳机断开、来电抢占音频、弱网切换和定时停止。Android 机型和电池策略可能影响后台行为。

## 致谢

目录来自 [Radio Browser 社区](https://www.radio-browser.info/)，其网站将目录数据标为公有领域。播放使用 [AndroidX Media3](https://developer.android.com/media/media3/session/background-playback)。构建使用 Gradle Wrapper。相关组件遵循各自的许可，见 [第三方说明](docs/NOTICE.md)。

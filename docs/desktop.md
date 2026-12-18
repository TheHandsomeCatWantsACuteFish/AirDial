# 电脑上收听世界之声

<img src="windows.png" width="620" alt="世界之声 Windows 主窗口">
<img src="extension.png" width="230" alt="世界之声浏览器扩展弹窗">

从 [GitHub Releases](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/latest) 的 Assets 下载对应平台的压缩包。名称带有 Source code 的压缩包供开发者使用。

## Windows 便携版

适用于 64 位 Windows 10 / 11，需 .NET Framework 4.8 和 [Microsoft Edge WebView2 运行时](https://developer.microsoft.com/microsoft-edge/webview2/)。完整解压到可写文件夹，保留同目录下的 DLL 和 ui 子目录。双击 WanderDial.exe 启动。此版没有 Windows 代码签名。可在 PowerShell 用 `Get-FileHash 文件路径` 比对发布页的 SHA256SUMS.txt。

点击最小化会隐藏到系统托盘。双击托盘图标可以恢复窗口，右键可以停止或退出。点击窗口关闭按钮会结束收听。收藏、偏好和更新目录保存在当前用户的 `%LOCALAPPDATA%\AirDial` 下。

## Chrome 或 Edge 桌面版

建议使用最新的桌面浏览器，扩展使用 Manifest V3、后台音频页面和 Chrome 116 起提供的上下文查询接口。

1. 下载 `WanderDial-Chrome-Edge-0.1.12.zip`，解压到准备长期保留的文件夹。
2. 在 Chrome 地址栏打开 `chrome://extensions`，或在 Edge 地址栏打开 `edge://extensions`。
3. 启用「开发者模式」，点击「加载已解压的扩展程序」或「加载解压缩的扩展」，选中**直接包含 manifest.json 的文件夹**。
4. 在扩展菜单中固定「世界之声」。点击图标收听，关闭弹窗后可以继续播放。右上角的展开按钮可打开完整播放器。要停止播放，点播放器中的方形停止键。

详见 [Chrome 加载扩展说明](https://developer.chrome.com/docs/extensions/get-started/tutorial/hello-world#load-unpacked) 和 [Edge 加载扩展说明](https://learn.microsoft.com/microsoft-edge/extensions/getting-started/extension-sideloading)。开发者模式下更新程序时，将新版本解压到原文件夹并在扩展管理页面重新加载。移动文件夹或卸载扩展可能丢失个人记录。

扩展请求访问 HTTP 和 HTTPS 网站的权限，以连接不同域名下的电台、HLS 分片和 GitHub 或 jsDelivr 上的目录。扩展没有网页内容脚本，不读取网页内容或浏览历史。使用[离屏文档](https://developer.chrome.com/docs/extensions/reference/api/offscreen)播放，退出浏览器后会停止。部分工作或学校管理的浏览器可能不允许自行安装扩展。

## 界面语言

打开「设置与更新 / Settings」，顶部可以选择「跟随系统」「简体中文」或「English」。Windows 默认跟随系统界面语言，浏览器扩展跟随浏览器界面语言。英文环境下电台名称保留原文。设置会保存在本机，修改时不需要重新开始收听。同一浏览器配置中的弹窗和完整播放器会同步切换。

## 搜索和更新

用 Ctrl K 搜索，例如输入「英国 BBC」。选择中国后可继续按地区筛选。点击月亮可定时停止。加号支持手工添加直播地址及导入 UTF-8 编码的 M3U 列表。各终端独立保存个人数据。直播受地区、网络、编解码器和电台策略影响。

点播放器爱心右侧的双箭头（⇄）可直接选择线路，勾号标出当前源。开播或播放中连续 5 秒无响应，会自动尝试同一电台的下一个源。仅有一个源时，播放器重试一次。所有线路都失败后，点「重新连接」从主线路开始重试。有备用线路时也可点「选择播放源」。

多线路电台会显示线路编号，例如 `2/3` 表示正在用第 2 条线路，共有 3 条可选。下次点同一电台时，播放器优先尝试最近收听记录中播通过的线路。点双箭头仍可手动选择其他线路。

在播放器内按 `←` 或 `→` 切台，按 `空格` 播放或停止，按 `M` 静音或恢复音量，按 `Ctrl+K` 搜索。输入文字、操作下拉菜单或打开弹窗时，方向键不会切台。焦点在按钮上时，空格会按下该按钮。可在「设置与更新 → 键盘快捷键」中查看说明。

内置目录可离线浏览，直播需要联网。点击「设置与更新」可手动检查更新或关闭每日自动检查。与 Android 共用 catalog-v1 清单和压缩数据库。先校验文件大小、SHA-256、版本及电台数量，再写入本机缓存。更新失败时继续使用此前可用的目录。

可在「设置与更新」的「播放源更新」中选择自动切换、GitHub 直连或 jsDelivr 镜像。[下载最新离线包](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial/releases/download/catalog-v1/WanderDial-stations.airdial)。在扩展中，建议先点右上角展开完整播放器，避免关闭弹窗中断下载。用「导入离线包」打开可信来源的 `.airdial` 文件，无需登录或联网。

## 本地开发

在 Windows x64 上安装 Node.js 24 和 .NET Framework 4.8，使用 PowerShell 在仓库根目录执行以下命令。

```powershell
npm ci --prefix clients
./clients/build.ps1
```

脚本会下载并校验固定版本的 WebView2 SDK，以系统 C# 编译器生成桌面程序，输出两个压缩包到 out 目录。只构建扩展可运行 `node clients/build.mjs`。如果替换内置目录，请同时更新 clients/ui/catalog.js 里的内置摘要及版本时间。

```powershell
./clients/node_modules/.bin/playwright.cmd install chromium
node clients/test-streams.mjs
node clients/test-layout.mjs
node clients/test-listening.mjs
node clients/test-offline.mjs
node clients/test-background.mjs
node clients/test.mjs
$env:TEST_CHANNEL = 'msedge'
node clients/test.mjs
```

布局测试覆盖中英文、小窗口、长电台名、定时器和 M3U 导入。收听测试用本地音频验证备用线路、重新打开后从收藏收听和手动选源。后台测试连接本机模拟的 8 条无响应线路，检查超时切换、停止和睡眠定时。

实播测试使用临时浏览器配置，通过 Chrome for Testing 和已安装的 Edge 联网检查 HLS、直接音频流、备用线路、更新校验及关闭页面后的播放。部分测试依赖实时网络和电台在线状态。Windows 版可在临时工作目录中使用 `WanderDial.exe --smoke-test`，会在独立配置中静音测试两种直播及更新，保存窗口截图和测试日志后退出。

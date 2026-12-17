# 在线电台目录维护

## 自动运行

在仓库的 **Actions → Radio catalog** 查看运行情况。工作流使用 UTC 周日 19:37，换算为北京时间周一 03:37。要临时全量检查，选择默认分支的 **Run workflow → refresh**。检测可能持续数小时，请勿同时启动多份任务。

GitHub 只在默认分支运行定时任务。高峰期可能延迟，公开仓库连续 60 天无活动时，定时工作流可能自动停用，可以在 Actions 中重新启用。参见 [GitHub 定时任务说明](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#schedule)。

## 每周处理过程

1. 下载 `catalog-v1` 发布页的上次清单和目录，比对 SHA-256 与长度。从 Radio Browser 分页获取最新候选，每页 3,000 条。下载中断时按页重试，按记录编号去重。将上版所有地址和候选取并集，结合地区、别名、平台频道编号等归并。已收录的最终播放入口优先，避免同一来源换个名称反复加入。
2. 读取公开音频短片段并解码。首轮检查全部地址，间隔至少 75 秒后重试失败和 HLS 地址，必要时执行第三轮。HLS 还要求尾部分片地址变化或序号递增。遇到服务限流时跳过该轮重试。不会储存或发布音频。
3. 新线路只在验证通过后进入目录。已收录线路一次失败会排在通过验证的线路之后。若在两个不同 UTC 日期的连续发布轮次都失败，才会移除。遇到 403、451 或 429 时暂缓剔除。含 20 条以上旧线路的地区若通过率不足一半，该地区暂停清退。地区标注来自社区，云端检测结果可能与用户所在网络不同。
4. 若社区下载失败、检测不完整、旧线路通过率低于 70%、移除超过 15% 的旧地址或数据库完整性检查失败，终止本次更新。日志摘要给出新增、移除、暂时保留数和暂停清退的地区。下次从最后一次成功发布的目录重新开始。
5. 探测任务只有仓库读取权限，不保存 Git 凭据。独立发布任务使用该次运行临时的 `GITHUB_TOKEN` 和 [contents 写入权限](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax#permissions)。无需个人令牌或 Android 签名密钥。只上传目录和清单，原始导出和逐地址日志不对外分发。

## 首次发布和恢复

工作流第一次随 main 分支推送时，用经过核验的内置快照初始化 `catalog-v1` 预发布。它包含 `manifest.json` 和以内容摘要命名的 `stations-<sha256>.pack`。后续只有定时触发和手动 refresh 会进行全量更新。手动 seed 仅用于还没有该发布页的仓库，不会覆盖现有目录。

新目录先上传、回读校验，再切换清单。应用从所选的 HTTPS 线路下载，核对长度、摘要、版本、解压大小、SQLite 完整性、表结构及台站和线路计数。新目录写入应用私有存储，不改动 APK。清单和文件来自同一受信任仓库，摘要用于检查内容一致性。更新失败时仍可使用本地目录。

丢失或损坏的本地缓存会回退到随包目录。若维护者需要回滚，选择保留的旧目录，在核验后使用更大的 revision 重新发布相应清单。不能直接降低 revision。

## 0.1.8 的镜像与离线包

默认线路保留 GitHub Releases 的 `catalog-v1`。在应用里选择「自动切换」，GitHub 无法连接时会尝试 [jsDelivr 的 GitHub 分支地址](https://github.com/jsdelivr/jsdelivr#github)。如果已读到有效清单，下载文件时换线仍使用同一个 SHA-256。固定线路模式只请求对应服务。镜像有缓存延迟，各地网络的可用性可能不同。

工作流的 `distribute` 任务回读已发布的目录并校验。它会在 `catalog-v1` 中附加 `WanderDial-stations.airdial`，同时以快进方式更新独立分支 `airdial-data`，供 jsDelivr 读取。分支包含清单、本次压缩目录以及不同内容的上版目录，便于缓存尚未刷新的客户端使用。首次部署这份工作流时，如果已有目录，推送触发的任务可直接同步。也可手动运行 **Radio catalog → mirror**，无需重新检测全库。同步失败时，GitHub 直连仍能使用原有发布页。发布后应验证镜像的清单版本与目录摘要。

离线文件首行是单行 UTF-8 JSON 清单，以 LF 结束，随后是原始 gzip 目录。文件校验可发现损坏或截断，不能证明发送者身份。仅导入信任的发布者或联系人提供的文件。离线导入不会从文件内的地址联网下载。下面的命令可在本机从同一轮清单和目录生成离线包，不会上传文件。

```sh
python scripts/catalog_files.py manifest.json stations.pack WanderDial-stations.airdial
```

## 维护自己的分支

GitHub Actions 构建会使用当前仓库的 GITHUB_REPOSITORY。自行从源码构建时，可通过 `-PcatalogRepo=用户名/仓库名` 指定自己的公开仓库。默认使用 [WanderDial](https://github.com/TheHandsomeCatWantsACuteFish/WanderDial)。桌面与扩展版在 `clients/ui/catalog.js` 中指定 `repository`。分支仓库首次使用时需先启用 Actions，并在空发布页运行一次 seed。

初始目录从 0.1.2 的 62,078 条线路中移除了临时会话或签名参数，复测了 589 个改动后的不同地址。未通过复测的地址以及清理后重复的入口不保留，最终减少 31 条线路、20 个电台。

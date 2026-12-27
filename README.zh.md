# Twinbox

[English](README.md) · [Русский](README.ru.md) · **简体中文**

[网站](https://twinbox.yukh.net/zh/) · [文档](https://twinbox.yukh.net/zh/docs/) · [更新日志](CHANGELOG.zh.md)

适用于 Android TV 和安卓手机的轻量级 IPTV、SMB 和 DLNA 播放器。

安卓应用、照片配对服务和云备份服务的源代码均采用 [Apache 2.0](LICENSE) 许可证。
本仓库包含 Twinbox **26.12.27.141** 的源代码。

- IPTV：通过 M3U、Xtream 或服务提供商的 `get.php` 链接添加播放列表。
  支持频道分组、频道编号、台标和 XMLTV 节目单。
- SMB：使用服务器地址、用户名和密码连接 SMB 服务器，浏览共享文件夹并将其加入收藏。
  支持通过 HTTP Range 快进和快退，也可以从上次停止的位置继续播放。
- DLNA / UPnP：发现局域网中的媒体服务器并浏览其中的文件夹。
- 使用 **打开链接** 播放 HTTP 或 HTTPS 媒体（包括 HLS），或通过 TCP 播放 RTSP 流。
  [网络播放说明](https://twinbox.yukh.net/zh/docs/#network-media)。
- 界面针对电视遥控器设计，支持确认键、方向键、频道加减键和返回键。

## 照片和视频

打开**本机**，从图库选择照片和视频，或直接选择文件夹。从 Twinbox 中移除所选项目不会删除设备上的原文件。

查看本机或 SMB 照片时，可切换网格和列表、缩放和旋转照片、创建相册。长按文件夹并选择**幻灯片**即可包含子文件夹。启动前或播放时均可选择顺序或随机播放。在**照片和幻灯片**中设置音乐、过渡效果、定时和相框模式。

长按文件夹并选择**全部播放**即可连续播放视频，也可以包含子文件夹。播放时可切换顺序和循环模式，设置仅在本次播放期间有效。切换顺序后，本轮已播放的文件不会重复。

观看 SMB 视频时，连按两次确定键暂停，再按一次继续，按返回键隐藏菜单。播放文件时，连续按上或下键会从起始位置跳转 5、10、15、20 分钟，以此类推。左右键从 10 秒开始。

打开**设置 → 视频播放器 → 提前标记为已看**。默认情况下，在最后一分钟快进或切换到下一个文件时，当前视频会被标记为已看。播放器内置 AVI、RM、RAM、WMV 和 MPG/MPEG 播放支持。

在 Android TV 上打开**本机 → Google 相册**。用手机扫描二维码，核对验证码后选择照片或视频。测试期间仅限 Google OAuth 测试名单中的账号登录。加入 Google Play 测试不会自动获得此权限。所选内容仅在会话期间可用。点击**断开连接**或退出所选内容即可结束会话。在支持的手机上，可以在 Android 照片选择器中选择云端来源。

在手机上双击可关闭照片、幻灯片、IPTV 直播或 SMB 视频。双指捏合可缩放照片。在电视上暂停幻灯片时可以启动系统屏保，继续播放时屏幕会保持点亮。

在电视主菜单最后一行按 ↓ 可进入第一个可用分区。在**继续观看**上按 → 选中 ×，按确定键隐藏卡片并保留进度。按 ← 回到卡片。从这两个位置按 ↑ 都会返回原来的菜单项，按 ↓ 则选中下一行最左侧的第一张卡片。

设置分为六个部分，可以单独重置各组设置。返回主页或设置时，会恢复之前选中的卡片和滚动位置。

在 Android TV 上打开从 Google 相册中选择的内容，可切换为网格视图、排序、播放幻灯片或依次播放视频。电视唤醒后，Twinbox 会检查所选内容是否仍可访问。手机会优先使用拍摄日期排序。

## 更新提醒

有新版本时，“关于”图标会闪烁绿光。打开“关于”→“检查更新”即可手动检查。还可以设置检查间隔、查看上次成功检查的时间并打开 Google Play。Twinbox 不会自行安装更新。

在“关于”中，无需浏览器即可查看更新内容、版本记录和隐私政策。还可以复制设备和版本信息，或扫描电视上的二维码打开网站。

如果已获邀参加内部测试，可长按“检查更新”，为本机选择提醒渠道。版本号旁的 INTERNAL 表示已启用内部提醒。切换渠道不会授予 Google Play 测试权限。

## 开发范围

为了保持 Twinbox 轻量，应用功能范围保持固定。开发工作仅限于修复现有功能中的错误。

[在 GitHub 上报告问题](https://github.com/yukh975/twinbox/issues/new?template=bug_report.yml)。

## 安装

[**下载 APK · 26.12.27.141**](https://github.com/yukh975/twinbox/releases/download/v26.12.27.141/Twinbox-26.12.27.141.apk)

无需加入测试即可安装由 Google Play 签名的通用 APK。如需手动更新，请从 GitHub 下载新版本。 仅安装 APK 不会加入 Google Play 封闭测试。如需参与测试，请按以下步骤操作。

Twinbox 正在进行 [Google Play 封闭测试](https://twinbox.yukh.net/zh/#alpha)。
加入测试后，请在安卓手机或 Android TV 上使用同一个 Google 账号，通过 Google Play 安装和更新应用（`net.yukh.twinbox`）。

## 从源代码构建

准备 OpenJDK 17、Android SDK Platform 36 和 Build Tools 35.0.0。
运行以下命令，使用 Google Play 配置构建本地调试版 APK。

```sh
./gradlew :app:assembleDebug -PplayBuild=true -PappBuildDate=26.12.27 -PappBuildNumber=141
```

如需构建 F-Droid 版本，请参阅[构建说明](docs/fdroid/build.md)。

## 验证签名

请使用 Android SDK Build Tools 运行以下命令，核对签名证书的 SHA-256 指纹是否与下方一致。GitHub 上的 .sha256 文件用于校验 APK 文件本身。

`apksigner verify --print-certs Twinbox-26.12.27.141.apk`

`aa2198c99f684577363c2c3698e954e7e098e22ff26fed19089c3ef56c1540bf`

本地调试版使用不同的签名密钥，无法覆盖安装 Google Play 版本。

## 我们的项目

- [TermiPort](https://termiport.com/zh/)
- [3X-UI Manager](https://yukh.net/3x-ui-manager/)
- [货币换算器](https://f-droid.org/packages/net.yukh.currency/)
- [3X-UI 使用手册](https://github.com/yukh975/3X-UI-Manual)
- [netadm.pro](https://netadm.pro)

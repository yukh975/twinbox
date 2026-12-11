# Twinbox

[English](README.md) · [Русский](README.ru.md) · **简体中文**

[网站](https://twinbox.yukh.net/zh/) · [文档](https://twinbox.yukh.net/zh/docs/) · [更新日志](CHANGELOG.zh.md)

适用于 Android TV 和安卓手机的轻量级 IPTV、SMB 和 DLNA 播放器。

安卓应用和云备份服务的源代码均采用 [Apache 2.0](LICENSE) 许可证。
此仓库包含 Twinbox 26.12.11.116 的源代码。内置更新功能使用的已签名 APK
通过 GitHub Releases 发布。

- IPTV：通过 M3U、Xtream 或服务提供商的 `get.php` 链接添加播放列表。
  支持频道分组、频道编号、台标和 XMLTV 节目单。
- SMB：使用服务器地址、用户名和密码连接 SMB 服务器，浏览共享文件夹并将其加入收藏。
  支持通过 HTTP Range 快进和快退，也可以从上次停止的位置继续播放。
- DLNA / UPnP：发现局域网中的媒体服务器并浏览其中的文件夹。
- 使用 **打开链接** 播放 HTTP 或 HTTPS 媒体（包括 HLS），或通过 TCP 播放 RTSP 流。
  [网络播放说明](https://twinbox.yukh.net/zh/docs/#network-media)。
- 界面针对电视遥控器设计，支持确认键、方向键、频道加减键和返回键。

## 开发范围

为了保持 Twinbox 轻量，应用功能范围保持固定。开发工作仅限于修复现有功能中的错误。

[在 GitHub 上报告问题](https://github.com/yukh975/twinbox/issues/new?template=bug_report.yml)。

## 安装

新版本使用 Android 软件包标识符 `net.yukh.twinbox`，会与旧版 Twinbox 分开安装。
可以通过加密备份迁移设置。

从 [Releases](https://github.com/yukh975/twinbox/releases) 下载最新 APK。
在 Android TV 上，可以运行 `adb install -r`，也可以用文件管理器打开 U 盘中的 APK 进行安装。

如需检查更新，请在 Twinbox 中打开 **关于应用 → 更新 → 检查更新**。

## 从源代码构建

使用 OpenJDK 17 和 Android SDK 35。运行 `./gradlew :app:assembleDebug`
可构建用于本地测试的 APK。要构建移除内置更新功能的版本，请参阅
[F-Droid 构建说明](docs/fdroid/build.md)。

## 验证签名

APK 使用 Twinbox 的发布密钥签名。签名证书的 SHA-256 指纹为
`d3bfa6959ca492634df54bdaa37d4b3a13127703c57d14d2cfe87b316ee44bfe`。
应用在安装更新前会验证软件包及其签名。

## 我们的项目

- [TermiPort](https://termiport.com/zh/)
- [3X-UI Manager](https://yukh.net/3x-ui-manager/)
- [货币换算器](https://f-droid.org/packages/net.yukh.currency/)
- [3X-UI 使用手册](https://github.com/yukh975/3X-UI-Manual)
- [netadm.pro](https://netadm.pro)

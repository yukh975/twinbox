# Twinbox

[English](README.md) · [Русский](README.ru.md) · **简体中文**

[网站](https://twinbox.yukh.net/zh/) · [文档](https://twinbox.yukh.net/zh/docs/) · [更新日志](CHANGELOG.zh.md)

适用于 Android TV 和安卓手机的轻量级 IPTV、SMB 和 DLNA 播放器。

安卓应用和云备份服务的源代码均采用 [Apache 2.0](LICENSE) 许可证。
本仓库包含 Twinbox **26.12.21.125** 的源代码。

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

Twinbox 正在进行 [Google Play 封闭测试](https://twinbox.yukh.net/zh/#alpha)。
加入测试后，请在安卓手机或 Android TV 上使用同一个 Google 账号，通过 Google Play 安装和更新应用（`net.yukh.twinbox`）。

## 从源代码构建

准备 OpenJDK 17、Android SDK Platform 36 和 Build Tools 35.0.0。
运行以下命令，使用 Google Play 配置构建本地调试版 APK。

```sh
./gradlew :app:assembleDebug -PplayBuild=true -PappBuildDate=26.12.21 -PappBuildNumber=125
```

如需构建 F-Droid 版本，请参阅[构建说明](docs/fdroid/build.md)。

## 验证签名

在 Android 11 上通过 Google Play 安装的版本 123 使用的签名证书具有以下 SHA-256 指纹。

`aa2198c99f684577363c2c3698e954e7e098e22ff26fed19089c3ef56c1540bf`

本地调试版使用不同的签名密钥，无法覆盖安装 Google Play 版本。

## 我们的项目

- [TermiPort](https://termiport.com/zh/)
- [3X-UI Manager](https://yukh.net/3x-ui-manager/)
- [货币换算器](https://f-droid.org/packages/net.yukh.currency/)
- [3X-UI 使用手册](https://github.com/yukh975/3X-UI-Manual)
- [netadm.pro](https://netadm.pro)

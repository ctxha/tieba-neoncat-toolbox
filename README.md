# 贴吧氖猫工具箱（回复查询 + 一键签到 二合一版）

独立 Android 原生应用（Kotlin + Jetpack Compose + Material 3），采用独立包名 `com.tiebatoolbox.android`，与原版纯查回复项目 [tieba-reply-desk](https://github.com/ctxha/tieba-reply-desk) 完全独立、互不覆盖，可在同一台手机并存安装。

> **完全免费开源 · 谨防倒卖受骗**：本工具完全免费开源，唯一官方仓库为 `https://github.com/ctxha/tieba-neoncat-toolbox`。如果你是通过闲鱼、淘宝、群聊等渠道付费购买的，请立即申请退款并举报倒卖者！

## 二合一核心功能

### 1. 回复查询（免登录）
- **多方式定位账号**：支持贴吧个人主页链接、数字贴吧 ID（`tieba_uid` `cmd=309702`）、`tb.` 开头 `portrait` 或百度用户名，免登录直连贴吧客户端 Protobuf 接口采集公开回复。
- **自选双排序 + Excel 同步排列**：支持按「吧等级由高到低」或「发言数由多到少」自由切换，导出 `.xlsx` 工作簿同步按当前选择顺序排列。
- **流畅查看与精准跳转**：点进某吧「发言明细」或单条评论后切回「按吧汇总」（或按系统返回键）自动回到「全部贴吧」原滚动位置；详情抽屉提供「贴吧 App 打开」（`com.baidu.tieba://unidispatch/pb`）、「浏览器看主帖」与一键复制正文/链接。

### 2. 一键签到
- **双方式本地登录**：支持内置百度官方网页登录自动提取 Cookie（`BDUSS` / `STOKEN`），也支持直接手动粘贴 `BDUSS` 或完整 Cookie；支持多账号管理与切换。
- **客户端满经验逐吧签到**：通过纯 HTTPS 客户端接口 `c/s/login` 校验账号，合并拉取 `forumGuide` 与 `c/f/forum/like` 全部关注贴吧，逐个执行贴吧客户端 `c/c/forum/sign` 满经验签到，支持限流退避重试、失败吧单独重试、单吧点按补签与全部账号一键全签。
- **每日定时后台签到**：基于 AndroidX `WorkManager`，支持自定义每日定时签到时间与最近 30 次签到日志。

## 安全、隐私与 Root 手机风险提示

> [!WARNING]
> **Root 手机隐私与账号泄露风险提示**
>
> 1. 「一键签到」需要保存您的百度 `BDUSS` / `STOKEN` 会话凭证。虽然本应用无任何第三方服务器、已启用强制 HTTPS（`usesCleartextTraffic="false"`）、禁用云备份（`allowBackup="false"`）并使用 **Android Keystore（AES-256-GCM）** 对本机存储的凭证进行加密，但 **`BDUSS` 等价于百度账号已登录状态（权限较高）**。
> 2. **如果您使用的是已 Root、解锁特权或安装了不可信系统级模块（如恶意 Magisk/LSPosed 模块）的手机，恶意特权程序仍可能绕过系统沙盒、读取应用数据或 Hook 进程内存窃取您的 `BDUSS` 登录态，从而导致隐私与百度账号泄露风险！**
> 3. **安全建议**：
>    - **切勿在已 Root 或环境不可信的手机上使用「一键签到」保存 `BDUSS`**；
>    - 若仅使用「回复查询」功能，**完全无需登录**，本机不会保存任何账号凭证；
>    - 不再需要签到时，可点击账号卡片右侧删除图标立即清空本机凭证；
>    - 请仅从本官方仓库 Releases 下载安装包，谨防第三方二次打包注入木马。

## 合规与免责声明

本项目为免费开源技术学习、个人公开数据整理与本人账号日常签到工具，不提供绕过隐私设置、破解验证或突破平台访问限制的功能。

请严格遵守百度贴吧服务条款及相关法律法规，在合理范围与合理频率内使用。**严禁将本项目用于人肉搜索、“开盒”、网络暴力、骚扰他人、批量数据倒卖或任何违法及商业用途。** 使用者应对自身使用行为、设备安全及导出数据的保管承担全部法律责任。

## 下载与构建

- 直接下载：前往本仓库 [Releases 页面](https://github.com/ctxha/tieba-neoncat-toolbox/releases) 下载 `TiebaNeonCatToolbox-Android.apk`（支持 Android 8.0 及以上）。
- 源码构建（JDK 17 + Gradle 8.7 + Android SDK API 35）：

```bash
cd android
gradle testDebugUnitTest assembleRelease
```

项目采用 [MIT 许可证](LICENSE)，贴吧客户端协议格式参考了 [aiotieba](https://github.com/lumina37/aiotieba)。

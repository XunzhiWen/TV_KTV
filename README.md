# TVLyricStage · Google TV 客厅 KTV 逐字歌词大屏

一款运行在 **Google TV / Android TV** 上的客厅 K 歌歌词大屏应用：**手机点歌放歌，电视同步出声并全屏展示高清专辑封面与逐字高亮歌词**。保留完整的手机端会员曲库与个人歌单，不受 TV 版音乐软件版权删减的限制。

> A full-screen karaoke lyric display for Google TV / Android TV. Play from your phone's music apps (Bluetooth A2DP or Wireless ADB) while your TV renders album art and synced word-by-word lyrics.

---

## 三步极简上手

1. **安装 APK**：前往本仓库 [Releases](../../releases) 下载最新的 `TVLyricStage-v1.0.0-release.apk`，侧载安装到 Google TV / Android TV。
2. **手机蓝牙连电视**：在电视端打开应用确认处于 **蓝牙模式**（默认），再用手机蓝牙搜索并连接电视（支持蓝牙音频接收的电视会在连上后自动弹出歌词屏）。
3. **打开音乐软件播放**：在手机上打开 **KG（某蓝色国民音乐 App）**、网易云音乐、QQ 音乐、Apple Music 或 Spotify 播放歌曲，电视即刻出声并同步逐字歌词。

> 💡 **小提示**：如果蓝牙已出声但屏幕一直停在等待歌曲，可在电视设置浮层点一下「通知读取权限设置」，或展开下方第 1 条折叠说明执行一次授权命令（只需一次，永久有效）。唱完建议在手机控制中心断开电视蓝牙，以免下次回家自动回连。

---

## 遥控器按键

| 按键 | 功能 |
|---|---|
| **OK / 确认键 / 播放键** | 手机播放 / 暂停 |
| **左 / 右方向键** | 上一首 / 下一首 |
| **上 / 下方向键** | 微调歌词时间偏移（上键提前 `-0.1s` / 下键延后 `+0.1s`，蓝牙与无线调试独立记忆，默认 `+0.2s`） |
| **频道 + / −（或 Page Up/Down）** | 调节歌词字号（6 档：`0.8×` – `1.8×`） |
| **菜单键 / 返回键** | 打开设置浮层（切换连接模式、字号、偏移、蓝牙可发现、通知权限、退出） |

---

## 进阶设置与常见问题（点击展开）

<details>
<summary>1. 蓝牙能出声，但屏幕读不到歌名 / 歌词不动？（一行永久授权）</summary>

部分 Android TV 固件精简掉了图形化的「通知使用权」界面。应用会优先直连系统 `BluetoothMediaBrowserService`；若固件限制跨应用绑定，只需用电脑 ADB 连接电视执行**一次**以下授权即可（重启永久保留）：

```bash
adb connect <电视IP>:<端口>
adb -s <电视IP>:<端口> shell cmd notification allow_listener com.tvlyric.stage/com.tvlyric.stage.media.KtvNotificationListener
```

此外，如手机使用 **KG**，建议在手机软件设置里开启「车载 / 蓝牙歌词」，可获得最佳兼容体验（应用也同时支持标准专辑/歌名格式）。

</details>

<details>
<summary>2. 电视不支持蓝牙音箱接收？切换到「无线调试模式（备用）」</summary>

如果电视固件未开启 `Bluetooth A2DP Sink`（手机连不上电视放歌），可在电视应用设置浮层中将连接方式切为 **无线调试（备用）**，通过局域网无线 ADB + `scrcpy-server` 转发 48kHz 立体声 PCM 无损音频与播放进度：

1. 手机与电视连接同一个 Wi-Fi。
2. 手机进入 **设置 → 开发者选项 → 无线调试 → 使用配对码配对设备**（保持弹窗不关闭）。
3. 电视应用会自动发现配对端口，用遥控器输入 6 位配对码即可完成一次配对；以后唱歌前在手机下拉控制中心打开「无线调试」开关即可自动重连（切后台或退出电视应用后，手机自动恢复外放）。

</details>

<details>
<summary>3. 光纤（SPDIF）接声卡 / 功放时声音太大、手机调到一格还是很吵？</summary>

- **原因**：电视通过光纤输出到外接声卡或功放时通常是固定满幅数字信号，电视自身音量对其无效；而手机蓝牙默认开启了「绝对音量」，把调音交给电视处理，导致手机调不小。
- **解决办法**：
  - **方法 A（手机端调节）**：在手机 **设置 → 开发者选项** 中开启 **停用绝对音量**，随后断开并重连一次电视蓝牙，手机音量键即可直接缩放音频（注意该项为全局蓝牙设置，也会影响蓝牙耳机和车机）。
  - **方法 B（不动手机）**：直接调低声卡或功放上「电视输入」通道的物理音量旋钮。

</details>

<details>
<summary>4. 技术原理与兼容播放器说明（含 TCL 蓝牙替身）</summary>

- **TCL / Google TV 蓝牙音乐替身**：部分 TCL Google TV 固件虽然开启了 A2DP Sink，但缺少内置的 `com.tcl.audioplayer.ui.BluetoothActivity` 组件，导致手机连蓝牙瞬间抛出 `ActivityNotFoundException` 并断开。本应用注册了 `application/com.tcl.audioplayer.ui.BluetoothActivity` 的 `VIEW` 接收器，既保活蓝牙音频，又实现连蓝牙自动弹出歌词屏。
- **其他音乐 App**：蓝牙 AVRCP 与 ADB `MediaSession` 读取机制不绑定特定播放器，网易云音乐、QQ 音乐、Apple Music、Spotify 等标准上报歌名与歌手的 App 均可直接匹配逐字 / 逐行歌词与封面（B 站等非标准歌名标题的视频 App 命中率较低）。

</details>

<details>
<summary>5. 自行从源码编译</summary>

环境要求：JDK 17、Android SDK（`compileSdk 36`，`minSdk 26`）。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

如需构建正式签名 Release APK，在项目根目录创建 `keystore.properties`（已被 `.gitignore` 忽略，请勿提交）：

```properties
storeFile=keystore/release.jks
storePassword=<your-store-password>
keyAlias=<your-alias>
keyPassword=<your-key-password>
```

随后运行 `.\gradlew.bat :app:assembleRelease`。

</details>

---

## 开源许可与免责声明

- 本项目源码基于 [Apache License 2.0](./LICENSE) 开源，第三方依赖与内置组件许可见 [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md)。
- 本项目仅供个人技术学习与家庭客厅娱乐使用，**不包含任何内置音频资源、不提供下载或破解会员功能**。所有音频均来自用户手机端已安装的播放器，歌词与封面信息仅用于实时同步展示，版权归原权利人所有。

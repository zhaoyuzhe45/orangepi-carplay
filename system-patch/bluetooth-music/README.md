# RK3399 / Android 8.1 蓝牙音乐适配

当前固件使用 A2DP Sink、AVRCP Controller 和系统媒体会话。电话 HFP、音乐 A2DP 与备用联网 PAN 分别管理；关闭电话音频不会主动断开媒体连接。

需要三部分：

- `build-bluetooth-overlay.ps1`：启用 Sink、AVRCP 和媒体浏览服务，保留 HFP/PBAP；安装脚本还显式启用系统组件。
- `build-bluetooth-avrcp.ps1`：在 Classic 兼容库基础上修复失败连接占位和 Sink SDP 能力解析。汇编与脚本中的指令逐字节核对，原库 SHA256 不匹配则拒绝处理。
- `build-bluetooth-music.ps1`：修正手机启动/暂停时的焦点处理，恢复原厂遗漏的实际音频流状态字段及广播，供 `isA2dpPlaying` 查询。可识别音频在播但 AVRCP 上报停止的短视频。

构建系统 APK 需原厂 `Bluetooth.apk`、从对应 `Bluetooth.vdex` 提取并去快速化的 `Bluetooth_classes.dex`、apktool 2.6.0、可运行 apktool 的 JDK，以及匹配平台的 pk8/pem。脚本校验原件和解码源码哈希；所有第三方原件、解码目录、平台密钥和生成 APK 都留在被忽略的本地目录。

```powershell
.\scripts\build-bluetooth-overlay.ps1
.\scripts\build-bluetooth-classic.ps1
.\scripts\build-bluetooth-avrcp.ps1
.\scripts\build-bluetooth-music.ps1 -OriginalApk <原厂APK> -DequickenedDex <原厂DEX> -ApktoolJar <apktool.jar> -ApktoolJavaHome <JDK目录>
```

平台 APK 必须用 `install_bluetooth_music.sh <已推送APK> <SHA256>` 写入 `/system/app/Bluetooth/`，不可用 `adb install` 更新系统蓝牙包，否则会破坏该固件的 native 库加载。先关闭蓝牙，安装后重新开启或重启。安装前在主机验证平台证书；设备脚本核对固件、文件哈希和原厂备份。对应 `rollback_bluetooth_music.sh` 只恢复原厂系统 APK。

overlay 使用交付包的 `install_bluetooth_hfp.sh <已推送APK> <SHA256>` 安装后重启。新设备先按 [Classic 说明](../bluetooth-classic/README.md)安装基础库，再运行 `install_bluetooth_avrcp.sh <已推送so>`；AVRCP 安装器要求保有匹配的 Classic 回滚副本。`rollback_bluetooth_avrcp.sh` 恢复到 Classic 版本。两类补丁备份分别位于 `/data/carplay/backups/bluetooth-music/`、`bluetooth-avrcp/`。普通应用部署器不会改写系统蓝牙固件。

`tests/test_bluetooth_avrcp_patch.py` 用 Unicorn 执行 ARM64 指令回归。`scripts/test-music-ui.ps1 -BuildDeviceProbe` 生成音频流探针，可用 `am instrument -w -e streaming true/false com.carplaybox.musicprobe/.BluetoothMusicStreamProbe` 对照真实手机播放/暂停。无车机连接时不能以状态测试代替音频听测。

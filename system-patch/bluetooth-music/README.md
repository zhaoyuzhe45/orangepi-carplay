# RK3399 / Android 8.1 蓝牙音乐适配

当前固件使用 A2DP Sink、AVRCP Controller 和系统媒体会话。电话 HFP、音乐 A2DP 与备用联网 PAN 分别管理；关闭电话音频不会主动断开媒体连接。

仅开启手机的通讯录共享也可连接。盒子主动重连选定手机的 PBAP，连续失败后每两分钟重试一次。

需要三部分：

- `build-bluetooth-overlay.ps1`：启用 Sink、AVRCP 和媒体浏览服务，保留 HFP/PBAP；安装脚本还显式启用系统组件。
- `build-bluetooth-avrcp.ps1`：在 Classic 兼容库基础上修复失败连接占位和 Sink SDP 能力解析。汇编与脚本中的指令逐字节核对，原库 SHA256 不匹配则拒绝处理。
- `build-bluetooth-music.ps1`：按实际播放状态决定手机媒体能否出声；已暂停的播放器、蓝牙自己的音轨和虚拟麦克风不占用本地输出。读取不到播放状态时改查媒体会话。只有手动「激活」会主动暂停本地音乐。重连时不向桌面发布占位曲目；系统拒绝 PBAP 账户操作时保留其他蓝牙服务。

构建系统 APK 需原厂 `Bluetooth.apk`、从对应 `Bluetooth.vdex` 提取并去快速化的 `Bluetooth_classes.dex`、apktool 2.6.0、可运行 apktool 的 JDK，以及匹配平台的 pk8/pem。脚本校验原件和解码源码哈希；所有第三方原件、解码目录、平台密钥和生成 APK 都留在被忽略的本地目录。

```powershell
.\scripts\build-bluetooth-overlay.ps1
.\scripts\build-bluetooth-classic.ps1
.\scripts\build-bluetooth-avrcp.ps1
.\scripts\build-bluetooth-music.ps1 -OriginalApk <原厂APK> -DequickenedDex <原厂DEX> -ApktoolJar <apktool.jar> -ApktoolJavaHome <JDK目录>
```

平台 APK 必须用 `install_bluetooth_music.sh <已推送APK> <SHA256>` 写入 `/system/app/Bluetooth/`，不可用 `adb install` 更新系统蓝牙包，否则会破坏该固件的 native 库加载。先关闭蓝牙。安装脚本只重新编译蓝牙包，不增加开机任务。安装后重启盒子，或重启蓝牙进程并核实它加载了新缓存；只切换蓝牙开关可能继续运行旧代码。安装前在主机验证平台证书；设备脚本核对固件、文件哈希和原厂备份。对应 `rollback_bluetooth_music.sh` 只恢复原厂系统 APK。

overlay 使用交付包的 `install_bluetooth_hfp.sh <已推送APK> <SHA256>` 安装后重启。已经安装旧 overlay 的设备，可用 root 执行 `pm enable com.android.bluetooth/.pbapclient.AuthenticationService` 补启通讯录账户服务。新设备先按 [Classic 说明](../bluetooth-classic/README.md)安装基础库，再运行 `install_bluetooth_avrcp.sh <已推送so>`；AVRCP 安装器要求保有匹配的 Classic 回滚副本。`rollback_bluetooth_avrcp.sh` 恢复到 Classic 版本。两类补丁备份分别位于 `/data/carplay/backups/bluetooth-music/`、`bluetooth-avrcp/`。普通应用部署器不会改写系统蓝牙固件。

`tests/test_bluetooth_avrcp_patch.py` 用 Unicorn 执行 ARM64 指令回归。`scripts/test-music-ui.ps1 -BuildDeviceProbe` 生成音频流探针，可用 `am instrument -w -e streaming true/false com.carplaybox.musicprobe/.BluetoothMusicStreamProbe` 对照真实手机播放/暂停。无车机连接时不能以状态测试代替音频听测。

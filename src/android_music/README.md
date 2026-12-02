# 蓝牙音乐

独立桌面应用 `com.carplaybox.music`，与 Audio 使用同一签名。通过私有 Provider 控制当前配对手机的媒体通道。默认停用；点「激活」并连上媒体才暂停盒子里的音乐一次；点「停用」让手机自行选择其他输出。激活状态下手机拒绝连接时，开启手机的“媒体音频”再点「重试」。播放键独立控制手机，不改变激活状态。

圆角方形桌面图标；横屏支持触摸与旋钮。封面圆形显示，无封面显示音乐符号，播放旋转、暂停归正。播放按钮和 CarPlay 共用实际 A2DP 流状态；手机没有有效曲目信息时显示“手机音频”，不推算进度。

只显示手机元数据中已有的歌词，支持纯文本和 LRC；没有歌词就隐藏，不联网获取。当前固件的标准 AVRCP 通道通常不提供歌词或封面，界面兼容不代表手机一定会发送。

构建：`scripts/build-music-apk.ps1`；歌词测试：`scripts/test-music-ui.ps1`；可加 `-BuildDeviceProbe` 构建只读音频流探针。系统蓝牙依赖见 [bluetooth-music](../../system-patch/bluetooth-music/README.md)。

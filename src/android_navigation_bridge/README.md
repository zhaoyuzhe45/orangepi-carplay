# 百度车机导航桥

`com.carplaybox.navigation` 使用匹配固件的平台签名，独立 UID，无桌面图标；只向 Audio 的实际 UID 提供导航快照。Audio 同时验证导航桥的平台签名。

仅在百度车机版 `com.baidu.naviauto` 主进程运行后连接其 LBS Binder，订阅导航、剩余行程和转向；不会在开机时启动地图。适配版本为 22.0.1，已在盒子核对授权订阅，路线播报及仪表显示仍需实车验证。

高德和腾讯由 Audio 的 `RouteProvider` 接收车机广播，不经过此 APK。腾讯适配 `com.tencent.wecarnavi` 9.11.0.159 的字段与方向编号，已核对该包默认开启状态广播，尚未完成该应用的现场导航验证。多源仲裁和过期清理见 `RouteSnapshot`。

`scripts/build-navigation-apk.ps1` 构建并运行百度状态模型测试。通过部署器的 `-NavigationApk` 显式安装；平台密钥仅保存在本机忽略目录，不随源码发布。

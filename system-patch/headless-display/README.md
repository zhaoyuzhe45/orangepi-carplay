# USB 投屏刷新率

适用于 Orange Pi 4 LTS Android 8.1 的指定 arm64 HWC 库。HDMI/DP 未连接时，驱动以 30 Hz 上报显示模式并产生合成刷新信号；接有显示器时保留原厂处理。策略取决于显示连接器状态，因此仅接电源时桌面也是 30 Hz。没有开机任务，不改变分辨率协商、缓存、外接屏时序或编码器配置。

从自己的盒子取得原始 `/vendor/lib64/hw/hwcomposer.rk30board.so`，放入项目的 `build/`。从项目根目录构建（`$llvm` 为 Android NDK 的 LLVM bin 路径）：

```powershell
python scripts/build-headless-display.py build/hwcomposer.stock.so build/headless30.so --llvm-bin "$llvm"
& "$llvm/clang.exe" --target=aarch64-linux-android27 -O2 tests/headless_refresh_probe.c -o build/period-check -landroid
```

断开车机和外接屏，用 ADB 将生成的库、探针和本目录的 `install.sh` 放到盒子 `/data/local/tmp/`。在盒子的 init 挂载空间内以 root 执行（本固件可用 `su -mm`）：

```sh
cd /data/local/tmp
chmod 755 period-check
sh install.sh trial /data/local/tmp/headless30.so
./period-check 30
dumpsys SurfaceFlinger --latency | head -1
# 若 dumpsys display 仍有 60 Hz 缓存，先在台架上重启框架，再重新连接 ADB：
# setprop ctl.restart zygote
dumpsys display | grep 'DisplayDeviceInfo.*local:0'
sh install.sh commit /data/local/tmp/headless30.so
```

`trial` 是临时挂载，重启整机即撤销。探针使用 Android 应用的刷新回调；正常时为约 33.33 毫秒，SurfaceFlinger 周期为 33333333 纳秒。框架可能缓存旧模式，重启框架后用 `dumpsys display` 核对。台架可用 [headless_refresh_modes.sh](../../tests/headless_refresh_modes.sh) 逐档验证，传入探针的绝对路径；它会重启图形服务和 Android 框架，请勿在车机连接时运行。

`commit` 将通过验证的库写入 vendor，并将分区重新挂为只读。兼容性按原库 SHA256 校验；原库备份在 `/data/carplay/headless-display/hwcomposer.stock`。同一 root 挂载空间执行 `sh install.sh rollback` 可恢复，再重启框架或盒子以刷新系统缓存。

**常规部署：无外接屏时的合成修正**

在匹配的官方 Android 8.1 源码上应用 `headless-composition.patch`，构建板级 arm64 HWC 与 `libsurfaceflinger.so`。该补丁保留无屏 30 Hz，并修正软件虚拟屏查询硬件能力、所有物理输出断开时每帧报错的问题。

将经过验证的两个构建产物以 `hwcomposer.rk30board.so`、`libsurfaceflinger.so` 命名，组包至 `deploy/opi4/bin/display/`。普通 AArch64 部署自动安装这一对库，不需要先单独安装 30 Hz 补丁。兼容原厂 HWC、旧版 30 Hz HWC，以及同一对库的台架挂载；拒绝未识别的系统库。首次安装请断开车机和外接屏。文件写入固件，不增加开机任务。不重启当前图形会话；原先没有试装的设备在下次开机时加载。

安装前的两个库备份于 `/data/carplay/headless-display/before-composition/`。[交付说明](../../deploy/opi4/README.md)列出了检查与双库回退命令。上述单库工具仅适用于旧版 30 Hz 补丁。

开发时仍可在旧版 30 Hz HWC 台架执行 `sh trial-composition.sh trial HAL文件 HAL的SHA256 SF文件 SF的SHA256`；这一路径会短暂重启图形服务，必要时重启框架。仅此临时试装会在整机重启时撤销。

#!/system/bin/sh
# Bench only, no head unit or external display. Does not call "remember".
set -eu
tool=/data/carplay/bin/apply_display_mode.sh
probe=${1:?pass the arm64 period probe}
original=$(getprop persist.sys.framebuffer.main)
density=$(getprop sys.carplay.display.active_density)
case "$original" in
    800x480@60|1024x480@60|1280x600@60|1280x720@60|1920x900@60|1920x1080@60) ;;
    *) exit 2 ;;
esac
bench() {
    for s in /sys/class/drm/card*-*/status; do [ "$(cat "$s")" = disconnected ] || return 1; done
    for s in /sys/class/udc/*/state; do [ "$(cat "$s")" = 'not attached' ] || return 1; done
    for u in /sys/bus/usb/devices/*/idVendor; do
        [ "$(cat "$u")" != 05ac ] || return 1
    done
}
prepare() { "$tool" prepare "$1" "$density" "bench-refresh-$$" --media-stopped; }
bench || exit 2
trap 'bench && prepare "$original"' EXIT
for size in 1024x480 1280x600 1280x720 1920x900 1920x1080 800x480; do
    bench || exit 2
    echo "checking $size"
    prepare "$size@60"
    display=$(dumpsys display | grep 'DisplayDeviceInfo.*local:0' | head -1)
    w=${size%x*}; h=${size#*x}
    case "$display" in *"width=$w, height=$h, fps=30.0}"*) ;; *) echo "$display"; exit 1 ;; esac
    period=$(dumpsys SurfaceFlinger --latency | head -1)
    [ "$period" = 33333333 ] || { echo "SurfaceFlinger: $period"; exit 1; }
    "$probe" 30
done
echo 'all six presets passed'

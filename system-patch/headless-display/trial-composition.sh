#!/system/bin/sh
# Temporary bench trial for the Orange Pi 4 LTS Android 8.1 image.
# Place build outputs and their host-generated SHA256s in a trusted root session.
set -eu
hal=/vendor/lib64/hw/hwcomposer.rk30board.so
sf=/system/lib64/libsurfaceflinger.so
old_hal=b9f34c9051029eab42f228c277b1f23a7b773e1a5e5ae3b61342cf03a5653bd3
old_sf=f6a481d948efe19174dae724f9729f2d4f85736cbb44d33dfe4150a0373ecef5
stage=/data/carplay/headless-display/composition-trial
die() { echo "$*" >&2; exit 1; }
digest() { sha256sum "$1" | cut -d' ' -f1; }
bound() { grep -Fq " $1 " /proc/1/mountinfo; }
ours() { [ "$(stat -Lc '%d:%i' "$1")" = "$(stat -Lc '%d:%i' "$2")" ]; }
state() {
    n=0
    while [ "$(getprop "init.svc.$1")" != "$2" ]; do
        [ "$n" -lt 12 ] || return 1
        n=$((n+1)); sleep 1
    done
}
graphics() {
    setprop ctl.stop surfaceflinger && state surfaceflinger stopped &&
    setprop ctl.stop hwcomposer-2-1 && state hwcomposer-2-1 stopped &&
    setprop ctl.start hwcomposer-2-1 && state hwcomposer-2-1 running &&
    setprop ctl.start surfaceflinger && state surfaceflinger running || return 1
    wait_ui 12 && return 0
    echo 'No application surface yet; reconnecting the Android framework' >&2
    setprop ctl.restart zygote && wait_ui 75
}
ui_ready() {
    [ "$(getprop init.svc.bootanim)" = stopped ] || return 1
    layers=$(dumpsys -t 2 SurfaceFlinger --list) || return 1
    case "$layers" in *BootAnimation*) return 1 ;; esac
    # WindowManager can retain the old focus after a compositor restart.
    # Confirm that the focused package has submitted a surface to the new one.
    pkg=$(dumpsys -t 2 window windows | sed -n 's/.*mCurrentFocus=Window{[^ ]* u[0-9][0-9]* \([a-zA-Z0-9._]*\)\/.*/\1/p')
    [ -n "$pkg" ] && printf '%s\n' "$layers" | grep -Fq "$pkg/" &&
        [ "$(dumpsys -t 2 SurfaceFlinger --latency | head -1)" = 33333333 ]
}
wait_ui() {
    deadline=$(( $(cut -d. -f1 /proc/uptime) + $1 ))
    while [ "$(cut -d. -f1 /proc/uptime)" -lt "$deadline" ]; do
        if ui_ready; then sleep 1; ui_ready && return 0; fi
        sleep 1
    done
    return 1
}
detach() {
    for pair in "$sf:sf" "$hal:hal"; do
        target=${pair%:*}; name=${pair#*:}
        if bound "$target"; then
            ours "$target" "$stage/$name" || return 1
            umount -l "$target" || return 1
        fi
    done
}
baseline() { [ "$(digest "$hal")" = "$old_hal" ] && [ "$(digest "$sf")" = "$old_sf" ]; }
if [ "${1:-}" = check-ui ]; then ui_ready; exit $?; fi
[ "$(id -u)" = 0 ] && [ "$(readlink /proc/self/ns/mnt)" = "$(readlink /proc/1/ns/mnt)" ] || die 'use init mount namespace as root'
[ "$(getprop ro.hardware)" = rk30board ] && [ "$(getprop ro.build.version.sdk)" = 27 ] || die 'unexpected board'
for f in /sys/class/drm/card*-*/status; do [ "$(cat "$f")" = disconnected ] || die 'disconnect the external displays'; done
for f in /sys/class/udc/*/state; do [ "$(cat "$f")" = 'not attached' ] || die 'disconnect the USB head unit'; done
for f in /sys/bus/usb/devices/*/idVendor; do [ "$(cat "$f")" != 05ac ] || die 'disconnect USB projection'; done
case ${1:-} in
rollback)
    if ! bound "$hal" && ! bound "$sf"; then baseline || die 'different build'; exit 0; fi
    detach && baseline && graphics || die 'rollback failed; reboot to discard temporary mounts'
    ;;
trial)
    [ "$#" = 5 ] || die 'trial HAL_FILE HAL_SHA SF_FILE SF_SHA'
    ! bound "$hal" && ! bound "$sf" && baseline || die 'expected unmounted 30 Hz HAL and original SurfaceFlinger'
    mkdir -p "$stage"; chmod 700 "$stage"
    cp "$2" "$stage/hal"; cp "$4" "$stage/sf"
    [ "$(digest "$stage/hal")" = "$3" ] && [ "$(digest "$stage/sf")" = "$5" ] || die 'candidate digest mismatch'
    chown 0:0 "$stage/hal" "$stage/sf"; chmod 644 "$stage/hal" "$stage/sf"
    chcon u:object_r:vendor_file:s0 "$stage/hal"; chcon u:object_r:system_file:s0 "$stage/sf"
    # No persistent writes to /system or /vendor. Reboot also removes both mounts.
    trap 'detach && baseline && graphics || echo "reboot to restore baseline" >&2' EXIT
    mount -o bind "$stage/hal" "$hal"; mount -o bind "$stage/sf" "$sf"
    ours "$sf" "$stage/sf" && ours "$hal" "$stage/hal" || die 'mounts not visible to init'
    graphics || die 'no focused application surface at 30 Hz; rolling back'
    trap - EXIT
    ;;
*) die 'use trial, rollback or check-ui' ;;
esac
echo "$1: HAL=$(digest "$hal") SF=$(digest "$sf")"

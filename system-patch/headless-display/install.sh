#!/system/bin/sh
# Run as root, with the HDMI/DP cables and the USB head unit disconnected.
# trial/commit take the locally generated HAL; rollback restores the pinned stock file.
set -eu
hal=/vendor/lib64/hw/hwcomposer.rk30board.so
stock=101bf22d152835b6cc14b745b1b98ddfad900fd453e4abb74163068cff205508
patched=b9f34c9051029eab42f228c277b1f23a7b773e1a5e5ae3b61342cf03a5653bd3
root=/data/carplay/headless-display
backup=$root/hwcomposer.stock
trial=$root/hwcomposer.trial
action=${1:-}
input=${2:-}
die() { echo "$*" >&2; exit 1; }
file_digest() { sha256sum "$1" | cut -d' ' -f1; }
bound() { grep -Fq " $hal " /proc/1/mountinfo; }
graphics() {
    setprop ctl.stop surfaceflinger
    wait_state surfaceflinger stopped || return 1
    setprop ctl.stop hwcomposer-2-1
    wait_state hwcomposer-2-1 stopped || return 1
    setprop ctl.start hwcomposer-2-1
    wait_state hwcomposer-2-1 running || return 1
    setprop ctl.start surfaceflinger
    wait_state surfaceflinger running
}
wait_state() {
    n=0
    while [ "$(getprop "init.svc.$1")" != "$2" ]; do
        [ "$n" -lt 15 ] || return 1
        n=$((n+1)); sleep 1
    done
}
persist_file() (
    # Write, label and verify a separate inode before exposing it to the loader.
    expected=$2
    stage=$hal.boxide-new
    [ ! -e "$stage" ] || die "staging file exists: $stage"
    mount -o remount,rw /vendor
    trap 'rm -f "$stage"; mount -o remount,ro /vendor' EXIT
    cp "$1" "$stage" && chown 0:0 "$stage" && chmod 644 "$stage" &&
        chcon u:object_r:vendor_file:s0 "$stage" &&
        [ "$(file_digest "$stage")" = "$expected" ] && mv -f "$stage" "$hal" || exit 1
    sync
    [ "$(file_digest "$hal")" = "$expected" ]
)
[ "$(id -u)" = 0 ] || die 'root required'
[ "$(readlink /proc/self/ns/mnt)" = "$(readlink /proc/1/ns/mnt)" ] ||
    die 'use the init mount namespace (SuperSU: su -mm -c)'
[ "$(getprop ro.hardware)" = rk30board ] || die 'wrong board'
[ "$(getprop ro.build.version.sdk)" = 27 ] || die 'requires Android 8.1'
case "$action" in trial|commit|rollback) ;; *) die 'use trial FILE, commit FILE, or rollback' ;; esac
for s in /sys/class/drm/card*-*/status; do
    [ "$(cat "$s")" = disconnected ] || die 'disconnect external displays first'
done
for s in /sys/class/udc/*/state; do
    [ "$(cat "$s")" = 'not attached' ] || die 'disconnect the USB head unit first'
done
for u in /sys/bus/usb/devices/*/idVendor; do
    [ "$(cat "$u")" != 05ac ] || die 'disconnect the USB projection peer first'
done
mkdir -p "$root"; chmod 700 "$root"
case "$action" in
    trial)
        ! bound && [ "$(file_digest "$hal")" = "$stock" ] || die 'stock unmounted HAL required'
        [ "$(file_digest "$input")" = "$patched" ] || die 'unexpected input'
        if [ ! -f "$backup" ]; then cp "$hal" "$backup" && chmod 600 "$backup"; fi
        [ "$(file_digest "$backup")" = "$stock" ] || die 'bad stock backup'
        cp "$input" "$trial"; chmod 644 "$trial"; chcon u:object_r:vendor_file:s0 "$trial"
        [ "$(file_digest "$trial")" = "$patched" ] || die 'staging hash mismatch'
        mount -o bind "$trial" "$hal"
        if ! bound; then umount "$hal"; die 'temporary mount not visible to init'; fi
        if ! graphics; then umount "$hal"; graphics; exit 1; fi
        ;;
    commit)
        [ "$(file_digest "$input")" = "$patched" ] && [ "$(file_digest "$backup")" = "$stock" ] ||
            die 'patched input and stock backup required'
        bound && [ "$(file_digest "$hal")" = "$patched" ] || die 'test the temporary mount first'
        [ "$(dumpsys SurfaceFlinger --latency | head -1)" = 33333333 ] &&
            dumpsys display | grep 'DisplayDeviceInfo.*local:0' | grep -q 'fps=30.0}' ||
            die 'verify SurfaceFlinger and Android display mode before committing'
        # Running HWC still maps this exact trial inode. Detach its pathname;
        # the old mapping lives until graphics() stops the process.
        umount -l "$hal"
        [ "$(file_digest "$hal")" = "$stock" ] || die 'underlying HAL changed'
        persist_file "$input" "$patched"
        if ! graphics; then persist_file "$backup" "$stock"; graphics; die 'restored the original HAL'; fi
        ;;
    rollback)
        [ "$(file_digest "$backup")" = "$stock" ] || die 'bad stock backup'
        if bound; then
            [ "$(file_digest "$hal")" = "$patched" ] || die 'unknown mount'
            umount -l "$hal"
        fi
        case "$(file_digest "$hal")" in
            "$patched") persist_file "$backup" "$stock" ;;
            "$stock") ;;
            *) die 'unknown installed HAL' ;;
        esac
        graphics
        ;;
esac
echo "$action: $(file_digest "$hal")"

#!/system/bin/sh
# Install as root in init's mount namespace. Do not restart a live projection.
set -eu
action=${1:-check}
inputs=${2:-.}
hal=/vendor/lib64/hw/hwcomposer.rk30board.so
sf=/system/lib64/libsurfaceflinger.so
root=/data/carplay/headless-display
saved=$root/before-composition
stock=101bf22d152835b6cc14b745b1b98ddfad900fd453e4abb74163068cff205508
hz30=b9f34c9051029eab42f228c277b1f23a7b773e1a5e5ae3b61342cf03a5653bd3
prior_sf=f6a481d948efe19174dae724f9729f2d4f85736cbb44d33dfe4150a0373ecef5
new_hal=12d98f95c676b3fa80d83be92c28e228ca6f3ca6752d9c3c4a4d7eee557c2248
new_sf=5c18aa1b4fe35545809b2c3b895a9c79472e874428323fd788a2ae8bf02ef6f6
die() { echo "$*" >&2; exit 1; }
file_digest() { sha256sum "$1" | cut -d' ' -f1; }
bound() { grep -Fq " $1 " /proc/1/mountinfo; }
check_backup() {
    [ -f "$saved/hal" ] && [ -f "$saved/sf" ] || return 1
    case "$(file_digest "$saved/hal")" in "$stock"|"$hz30") ;; *) return 1 ;; esac
    [ "$(file_digest "$saved/sf")" = "$prior_sf" ]
}
trial_mount() {
    [ -f "$root/composition-trial/$2" ] &&
        [ "$(stat -Lc '%d:%i' "$1")" = "$(stat -Lc '%d:%i' "$root/composition-trial/$2")" ] &&
        [ "$(file_digest "$1")" = "$3" ]
}
[ "$(id -u)" = 0 ] && [ "$(readlink /proc/self/ns/mnt)" = "$(readlink /proc/1/ns/mnt)" ] || die 'use init mount namespace as root'
[ "$(getprop ro.hardware):$(getprop ro.product.device):$(getprop ro.build.version.sdk)" = rk30board:rk3399_mid:27 ] || die 'unsupported firmware'
case "$action" in
    check) ! bound "$hal" && ! bound "$sf" && check_backup &&
        [ "$(file_digest "$hal"):$(file_digest "$sf")" = "$new_hal:$new_sf" ] || die 'persistent pair or backup not verified'
        echo 'display: persistent pair and rollback images verified'; exit 0 ;;
    apply) want_h=$new_hal; want_s=$new_sf; hsrc=$inputs/hwcomposer.rk30board.so; ssrc=$inputs/libsurfaceflinger.so ;;
    rollback) check_backup || die 'no validated installation backup'
        hsrc=$saved/hal; ssrc=$saved/sf; want_h=$(file_digest "$hsrc"); want_s=$prior_sf ;;
    *) die 'use apply DIRECTORY, check or rollback' ;;
esac
[ "$(file_digest "$hsrc"):$(file_digest "$ssrc")" = "$want_h:$want_s" ] || die 'unexpected input images'
if ! bound "$hal" && ! bound "$sf" && [ "$(file_digest "$hal"):$(file_digest "$sf")" = "$want_h:$want_s" ]; then
    check_backup || die 'expected installation backup missing'
    echo "display: $action already satisfied"; exit 0
fi
for f in /sys/class/drm/card*-*/status; do [ "$(cat "$f")" = disconnected ] || die 'disconnect external displays'; done
for f in /sys/class/udc/*/state; do [ "$(cat "$f")" = 'not attached' ] || die 'disconnect USB head unit'; done
for f in /sys/bus/usb/devices/*/idVendor; do [ "$(cat "$f")" != 05ac ] || die 'disconnect USB projection'; done
umask 077
mkdir -p "$root"; chmod 700 "$root"
if [ "${3:-}" != locked ]; then
    exec busybox flock -n "$root/composition-update.lock" sh "$0" "$action" "$inputs" locked
fi
lock=$(mktemp -d "$root/composition-work.XXXXXX")
wr_system=0; wr_vendor=0
cleanup() {
    rc=$?
    rm -f "$hal.boxide-$$" "$sf.boxide-$$" "$lock/hal" "$lock/original/hal" "$lock/original/sf"
    if [ -d "$lock/original" ]; then rmdir "$lock/original" || rc=1; fi
    if [ "$wr_system" = 1 ]; then mount -o remount,ro /system || rc=1; fi
    if [ "$wr_vendor" = 1 ]; then mount -o remount,ro /vendor || rc=1; fi
    rmdir "$lock" || rc=1
    exit "$rc"
}
trap cleanup EXIT
trap 'exit 1' HUP INT TERM
if bound "$hal"; then trial_mount "$hal" hal "$new_hal" || die 'unknown HWC mount'; fi
if bound "$sf"; then trial_mount "$sf" sf "$new_sf" || die 'unknown SurfaceFlinger mount'; fi
if bound "$hal"; then umount -l "$hal"; fi
if bound "$sf"; then umount -l "$sf"; fi
! bound "$hal" && ! bound "$sf" || die 'underlying files not visible'
cur_h=$(file_digest "$hal"); cur_s=$(file_digest "$sf")
case "$cur_h" in "$stock"|"$hz30"|"$new_hal") ;; *) die 'unsupported installed HWC' ;; esac
case "$cur_s" in "$prior_sf"|"$new_sf") ;; *) die 'unsupported installed SurfaceFlinger' ;; esac
if [ ! -e "$saved" ]; then
    [ "$cur_h" != "$new_hal" ] && [ "$cur_s" = "$prior_sf" ] || die 'missing original pair'
    mkdir "$lock/original"
    cp "$hal" "$lock/original/hal"; cp "$sf" "$lock/original/sf"
    [ "$(file_digest "$lock/original/hal"):$(file_digest "$lock/original/sf")" = "$cur_h:$cur_s" ] || die 'backup copy failed'
    mv "$lock/original" "$saved"; sync
fi
check_backup || die 'backup failed validation'
[ "$cur_h" = "$new_hal" ] || [ "$cur_h" = "$(file_digest "$saved/hal")" ] || die 'installed HWC differs from backup'
open_partition() {
    mode=$(busybox awk -v m="$1" '$5==m {print $6; exit}' /proc/1/mountinfo)
    case ",$mode," in *,rw,*) return ;; *,ro,*) mount -o remount,rw "$1" ;; *) die "unknown mount: $1" ;; esac
    case "$1" in /system) wr_system=1 ;; /vendor) wr_vendor=1 ;; esac
}
stage() {
    cp "$1" "$2.boxide-$$" && chown 0:0 "$2.boxide-$$" && chmod 644 "$2.boxide-$$" &&
        chcon "$4" "$2.boxide-$$" && [ "$(file_digest "$2.boxide-$$")" = "$3" ]
}
open_partition /system
open_partition /vendor
# Stage both before the first rename. The library used by a running process
# stays mapped; fresh installs take effect on the next normal boot.
stage "$hsrc" "$hal" "$want_h" u:object_r:vendor_file:s0 || die 'cannot stage HWC'
stage "$ssrc" "$sf" "$want_s" u:object_r:system_file:s0 || die 'cannot stage SurfaceFlinger'
cp "$hal" "$lock/hal"
[ "$(file_digest "$lock/hal")" = "$cur_h" ] || die 'cannot stage undo image'
mv -f "$hal.boxide-$$" "$hal"
if ! mv -f "$sf.boxide-$$" "$sf"; then
    stage "$lock/hal" "$hal" "$cur_h" u:object_r:vendor_file:s0 && mv -f "$hal.boxide-$$" "$hal" || die 'restore HWC from backup before reboot'
    die 'could not install SurfaceFlinger'
fi
sync
[ "$(file_digest "$hal"):$(file_digest "$sf")" = "$want_h:$want_s" ] || die 'on-disk verification failed'
echo "display: $action persisted; next normal boot loads this pair"

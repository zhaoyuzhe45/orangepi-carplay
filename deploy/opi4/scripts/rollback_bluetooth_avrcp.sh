#!/system/bin/sh
set -eu
[ "$(id -u)" = 0 ]
[ "$(getprop ro.product.device)" = rk3399_mid ]
[ "$(getprop ro.build.version.sdk)" = 27 ]
SOURCE=/data/carplay/backups/bluetooth-avrcp/bluetooth.default.so
TARGET=/system/lib64/hw/bluetooth.default.so
[ "$(sha256sum "$SOURCE" | cut -d ' ' -f 1)" = 7985c96fc09e864abc5f50d7e7b822a57fbe6294b12b23c38a759984872ee9b8 ]
[ "$(sha256sum "$TARGET" | cut -d ' ' -f 1)" = 2f3b12019b7507b001a359e54d2bc53e949ef7629ad8153ff0161117fc2d0dfb ]
mount -o remount,rw /system
cp "$SOURCE" "$TARGET.new"
chmod 644 "$TARGET.new"
chown root:root "$TARGET.new"
mv "$TARGET.new" "$TARGET"
restorecon "$TARGET"
sync
echo 'AVRCP fix reverted; Classic guard retained. Reboot required.'

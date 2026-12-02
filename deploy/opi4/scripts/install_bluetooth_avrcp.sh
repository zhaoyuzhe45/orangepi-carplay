#!/system/bin/sh
# Verified RK3399 Oreo ARM64; retains the previously installed Classic guard.
set -eu
[ "$(id -u)" = 0 ]
[ "$(getprop ro.product.device)" = rk3399_mid ]
[ "$(getprop ro.build.version.sdk)" = 27 ]
SOURCE=$1
EXPECTED=2f3b12019b7507b001a359e54d2bc53e949ef7629ad8153ff0161117fc2d0dfb
PREVIOUS=7985c96fc09e864abc5f50d7e7b822a57fbe6294b12b23c38a759984872ee9b8
TARGET=/system/lib64/hw/bluetooth.default.so
BACKUP=/data/carplay/backups/bluetooth-avrcp
[ "$(sha256sum "$SOURCE" | cut -d ' ' -f 1)" = "$EXPECTED" ]
CURRENT=$(sha256sum "$TARGET" | cut -d ' ' -f 1)
if [ "$CURRENT" = "$EXPECTED" ]; then echo 'AVRCP fix already installed'; exit 0; fi
[ "$CURRENT" = 60043f5896a452eb3a3209409fd31e001bb3bb7a61d0cee6ee3ebc9f54d12370 ] || [ "$CURRENT" = "$PREVIOUS" ] || [ "$CURRENT" = 5fa121f1915b30e95461d7e1a9cee1e35d8b38f2b1eb29f539d0770c185ba019 ]
mkdir -p "$BACKUP"
if [ ! -f "$BACKUP/bluetooth.default.so" ]; then cp "$TARGET" "$BACKUP/bluetooth.default.so"; fi
[ "$(sha256sum "$BACKUP/bluetooth.default.so" | cut -d ' ' -f 1)" = "$PREVIOUS" ]
mount -o remount,rw /system
cp "$SOURCE" "$TARGET.new"
chmod 644 "$TARGET.new"
chown root:root "$TARGET.new"
[ "$(sha256sum "$TARGET.new" | cut -d ' ' -f 1)" = "$EXPECTED" ]
mv "$TARGET.new" "$TARGET"
restorecon "$TARGET"
sync
echo 'AVRCP connection and Sink SDP fixes installed; restart Bluetooth or reboot.'

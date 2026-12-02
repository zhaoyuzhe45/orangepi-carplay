#!/system/bin/sh
set -eu
[ "$(id -u)" = 0 ]
[ "$(getprop ro.product.device)" = rk3399_mid ]
[ "$(getprop ro.build.version.sdk)" = 27 ]
TARGET=/system/app/Bluetooth/Bluetooth.apk
BACKUP=/data/carplay/backups/bluetooth-music
ORIGINAL=6de23467eb9d664097c93a5868d6a4b84c91fdd2166aba9673641707e5a293be
[ "$(pm path com.android.bluetooth)" = "package:$TARGET" ]
[ "$(sha256sum "$BACKUP/Bluetooth.apk" | cut -d ' ' -f 1)" = "$ORIGINAL" ]
CURRENT=$(sha256sum "$TARGET" | cut -d ' ' -f 1)
if [ "$CURRENT" = "$ORIGINAL" ]; then echo 'Factory Bluetooth APK already restored'; exit 0; fi
case "$CURRENT" in
    c384dc99f8f4493e71d9ff29056febda44f812df8fd14ed911a15ddc99d1df0b|ddaf8ff037d4144e22756fcccc1c07cb33231b34af734c7e94a7a320ca7948cd) ;;
    *) [ -f "$BACKUP/installed.sha256" ] && [ "$CURRENT" = "$(cat "$BACKUP/installed.sha256")" ] ;;
esac
mount -o remount,rw /system
cp "$BACKUP/Bluetooth.apk" "$TARGET.new"
chmod 644 "$TARGET.new"
chown root:root "$TARGET.new"
[ "$(sha256sum "$TARGET.new" | cut -d ' ' -f 1)" = "$ORIGINAL" ]
mv "$TARGET.new" "$TARGET"
restorecon "$TARGET"
sync
echo 'Factory Bluetooth APK restored; restart Bluetooth or reboot. Native and overlay patches remain separate.'

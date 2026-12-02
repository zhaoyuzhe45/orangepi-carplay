#!/system/bin/sh
# Install only the verified firmware-signed Oreo Bluetooth replacement.
set -eu
[ "$(id -u)" = 0 ]
[ "$(getprop ro.product.device)" = rk3399_mid ]
[ "$(getprop ro.build.version.sdk)" = 27 ]
SOURCE=$1
EXPECTED=$2
TARGET=/system/app/Bluetooth/Bluetooth.apk
BACKUP=/data/carplay/backups/bluetooth-music
[ "$(pm path com.android.bluetooth)" = "package:$TARGET" ] || { echo 'Remove the data APK update before system deployment' >&2; exit 1; }
[ "$(sha256sum "$SOURCE" | cut -d ' ' -f 1)" = "$EXPECTED" ]
ORIGINAL=6de23467eb9d664097c93a5868d6a4b84c91fdd2166aba9673641707e5a293be
CURRENT=$(sha256sum "$TARGET" | cut -d ' ' -f 1)
case "$CURRENT" in
    "$ORIGINAL"|c384dc99f8f4493e71d9ff29056febda44f812df8fd14ed911a15ddc99d1df0b|ddaf8ff037d4144e22756fcccc1c07cb33231b34af734c7e94a7a320ca7948cd) ;;
    *) [ -f "$BACKUP/installed.sha256" ] && [ "$CURRENT" = "$(cat "$BACKUP/installed.sha256")" ] ;;
esac
mkdir -p "$BACKUP"
if [ ! -f "$BACKUP/Bluetooth.apk" ]; then
    [ "$(sha256sum "$TARGET" | cut -d ' ' -f 1)" = 6de23467eb9d664097c93a5868d6a4b84c91fdd2166aba9673641707e5a293be ]
    cp "$TARGET" "$BACKUP/Bluetooth.apk"
fi
[ "$(sha256sum "$BACKUP/Bluetooth.apk" | cut -d ' ' -f 1)" = "$ORIGINAL" ]
mount -o remount,rw /system
cp "$SOURCE" "$TARGET.new"
chmod 644 "$TARGET.new"
chown root:root "$TARGET.new"
[ "$(sha256sum "$TARGET.new" | cut -d ' ' -f 1)" = "$EXPECTED" ]
mv "$TARGET.new" "$TARGET"
restorecon "$TARGET"
printf '%s\n' "$EXPECTED" > "$BACKUP/installed.sha256"
sync
# Replacing a system APK directly bypasses PackageManager's dexopt on Oreo.
# An adapter toggle alone can leave the old VDEX mapped in the running process.
result=$(cmd package compile -m speed -f com.android.bluetooth) && [ "$result" = Success ] || {
    echo "Bluetooth APK replaced, but ART refresh failed: $result" >&2
    exit 1
}
echo 'Bluetooth APK and ART cache updated. Restart the Bluetooth process or reboot before testing.'

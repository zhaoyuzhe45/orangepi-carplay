#!/system/bin/sh
# Only handle the Android SharedPreferences layout verified on Baidu Auto 22.0.1.
set -eu
app=com.baidu.naviauto
p=/data/user/0/$app/shared_prefs
a=BASettingStreamPreferences.xml
b=navi.xml
die() { echo "$*" >&2; exit 1; }
# Android serializes an integer on one line. Refuse duplicates or other types.
value() {
    if [ ! -f "$1" ]; then echo missing; return; fi
    busybox awk -v k="$2" 'index($0,"name=\"" k "\"") {
      if ($0 !~ /^[[:space:]]*<int name="[^"]+" value="-?[0-9]+"[[:space:]]*\/>[[:space:]]*$/) bad=1
      x=$0; sub(/^.* value="/,"",x); sub(/".*$/,"",x); n++
    } END { if (bad || n>1) print "invalid"; else if(n) print x; else print "missing" }' "$1"
}
values() { echo "$(value "$1/$a" selectedPosition):$(value "$1/$b" audio_usage):$(value "$1/$b" audio_content_type)"; }
if [ "${1:-}" = check-files ]; then values "$2"; exit; fi
case ${1:-apply} in check|apply) ;; *) die 'use apply or check' ;; esac
[ "$(id -u)" = 0 ] || die 'root required'
pkginfo=$(dumpsys package "$app"); case "$pkginfo" in *'versionCode=1645 '* ) ;; *)
    echo 'baidu: not installed or unsupported version; skipped'; exit 0 ;; esac
state=$(values "$p")
if [ "$state" = 0:1:2 ] && [ ! -e "$p/$a.bak" ] && [ ! -e "$p/$b.bak" ]; then
    echo 'baidu: default channel verified (0:1:2)'; exit 0
fi
[ "${1:-apply}" = apply ] || die "baidu: default channel not verified ($state)"
[ -d "/data/user/0/$app" ] || die 'user 0 app data not available; unlock first'
case "$state" in *invalid*) die 'unexpected XML types; restore default channel from Baidu settings' ;; esac
am force-stop --user 0 "$app"
# SharedPreferencesImpl restores .bak before reading the main file. Never edit
# the stale generation, and never replace files while the app holds its cache.
for f in "$a" "$b"; do
    if [ -f "$p/$f.bak" ]; then mv -f "$p/$f.bak" "$p/$f"; fi
done
state=$(values "$p")
case "$state" in *invalid*) die 'unsupported preference format' ;; esac
[ "$state" != 0:1:2 ] || { echo 'baidu: recovered default channel'; exit 0; }
owner=$(stat -c '%u:%g' "/data/user/0/$app")
case "$owner" in 0:*|'') die 'unexpected app data owner' ;; esac
if [ ! -d "$p" ]; then mkdir "$p"; chown "$owner" "$p"; chmod 771 "$p"; restorecon "$p"; fi
tmp="$p/.boxide-audio-$$"
mkdir -m 700 "$tmp"
cleanup() { rm -f "$tmp/$a" "$tmp/$b" "$tmp/work"; rmdir "$tmp"; }
trap cleanup EXIT
for f in "$a" "$b"; do
    if [ -e "$p/$f" ]; then cp "$p/$f" "$tmp/$f"
    else printf '%s\n' '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>' '<map>' '</map>' > "$tmp/$f"; fi
done
put() {
    f=$1; k=$2; v=$3
    if [ "$(value "$f" "$k")" = missing ]; then
        # A newly initialized SharedPreferences file can be an empty <map />.
        busybox awk -v k="$k" -v v="$v" '{
          if ($0 ~ /^<map[[:space:]]*\/>$/) { print "<map>"; $0="</map>" }
          if ($0 == "</map>") printf "    <int name=\"%s\" value=\"%s\" />\n",k,v
          print
        }' "$f" > "$tmp/work"
    else
        sed "/^[[:space:]]*<int name=\"$k\" /s/value=\"[-0-9]*\"/value=\"$v\"/" "$f" > "$tmp/work"
    fi
    mv -f "$tmp/work" "$f"
}
put "$tmp/$a" selectedPosition 0; put "$tmp/$b" audio_usage 1; put "$tmp/$b" audio_content_type 2
[ "$(values "$tmp")" = 0:1:2 ] || die 'could not stage all three keys'
for f in "$a" "$b"; do
    chown "$owner" "$tmp/$f"; chmod 660 "$tmp/$f"
    # Match the app-specific SELinux category, not just the generic type.
    ctx=$(ls -Zd "$p" | grep -o 'u:object_r:[^[:space:]]*' | head -1)
    [ -n "$ctx" ] && chcon "$ctx" "$tmp/$f" || die 'cannot label app preferences'
done
for f in "$a" "$b"; do mv -f "$tmp/$f" "$p/$f"; done
sync
[ "$(values "$p")" = 0:1:2 ] || die 'baidu: preference verification failed'
echo "baidu: default channel set (was $state); effective on next app start"

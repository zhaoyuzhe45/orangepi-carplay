"""Run with python3 on Linux. All display partitions and app data are fixtures."""
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
import xml.etree.ElementTree as ET

SCRIPTS = Path(__file__).resolve().parents[1] / "deploy/opi4/scripts"


class Deploy(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.bin = self.root / "bin"
        self.bin.mkdir()
        self.env = dict(os.environ, PATH=f"{self.bin}:{os.environ['PATH']}")
        for name, body in {
            "id": "echo 0", "getprop": 'case "$1" in ro.hardware) echo rk30board;; ro.product.device) echo rk3399_mid;; *) echo 27;; esac',
            "dumpsys": 'echo "versionCode=1645 minSdk=23"',
            "am": f'touch "{self.root}/stopped"', "busybox": 'exec "$@"',
            "ls": 'if [ "$1" = -Zd ]; then echo "u:object_r:app_data_file:s0:c1,c2 $2"; else exec /bin/ls "$@"; fi',
            "stat": 'if [ "$2" = "%u:%g" ]; then echo 10096:10096; else exec /usr/bin/stat "$@"; fi',
            "chown": ":", "chcon": ":", "restorecon": ":", "sync": ":",
            "mount": ":", "readlink": "echo init-namespace"
        }.items():
            path = self.bin / name
            path.write_text("#!/bin/sh\n" + body + "\n")
            path.chmod(0o755)

    def invoke(self, script, *args, ok=True):
        f = self.root / "under-test.sh"
        f.write_text(script)
        p = subprocess.run(["sh", str(f), *map(str, args)], cwd=self.root,
                           env=self.env, text=True, capture_output=True)
        self.assertEqual(p.returncode == 0, ok, p.stdout + p.stderr)

    def test_audio(self):
        s = (SCRIPTS / "configure_baidu_audio.sh").read_text().replace("/data/user/0", str(self.root))
        p = self.root / "com.baidu.naviauto"
        p.mkdir()
        self.invoke(s, "apply")
        n = p / "shared_prefs/navi.xml"
        a = n.with_name("BASettingStreamPreferences.xml")
        self.assertEqual(ET.parse(a).getroot().find("int").get("value"), "0")
        n.write_text('<map>\n    <int name="audio_usage" value="12" />\n    <string name="route">A &amp; B</string>\n</map>\n')
        self.invoke(s, "check", ok=False)
        self.invoke(s, "apply")
        result = {e.get("name"): e.get("value", e.text) for e in ET.parse(n).getroot()}
        self.assertEqual(result, {"route": "A & B", "audio_usage": "1", "audio_content_type": "2"})
        (self.root / "stopped").unlink()
        before = n.stat().st_ino
        self.invoke(s, "apply")
        self.assertFalse((self.root / "stopped").exists())
        self.assertEqual(before, n.stat().st_ino)
        n.write_text('<map>\n    <string name="audio_usage">12</string>\n</map>')
        self.invoke(s, "apply", ok=False)
        self.assertFalse((self.root / "stopped").exists())

    def test_display(self):
        s = (SCRIPTS / "install_display_composition.sh").read_text()
        fake = {}
        for name in ("stock", "hz30", "prior_sf", "new_hal", "new_sf"):
            data = name.encode()
            fake[name] = data
            digest = hashlib.sha256(data).hexdigest()
            old = next(l for l in s.splitlines() if l.startswith(name + "="))
            s = s.replace(old, name + "=" + digest)
        for path in ("/vendor/lib64/hw", "/system/lib64", "/data/carplay", "/proc/1/mountinfo",
                     "/sys/class/drm", "/sys/class/udc", "/sys/bus/usb"):
            s = s.replace(path, str(self.root) + path)
        for path, data in {"sys/class/drm/card0-HDMI/status": b"disconnected", "sys/class/udc/test/state": b"not attached",
                "sys/bus/usb/devices/root/idVendor": b"1234", "proc/1/mountinfo": b"x x x / /vendor ro x\nx x x / /system rw x\n",
                "vendor/lib64/hw/hwcomposer.rk30board.so": fake["hz30"], "system/lib64/libsurfaceflinger.so": fake["prior_sf"],
                "inputs/hwcomposer.rk30board.so": fake["new_hal"], "inputs/libsurfaceflinger.so": fake["new_sf"]}.items():
            f = self.root / path
            f.parent.mkdir(parents=True, exist_ok=True)
            f.write_bytes(data)
        target = self.root / "vendor/lib64/hw/hwcomposer.rk30board.so"
        source = self.root / "inputs"
        self.invoke(s, "apply", source)
        self.invoke(s, "check")
        inode = target.stat().st_ino
        self.invoke(s, "apply", source)
        self.assertEqual(target.stat().st_ino, inode)
        self.invoke(s, "rollback")
        self.assertEqual(target.read_bytes(), fake["hz30"])
        self.assertEqual((self.root/"system/lib64/libsurfaceflinger.so").read_bytes(), fake["prior_sf"])
        target.write_bytes(b"unknown")
        self.invoke(s, "apply", source, ok=False)
        self.assertEqual(target.read_bytes(), b"unknown")


if __name__ == "__main__":
    unittest.main()

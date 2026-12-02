"""Join a matching factory Bluetooth APK and dequickened DEX, leaving originals intact."""
import argparse
import hashlib
from pathlib import Path
import zipfile

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('apk',type=Path)
parser.add_argument('dex',type=Path)
parser.add_argument('output',type=Path)
args=parser.parse_args()
for path,expected in ((args.apk,'6de23467eb9d664097c93a5868d6a4b84c91fdd2166aba9673641707e5a293be'),
                      (args.dex,'d536399d5fae73b50570c45b8c38f160a1f013b85758e08e23311e6ea62e2cb6')):
    if hashlib.sha256(path.read_bytes()).hexdigest()!=expected:
        raise SystemExit('Unsupported firmware input: '+str(path))
if args.output.resolve() in (args.apk.resolve(),args.dex.resolve()):
    raise SystemExit('Output must not overwrite inputs')
with zipfile.ZipFile(args.apk) as source, zipfile.ZipFile(args.output,'w') as output:
    for item in source.infolist():
        if not item.filename.startswith('META-INF/') and item.filename!='classes.dex':
            output.writestr(item,source.read(item))
    output.write(args.dex,'classes.dex')

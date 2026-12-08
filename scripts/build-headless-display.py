"""Build the headless display HAL from a matching, user-supplied stock library."""
import argparse
import hashlib
from pathlib import Path
import subprocess
import tempfile

STOCK = '101bf22d152835b6cc14b745b1b98ddfad900fd453e4abb74163068cff205508'
SOURCE = Path(__file__).resolve().parents[1] / 'system-patch/headless-display'
SPANS = {'.report': (0x494dc, 0x49530), '.clock': (0x51c30, 0x51c68)}


def build(stock, output, llvm):
    data = bytearray(stock.read_bytes())
    if hashlib.sha256(data).hexdigest() != STOCK or output.resolve() == stock.resolve():
        raise ValueError('Expected the original arm64 RK3399 HAL and a separate output file')
    with tempfile.TemporaryDirectory() as tmp:
        obj = Path(tmp) / 'period.elf'
        subprocess.run([str(llvm / 'clang'), '--target=aarch64-linux-android27',
                        '-nostdlib', '-static', '-fuse-ld=lld', '-Wl,--build-id=none',
                        '-Wl,-T,' + str(SOURCE / 'period.ld'), str(SOURCE / 'period.S'),
                        '-o', str(obj)], check=True)
        for section, (begin, end) in SPANS.items():
            span = Path(tmp) / section[1:]
            subprocess.run([str(llvm / 'llvm-objcopy'), '--dump-section',
                            section + '=' + str(span), str(obj)], check=True)
            code = span.read_bytes()
            if len(code) != end - begin:
                raise ValueError('Unexpected patch span')
            # The stock RX PT_LOAD starts at file offset 0 and virtual address 0x1000.
            data[begin - 0x1000:end - 0x1000] = code
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(data)
    print('SHA256=' + hashlib.sha256(data).hexdigest())


if __name__ == '__main__':
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('stock', type=Path)
    p.add_argument('output', type=Path)
    p.add_argument('--llvm-bin', required=True, type=Path, help='Android NDK LLVM bin directory')
    args = p.parse_args()
    build(args.stock, args.output, args.llvm_bin)

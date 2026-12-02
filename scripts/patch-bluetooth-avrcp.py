"""Reject failed RC_OPEN events before they consume the sole AVRCP device slot.

Only the verified RK3399 Oreo ARM64 library (with or without our Classic guard).
The original failure path logged status != SUCCESS, then fell through to CONNECTED.
Successful RC_OPEN events jump past the replaced instruction and remain unchanged.
"""
import argparse
import hashlib
import struct
from pathlib import Path

BASE_SHAS = {
    'd33810d95ef68eb05cef71144b25bcf4c84117f5b83755d5324c97eb927f1077',
    '7985c96fc09e864abc5f50d7e7b822a57fbe6294b12b23c38a759984872ee9b8',
}
VA = 0xB9DBC
RETURN = 0xB9F80
OFFSET = VA - 0x10000
OLD = bytes.fromhex('7f020039')  # strb wzr, [x19], reached only for failed RC_OPEN
NEW = struct.pack('<I', 0x14000000 | ((RETURN - VA) // 4))
SDP_VA = 0x37DA8
SDP_OFFSET = SDP_VA - 0x10000
CAVE_VA = 0x297CE0
CAVE_OFFSET = CAVE_VA - 0x10000
# Assembled from system-patch/bluetooth-music/sink-sdp-arm64.S.
CAVE = bytes.fromhex(
    '8c95f7976001003480218252877ff697f403002ac0218252847ff697'
    '1f0017728802173208011f321411941a5780f617686240b92680f617')


def patch(original):
    if hashlib.sha256(original).hexdigest() not in BASE_SHAS:
        raise ValueError('Unsupported Bluetooth firmware SHA256')
    if original[OFFSET:OFFSET+4] != OLD:
        raise ValueError('Unexpected failed RC_OPEN instruction')
    if original[SDP_OFFSET:SDP_OFFSET+4] != bytes.fromhex('686240b9'):
        raise ValueError('Unexpected source-only SDP guard')
    if any(original[CAVE_OFFSET:CAVE_OFFSET+len(CAVE)]):
        raise ValueError('Executable padding is not empty')
    result = bytearray(original)
    result[OFFSET:OFFSET+4] = NEW
    result[SDP_OFFSET:SDP_OFFSET+4] = struct.pack('<I', 0x14000000 | ((CAVE_VA-SDP_VA)//4))
    result[CAVE_OFFSET:CAVE_OFFSET+len(CAVE)] = CAVE
    # Extend the existing RX segment into its verified padding. No file growth,
    # section relocation, writable code, or change to the following RW segment.
    phoff = struct.unpack_from('<Q', original, 32)[0]
    phsize, count = struct.unpack_from('<HH', original, 54)
    extended = False
    for i in range(count):
        at = phoff+i*phsize
        kind, flags, offset, address, _, size, memory, _ = struct.unpack_from('<IIQQQQQQ', original, at)
        if kind == 1 and flags == 5 and offset == 0 and address == 0x10000:
            if size != 0x287CDC or memory != size:
                raise ValueError('Unexpected executable segment extent')
            struct.pack_into('<QQ', result, at+32, CAVE_OFFSET+len(CAVE), CAVE_OFFSET+len(CAVE))
            extended = True
    if not extended:
        raise ValueError('Executable segment missing')
    return bytes(result)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('original', type=Path)
    parser.add_argument('output', type=Path)
    parser.add_argument('--assembly', type=Path)
    args = parser.parse_args()
    if args.assembly and args.assembly.read_bytes() != CAVE:
        raise SystemExit('Assembled SDP fix does not match the tested instructions')
    if args.original.resolve() == args.output.resolve():
        raise SystemExit('Input must remain intact')
    result = patch(args.original.read_bytes())
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_bytes(result)
    print('SHA256=' + hashlib.sha256(result).hexdigest())

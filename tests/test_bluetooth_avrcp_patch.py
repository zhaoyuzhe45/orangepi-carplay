"""Emulate the firmware RC_OPEN handler: failure must leave the slot available."""
import importlib.util
import struct
import sys
from pathlib import Path
from unicorn import Uc, UC_ARCH_ARM64, UC_MODE_ARM, UC_HOOK_CODE
from unicorn.arm64_const import *

root = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location('patcher', root/'scripts/patch-bluetooth-avrcp.py')
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)
original = (root/'build/deps/bluetooth/bluetooth.default.arm64.so').read_bytes()
modified = original if '--original' in sys.argv else m.patch(original)
if '--original-sdp' in sys.argv:
    modified = original[:m.OFFSET]+m.NEW+original[m.OFFSET+4:]


def machine():
    u = Uc(UC_ARCH_ARM64, UC_MODE_ARM)
    u.mem_map(0x10000, 0x400000)
    u.mem_write(0x10000, modified)
    # log level pointer; callbacks null, TLS canary and empty RC slot.
    u.mem_write(0x29FE18, struct.pack('<Q', 0x380000))
    u.mem_write(0x374DB0, bytes(0x1400))
    u.mem_write(0x376118, bytes(16))
    u.reg_write(UC_ARM64_REG_TPIDR_EL0, 0x390000)
    def hook(uc, address, size, data):
        if address in (0xB9188, 0x2758C):  # features callback and logging
            uc.reg_write(UC_ARM64_REG_PC, uc.reg_read(UC_ARM64_REG_LR))
    u.hook_add(UC_HOOK_CODE, hook)
    return u


def run(u, status):
    # rc_handle=1, features=0, address is a harmless fixture, status byte at +10.
    u.mem_write(0x381000, bytes([1,0,0,0,1,2,3,4,5,6,status,0]))
    u.reg_write(UC_ARM64_REG_X0, 0x381000)
    u.reg_write(UC_ARM64_REG_SP, 0x3F0000)
    u.reg_write(UC_ARM64_REG_LR, 0x3E0000)
    saved = [UC_ARM64_REG_X19, UC_ARM64_REG_X20, UC_ARM64_REG_X21,
             UC_ARM64_REG_X22, UC_ARM64_REG_X23, UC_ARM64_REG_X29]
    for i, reg in enumerate(saved):
        u.reg_write(reg, 0x123400+i)
    u.emu_start(0xB9CFC, 0x3E0000, count=500)
    assert u.reg_read(UC_ARM64_REG_PC) == 0x3E0000
    assert u.reg_read(UC_ARM64_REG_SP) == 0x3F0000
    for i, reg in enumerate(saved):
        assert u.reg_read(reg) == 0x123400+i, 'callee-saved register changed'


for status in [1, 2, 3, 255]:
    u = machine()
    before = bytes(u.mem_read(0x374DD8, 0x1340))
    run(u, status)
    assert bytes(u.mem_read(0x374DD8, 0x1340)) == before, 'failed RC_OPEN occupied the device slot'
    run(u, 0)
    assert bytes(u.mem_read(0x374DD8, 1)) == b'\1'
    assert bytes(u.mem_read(0x374DE0, 4)) == struct.pack('<I', 1)
    assert bytes(u.mem_read(0x374DE4, 6)) == bytes([1,2,3,4,5,6])

assert len(modified) == len(original)
phoff = struct.unpack_from('<Q', original, 32)[0]
phsize, count = struct.unpack_from('<HH', original, 54)
allowed = set(range(m.OFFSET,m.OFFSET+4)) | set(range(m.SDP_OFFSET,m.SDP_OFFSET+4)) | set(range(m.CAVE_OFFSET,m.CAVE_OFFSET+len(m.CAVE)))
for i in range(count):
    at=phoff+i*phsize
    if struct.unpack_from('<IIQ',original,at)==(1,5,0):
        allowed.update(range(at+32,at+48))
assert all(a==b or i in allowed for i,(a,b) in enumerate(zip(original,modified)))

# Execute the actual SDP branch with stubbed existing SDP parser results.
# A sink reads the phone target record; source-only and disabled roles retain
# the original continuation. This detects the second firmware bug separately.
for source,sink,target,control in [(0,1,0x49,0),(0,1,0x449,0x200),(1,1,0x1,0),(1,0,0,0),(0,0,0,0)]:
    u=machine();u.reg_write(UC_ARM64_REG_X19,0x383000)
    u.mem_write(0x383060,struct.pack('<II',source,sink))
    visited=[];calls=[]
    def sdp_hook(uc,address,size,data):
        visited.append(address)
        if address==0x7D310:
            uc.reg_write(UC_ARM64_REG_W0,sink)
            uc.reg_write(UC_ARM64_REG_PC,uc.reg_read(UC_ARM64_REG_LR))
        elif address==0x37B08:
            uuid=uc.reg_read(UC_ARM64_REG_W0);calls.append(uuid)
            assert uuid in (0x110c,0x110e)
            uc.reg_write(UC_ARM64_REG_W0,target if uuid==0x110c else control)
            uc.reg_write(UC_ARM64_REG_PC,uc.reg_read(UC_ARM64_REG_LR))
        elif address in (0x37DB0,0x37E68):
            uc.emu_stop()
    u.hook_add(UC_HOOK_CODE,sdp_hook)
    u.emu_start(0x37DA8,0,count=100)
    if sink:
        assert calls==[0x110c,0x110e], 'sink skipped phone SDP records'
        assert u.reg_read(UC_ARM64_REG_W20)==(target | (0x202 if control & 0x200 else 0))
    else:
        assert not calls
        assert visited[-1]==(0x37DB0 if source else 0x37E68)
for invalid in [original[:-1], modified, b'']:
    try:
        m.patch(invalid)
    except ValueError:
        pass
    else:
        raise AssertionError('Unverified input accepted')
print('PASS: failed RC_OPEN/retry, Sink SDP roles, original Source guard, registers/stack and bounded ELF changes')

"""Patch verified Oreo sink focus behavior; input must be apktool 2.6 output."""
import argparse
import hashlib
from pathlib import Path

BASE_SHA = '6b8c95fcd16346e3f30d0bf93b2da1ed5dec938f6aaa8f20d8b6f4a3db9c4501'
OWNER = 'Lcom/android/bluetooth/a2dpsink/A2dpSinkStreamHandler;'


def patch(source):
    if hashlib.sha256(source).hexdigest() != BASE_SHA:
        raise ValueError('Unsupported sink implementation; refusing unverified patch')
    text = source.decode('utf-8').replace('\r\n', '\n')
    start = text.index('.method public handleMessage(')
    prefix, method = text[:start], text[start:]
    for label, following in ((':pswitch_0', ':pswitch_1'), (':pswitch_4', ':pswitch_5')):
        a, b = method.index('    '+label+'\n'), method.index('    '+following+'\n')
        block = method[a:b]
        old = f'invoke-direct {{p0}}, {OWNER}->sendAvrcpPause()V'
        if block.count(old) != 1:
            raise ValueError('Remote start block differs')
        # Request the same GAIN as local PLAY. The framework decides whether focus
        # can be granted; never force a competing app's volume or audio route.
        method = method[:a] + block.replace(old, f'invoke-direct {{p0}}, {OWNER}->requestAudioFocus()I') + method[b:]
    # A user PAUSE releases focus; a framework transient interruption retains
    # its pending resume (navigation/notifications must not terminate that lease).
    for label, following in ((':pswitch_3', ':pswitch_4'), (':pswitch_5', ':pswitch_6')):
        a, b = method.index('    '+label+'\n'), method.index('    '+following+'\n')
        block = method[a:b]
        old = f'    invoke-direct {{p0}}, {OWNER}->stopAvrcpUpdates()V'
        if block.count(old) != 1:
            raise ValueError('Pause block differs')
        release = (f'    iget-boolean v2, p0, {OWNER}->mSentPause:Z\n'
                   '    if-nez v2, :goto_0\n'
                   f'    invoke-direct {{p0}}, {OWNER}->abandonAudioFocus()V')
        method = method[:a] + block.replace(old, old+'\n\n'+release) + method[b:]
    return (prefix+method).encode('utf-8')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('smali', type=Path)
    args = parser.parse_args()
    result = patch(args.smali.read_bytes())
    args.smali.write_bytes(result)
    print('Patched remote start/pause audio focus; SHA256='+hashlib.sha256(result).hexdigest())

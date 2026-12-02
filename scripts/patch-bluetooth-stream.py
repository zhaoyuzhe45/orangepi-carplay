"""Restore Oreo Sink isA2dpPlaying and PLAYING_STATE_CHANGED from native stream events.

Input is the verified firmware decoded with apktool 2.6, including our focus patch.
Neither AVRCP metadata nor transport commands are fabricated.
"""
import argparse
import hashlib
from pathlib import Path

OWNER = 'Lcom/android/bluetooth/a2dpsink/A2dpSinkStateMachine;'
CONNECTED = 'Lcom/android/bluetooth/a2dpsink/A2dpSinkStateMachine$Connected;'
HASHES = {
    'A2dpSinkStateMachine.smali': 'e92b7a0839fc80597ddb3ccafe84aade7153250f42a9ddbd0183f38fa8d6c0f6',
    'A2dpSinkStateMachine$Connected.smali': '0c38c00bf4a0efd5ec866bbe37d817fb19a02c01f65cdc7127a3775ab2d4cdae',
}


def patch(directory):
    sources = {}
    for name, expected in HASHES.items():
        raw = (directory / name).read_bytes()
        if hashlib.sha256(raw).hexdigest() != expected:
            raise ValueError('Unsupported firmware smali: ' + name)
        sources[name] = raw.decode('utf-8').replace('\r\n', '\n')
    name = 'A2dpSinkStateMachine$Connected.smali'
    text = sources[name]
    a = text.index('.method private processAudioStateEvent(')
    b = text.index('.end method', a)
    method = text[a:b]
    anchor = '    packed-switch p1, :pswitch_data_0'
    if method.count(anchor) != 1:
        raise ValueError('Unexpected audio event method')
    update = (f'    iget-object v0, p0, {CONNECTED}->this$0:{OWNER}\n'
              f'    invoke-virtual {{v0, p2, p1}}, {OWNER}->updateStreamState(Landroid/bluetooth/BluetoothDevice;I)V\n\n')
    sources[name] = text[:a] + method.replace(anchor, update + anchor) + text[b:]
    sources['A2dpSinkStateMachine.smali'] += f'''
.method declared-synchronized updateStreamState(Landroid/bluetooth/BluetoothDevice;I)V
    .locals 3
    monitor-enter p0
    :try_start
    if-ltz p2, :done
    const/4 v0, 0x2
    if-gt p2, v0, :done
    const/16 v1, 0xb
    if-ne p2, v0, :state_ready
    const/16 v1, 0xa
    :state_ready
    const/16 v2, 0xb
    iget-object v0, p0, {OWNER}->mPlayingDevice:Landroid/bluetooth/BluetoothDevice;
    if-eqz v0, :previous_ready
    const/16 v2, 0xa
    :previous_ready
    if-eq v1, v2, :done
    const/4 v0, 0x2
    if-ne p2, v0, :stopped
    iput-object p1, p0, {OWNER}->mPlayingDevice:Landroid/bluetooth/BluetoothDevice;
    goto :broadcast
    :stopped
    const/4 v0, 0x0
    iput-object v0, p0, {OWNER}->mPlayingDevice:Landroid/bluetooth/BluetoothDevice;
    :broadcast
    invoke-direct {{p0, p1, v1, v2}}, {OWNER}->broadcastAudioState(Landroid/bluetooth/BluetoothDevice;II)V
    :done
    monitor-exit p0
    :try_end
    .catchall {{:try_start .. :try_end}} :catchall
    return-void
    :catchall
    move-exception v0
    monitor-exit p0
    throw v0
.end method
'''
    for name, text in sources.items():
        (directory / name).write_bytes(text.encode('utf-8'))


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('directory', type=Path)
    patch(parser.parse_args().directory)
    print('Patched native stream state publication and query')

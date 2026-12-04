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
    gate='Lcom/carplaybox/bt/PhoneStreamGate;'
    contract='Lcom/carplaybox/bt/PhoneStreamGate$Sink;'
    prefix=prefix.replace('# annotations','.implements '+contract+'\n\n# annotations',1)
    prefix=prefix.replace('# instance fields','# instance fields\n.field private focusInterrupted:Z\n.field private mediaGate:'+gate,1)
    end=prefix.index('    return-void',prefix.index('.method public constructor'))
    prefix=prefix[:end]+f"""    new-instance v0, {gate}
    invoke-direct {{v0, p2, p0, p0}}, {gate}-><init>(Landroid/content/Context;Landroid/os/Handler;{contract})V
    iput-object v0, p0, {OWNER}->mediaGate:{gate}
"""+prefix[end:]
    def call(op):return f'iget-object v0, p0, {OWNER}->mediaGate:{gate}\n    invoke-virtual {{v0}}, {gate}->{op}()V'
    for label, following in ((':pswitch_0', ':pswitch_1'), (':pswitch_4', ':pswitch_5')):
        a,b=method.index('    '+label+'\n'),method.index('    '+following+'\n')
        block=method[a:b]
        # A remote PLAY can be synthetic (including dial tones). A local PLAY remains explicit.
        guard='' if label==':pswitch_0' else f'iget-boolean v0, p0, {OWNER}->mStreamAvailable:Z\n    if-eqz v0, :goto_0\n    '
        start=block.index('    iget v2, p0,')
        block=block[:start]+'    '+guard+f'invoke-direct {{p0}}, {OWNER}->startAvrcpUpdates()V\n    '+call('start')+'\n    goto :goto_0\n\n'
        method=method[:a]+block+method[b:]
    # The UI's explicit AVRCP PLAY still reaches the phone, but cannot take focus
    # from local music. STREAM_START will retry the idle check once audio arrives.
    a,b=method.index('    :pswitch_2\n'),method.index('    :pswitch_3\n')
    block=method[a:b];old=f'invoke-direct {{p0}}, {OWNER}->requestAudioFocus()I';assert block.count(old)==1
    block=block.replace(old,f'iget-boolean v0, p0, {OWNER}->mStreamAvailable:Z\n    if-eqz v0, :cond_2\n    '+call('start'))
    method=method[:a]+block+method[b:]
    for label in (':pswitch_1',':pswitch_3',':pswitch_5',':pswitch_6',':pswitch_b',':pswitch_c'):
        marker='    '+label+'\n';method=method.replace(marker,marker+'    '+call('stop')+'\n',1)
    # AVRCP state can lag or disagree with A2DP (short-video players). Release on
    # actual stream stop instead; explicit local PAUSE and focus loss still win.
    marker='    :pswitch_5\n'
    method=method.replace(marker,marker+f'    iget-boolean v0, p0, {OWNER}->mStreamAvailable:Z\n    if-nez v0, :goto_0\n',1)
    # Oreo leaves mAudioFocus at GAIN while ducked or transiently interrupted.
    # Do not reset track gain behind navigation; its gain callback owns the resume.
    for label,value in ((':pswitch_9',1),(':pswitch_b',1),(':pswitch_a',0),(':pswitch_c',0),(':pswitch_6',0)):
        marker='    '+label+'\n'
        method=method.replace(marker,marker+f'    const/4 v0, {value}\n    iput-boolean v0, p0, {OWNER}->focusInterrupted:Z\n',1)
    method=method.replace('goto :goto_0','goto/16 :goto_0')
    method+=f"""
.method public takeFocus()Z
    .locals 2
    const/4 v1, 0x1
    iget-boolean v0, p0, {OWNER}->focusInterrupted:Z
    if-nez v0, :no
    iget v0, p0, {OWNER}->mAudioFocus:I
    if-ne v0, v1, :check_focus
    invoke-direct {{p0}}, {OWNER}->startFluorideStreaming()V
    goto :yes
    :check_focus
    if-nez v0, :no
    invoke-direct {{p0}}, {OWNER}->requestAudioFocus()I
    move-result v0
    if-ne v0, v1, :no
    :yes
    return v1
    :no
    const/4 v0, 0x0
    return v0
.end method
"""
    # A user PAUSE releases focus; a framework transient interruption retains
    # its pending resume (navigation/notifications must not terminate that lease).
    for label, following in ((':pswitch_1', ':pswitch_2'), (':pswitch_3', ':pswitch_4'), (':pswitch_5', ':pswitch_6')):
        a, b = method.index('    '+label+'\n'), method.index('    '+following+'\n')
        block = method[a:b]
        old = f'    invoke-direct {{p0}}, {OWNER}->stopAvrcpUpdates()V'
        if block.count(old) != 1:
            raise ValueError('Pause block differs')
        release = (f'    iget-boolean v2, p0, {OWNER}->mSentPause:Z\n'
                   '    if-nez v2, :goto_0\n'
                   f'    iget-boolean v2, p0, {OWNER}->focusInterrupted:Z\n'
                   '    if-nez v2, :goto_0\n'
                   f'    invoke-direct {{p0}}, {OWNER}->abandonAudioFocus()V')
        method = method[:a] + block.replace(old, old+'\n\n'+release) + method[b:]
    return (prefix+method).encode('utf-8')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('smali', type=Path)
    args = parser.parse_args()
    result = patch(args.smali.read_bytes())
    browser=args.smali.parent/'mbs/A2dpMediaBrowserService.smali'
    raw=browser.read_bytes()
    if hashlib.sha256(raw).hexdigest()!='656517a8dd7f188e9d02efd88ed1c399588c98910e727833436b74cb95c1f190':
        raise ValueError('Unsupported Bluetooth media session')
    text=raw.decode('utf8').replace('\r\n','\n')
    for session,meta in [('v5','p2'),('v4','v5')]:
        publish=f'    invoke-virtual {{{session}, {meta}}}, Landroid/media/session/MediaSession;->setMetadata(Landroid/media/MediaMetadata;)V'
        assert text.count(publish)==1
        text=text.replace(publish,f'    invoke-static {{{meta}}}, Lcom/carplaybox/bt/PhoneStreamGate;->realTrack(Landroid/media/MediaMetadata;)Landroid/media/MediaMetadata;\n    move-result-object {meta}\n'+publish)
    browser.write_bytes(text.encode('utf8'))
    args.smali.write_bytes(result)
    print('Patched remote start/pause audio focus; SHA256='+hashlib.sha256(result).hexdigest())

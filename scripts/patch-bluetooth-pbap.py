"""Keep a temporarily unavailable account authenticator local to PBAP on RK3399 Oreo."""
import hashlib
from pathlib import Path
import sys


def guard(text, method, operation, failure):
    start = text.index('.method private ' + method)
    end = text.index('.end method', start)
    body = text[start:end].splitlines(keepends=True)
    calls = [i for i, line in enumerate(body) if 'invoke-virtual' in line and 'AccountManager;->' + operation in line]
    if len(calls) != 1:
        raise ValueError('Unexpected account operation: ' + method)
    at = calls[0]
    body[at] = ('    :pbap_account_start\n' + body[at] + '    :pbap_account_end\n'
                '    .catch Ljava/lang/SecurityException; {:pbap_account_start .. :pbap_account_end} :pbap_denied\n')
    body.append('    :pbap_denied\n    move-exception v0\n    const-string v0, "PbapClientService"\n'
                '    const-string v1, "Account authenticator unavailable; skipping PBAP operation"\n'
                '    invoke-static {v0, v1}, Landroid/util/Log;->w(Ljava/lang/String;Ljava/lang/String;)I\n' + failure + '\n')
    return text[:start] + ''.join(body) + text[end:]


def patch(directory):
    files = [('PbapClientConnectionHandler', '8896b3c5178cb2c379110d06f28dce3c4d1df3dca49fc98b1fdda59b69844e10',
              [('addAccount(', 'addAccountExplicitly(', '    const/4 v0, 0x0\n    return v0'),
               ('removeAccount(', 'removeAccountExplicitly(', '    return-void')]),
             ('PbapClientService', 'b281ec86a179f9ff60577f99709fd7243cf11c185d816028836c711e6bc48062',
              [('removeUncleanAccounts(', 'removeAccountExplicitly(', '    return-void')])]
    outputs = {}
    for name, digest, methods in files:
        path = directory / (name + '.smali')
        data = path.read_bytes()
        if hashlib.sha256(data).hexdigest() != digest:
            raise ValueError('Unsupported PBAP firmware: ' + name)
        text = data.decode().replace('\r\n', '\n')
        for method, operation, failure in methods:
            text = guard(text, method, operation, failure)
        outputs[path] = text
    for path, text in outputs.items():
        path.write_bytes(text.encode())


if __name__ == '__main__':
    patch(Path(sys.argv[1]))

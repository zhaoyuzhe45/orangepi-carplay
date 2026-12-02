param([string]$Original='',[string]$OutputDirectory='')
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'toolchain.ps1')
if(-not $Original){$Original=Join-Path $root 'build/bluetooth-classic/bluetooth.default.so'}
if(-not $OutputDirectory){$OutputDirectory=Join-Path $root 'build/bluetooth-avrcp'}
$out=$ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputDirectory)
New-Item -ItemType Directory -Force $out | Out-Null
$llvm=Join-Path (Get-BoxNdkRoot) 'toolchains/llvm/prebuilt/windows-x86_64/bin'
& "$llvm/clang.exe" --target=aarch64-linux-android27 -c "$root/system-patch/bluetooth-music/sink-sdp-arm64.S" -o "$out/sink.o"
if($LASTEXITCODE){throw 'Sink assembly failed'}
& "$llvm/ld.lld.exe" -Ttext=0x297ce0 --entry=sink_sdp --defsym=is_sink_enabled=0x7d310 --defsym=read_peer_features=0x37b08 --defsym=features_ready=0x37e68 --defsym=source_guard=0x37dac "$out/sink.o" -o "$out/sink.elf"
if($LASTEXITCODE){throw 'Sink link failed'}
& "$llvm/llvm-objcopy.exe" --only-section=.text -O binary "$out/sink.elf" "$out/sink.bin"
if($LASTEXITCODE){throw 'Sink extraction failed'}
& (Get-BoxPython) "$root/scripts/patch-bluetooth-avrcp.py" $Original "$out/bluetooth.default.so" --assembly "$out/sink.bin"
if($LASTEXITCODE){throw 'Firmware patch verification failed'}

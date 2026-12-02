param(
    [Parameter(Mandatory=$true)][string]$OriginalApk,
    [Parameter(Mandatory=$true)][string]$DequickenedDex,
    [Parameter(Mandatory=$true)][string]$ApktoolJar,
    [string]$ApktoolJavaHome=$env:JAVA_HOME,
    [string]$OutputDirectory=''
)
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'toolchain.ps1')
$python=Get-BoxPython
$sdk=Get-BoxSdkRoot
$bt=Join-Path $sdk 'build-tools/30.0.2'
$java=Join-Path $ApktoolJavaHome 'bin/java.exe'
$key=Join-Path $root 'config/platform-keys/rk3399/platform.pk8'
$cert=Join-Path $root 'config/platform-keys/rk3399/platform.x509.pem'
foreach($file in @($OriginalApk,$DequickenedDex,$ApktoolJar,$java,$key,$cert)){
    if(-not(Test-Path -LiteralPath $file -PathType Leaf)){throw "Missing Bluetooth build input: $file"}
}
$version=& $java -jar $ApktoolJar --version
if($LASTEXITCODE -or $version.Trim() -ne '2.6.0'){throw 'This firmware patch requires apktool 2.6.0'}
if(-not $OutputDirectory){$OutputDirectory=Join-Path $root 'build/bluetooth-music'}
$out=$ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputDirectory)
New-Item -ItemType Directory -Force $out | Out-Null
# Each decode has a dedicated empty workspace; never patch an already modified decode.
$work=Join-Path $out ('decode-'+[guid]::NewGuid().ToString('N'))
& $python "$root/scripts/prepare-bluetooth-apk.py" $OriginalApk $DequickenedDex "$out/Bluetooth-with-code.apk"
if($LASTEXITCODE){throw 'Bluetooth APK/DEX verification failed'}
& $java -jar $ApktoolJar d -r "$out/Bluetooth-with-code.apk" -o $work
if($LASTEXITCODE){throw 'Bluetooth decode failed'}
& $python "$root/scripts/patch-bluetooth-music.py" "$work/smali/com/android/bluetooth/a2dpsink/A2dpSinkStreamHandler.smali"
if($LASTEXITCODE){throw 'Bluetooth focus patch failed'}
& $python "$root/scripts/patch-bluetooth-stream.py" "$work/smali/com/android/bluetooth/a2dpsink"
if($LASTEXITCODE){throw 'Bluetooth stream patch failed'}
& $java -jar $ApktoolJar b $work -o "$out/unsigned.apk"
if($LASTEXITCODE){throw 'Bluetooth assembly failed'}
& "$bt/zipalign.exe" -f 4 "$out/unsigned.apk" "$out/aligned.apk"
if($LASTEXITCODE){throw 'Bluetooth alignment failed'}
& "$bt/apksigner.bat" sign --key $key --cert $cert --min-sdk-version 27 --v4-signing-enabled false --out "$out/Bluetooth.apk" "$out/aligned.apk"
if($LASTEXITCODE){throw 'Bluetooth platform signing failed'}
& "$bt/apksigner.bat" verify --print-certs "$out/Bluetooth.apk"
if($LASTEXITCODE){throw 'Bluetooth signature verification failed'}
Get-FileHash "$out/Bluetooth.apk"

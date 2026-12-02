param([string]$OutputApk='deploy/opi4/apk/CarPlayNavigation.apk')
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$out=Join-Path $root 'build/android-navigation'
$bt=Join-Path $env:ANDROID_SDK_ROOT 'build-tools/30.0.2'
$jar=Join-Path $env:ANDROID_SDK_ROOT 'platforms/android-30/android.jar'
$javac=Join-Path $env:JAVA_HOME 'bin/javac.exe'
$key=Join-Path $root 'config/platform-keys/rk3399/platform.pk8'
$cert=Join-Path $root 'config/platform-keys/rk3399/platform.x509.pem'
foreach($path in @($jar,$javac,$key,$cert)){if(-not(Test-Path -LiteralPath $path)){throw "Missing navigation build input: $path"}}
foreach($leaf in @('classes','dex','tests')){
    $path=[IO.Path]::GetFullPath((Join-Path $out $leaf))
    if(-not $path.StartsWith([IO.Path]::GetFullPath($out)+'\',[StringComparison]::OrdinalIgnoreCase)){throw 'Unsafe build path'}
    if(Test-Path -LiteralPath $path){Remove-Item -LiteralPath $path -Recurse -Force}
    New-Item -ItemType Directory -Force $path | Out-Null
}
$src=Join-Path $root 'src/android_navigation_bridge'
& $javac -encoding UTF-8 -d "$out/tests" "$src/src/com/carplaybox/navigation/BaiduRouteState.java" "$root/tests/BaiduRouteStateTest.java"
if($LASTEXITCODE){throw 'Navigation model compile failed'}
& "$env:JAVA_HOME/bin/java.exe" -cp "$out/tests" com.carplaybox.navigation.BaiduRouteStateTest
if($LASTEXITCODE){throw 'Navigation model failed'}
$sources=@(Get-ChildItem "$src/src" -Recurse -Filter '*.java' | ForEach-Object FullName)
& $javac -encoding UTF-8 -source 8 -target 8 -cp $jar -d "$out/classes" @sources
if($LASTEXITCODE){throw 'Navigation compile failed'}
$classes=@(Get-ChildItem "$out/classes" -Recurse -Filter '*.class' | ForEach-Object FullName)
& "$bt/d8.bat" --lib $jar --min-api 26 --output "$out/dex" @classes
if($LASTEXITCODE){throw 'Navigation dex failed'}
& "$bt/aapt.exe" package -f -M "$src/AndroidManifest.xml" -I $jar -F "$out/unsigned.apk" "$out/dex"
if($LASTEXITCODE){throw 'Navigation package failed'}
& "$bt/zipalign.exe" -f 4 "$out/unsigned.apk" "$out/aligned.apk"
if($LASTEXITCODE){throw 'Navigation alignment failed'}
$target=$ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputApk)
New-Item -ItemType Directory -Force (Split-Path -Parent $target) | Out-Null
& "$bt/apksigner.bat" sign --key $key --cert $cert --v4-signing-enabled false --out $target "$out/aligned.apk"
if($LASTEXITCODE){throw 'Navigation signing failed'}
& "$bt/apksigner.bat" verify --print-certs $target
if($LASTEXITCODE){throw 'Navigation signature failed'}
Get-FileHash $target
if($target -eq [IO.Path]::GetFullPath((Join-Path $root 'deploy/opi4/apk/CarPlayNavigation.apk'))){
    & (Join-Path $root 'deploy/opi4/scripts/update-package-hashes.ps1')
}

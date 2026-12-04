param([switch]$BuildDeviceProbe)
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'toolchain.ps1')
$jdk=Get-BoxJavaHome
$env:JAVA_HOME=$jdk
$out=Join-Path $root 'build/music-tests'
New-Item -ItemType Directory -Force "$out/model" | Out-Null
& "$jdk/bin/javac.exe" -encoding UTF-8 -d "$out/model" "$root/src/android_music/src/com/carplaybox/audio/MusicLyrics.java" "$root/tests/MusicLyricsTest.java"
if($LASTEXITCODE){throw 'Lyrics test compilation failed'}
& "$jdk/bin/java.exe" -cp "$out/model" com.carplaybox.audio.MusicLyricsTest
if($LASTEXITCODE){throw 'Lyrics tests failed'}
& "$jdk/bin/javac.exe" -encoding UTF-8 -d "$out/model" "$root/system-patch/bluetooth-music/java/OutputPolicy.java" "$root/src/android_music/src/com/carplaybox/audio/CoverMatch.java" "$root/tests/BluetoothOutputAndCoverTest.java"
if($LASTEXITCODE){throw 'Bluetooth output/cover test compilation failed'}
& "$jdk/bin/java.exe" -cp "$out/model" com.carplaybox.bt.BluetoothOutputAndCoverTest
if($LASTEXITCODE){throw 'Bluetooth output/cover tests failed'}
& "$jdk/bin/javac.exe" -encoding UTF-8 -d "$out/model" "$root/src/android_audio_capture/src/com/carplaybox/audio/BluetoothGainSession.java" "$root/tests/BluetoothGainSessionTest.java"
if($LASTEXITCODE){throw 'Bluetooth gain test compilation failed'}
& "$jdk/bin/java.exe" -cp "$out/model" com.carplaybox.audio.BluetoothGainSessionTest
if($LASTEXITCODE){throw 'Bluetooth gain session tests failed'}
if(-not $BuildDeviceProbe){return}
$sdk=Get-BoxSdkRoot
$bt=Join-Path $sdk 'build-tools/30.0.2'
$jar=Join-Path $sdk 'platforms/android-30/android.jar'
New-Item -ItemType Directory -Force "$out/classes","$out/dex" | Out-Null
& "$jdk/bin/javac.exe" -encoding UTF-8 -source 8 -target 8 -cp $jar -d "$out/classes" "$root/tests/BluetoothMusicStreamProbe.java"
if($LASTEXITCODE){throw 'Music probe compilation failed'}
$classes=@(Get-ChildItem "$out/classes" -Recurse -Filter '*.class' | ForEach-Object FullName)
& "$bt/d8.bat" --lib $jar --min-api 27 --output "$out/dex" @classes
if($LASTEXITCODE){throw 'Music probe DEX failed'}
Copy-Item "$root/tests/bluetooth-music-probe-manifest.xml" "$out/AndroidManifest.xml" -Force
& "$bt/aapt.exe" package -f -M "$out/AndroidManifest.xml" -I $jar -F "$out/unsigned.apk" "$out/dex"
if($LASTEXITCODE){throw 'Music probe packaging failed'}
& "$bt/zipalign.exe" -f 4 "$out/unsigned.apk" "$out/aligned.apk"
if($LASTEXITCODE){throw 'Music probe alignment failed'}
& "$bt/apksigner.bat" sign --ks "$root/config/signing/carplay-audio.keystore" --ks-key-alias CARPLAY --ks-pass "file:$root/config/signing/carplay-audio.password" --v4-signing-enabled false --out "$out/MusicProbe.apk" "$out/aligned.apk"
if($LASTEXITCODE){throw 'Music probe signing failed'}
& "$bt/apksigner.bat" verify "$out/MusicProbe.apk"
if($LASTEXITCODE){throw 'Music probe signature verification failed'}

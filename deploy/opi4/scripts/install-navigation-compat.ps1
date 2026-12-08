param(
    [Parameter(Mandatory=$true)][string]$Device,
    [int]$AdbPort = 5037,
    [ValidateSet('Apply','Check','RollbackDisplay')][string]$Mode = 'Apply'
)
$ErrorActionPreference = 'Stop'
$package = Split-Path -Parent $PSScriptRoot
$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) { $adb = Join-Path $env:ANDROID_SDK_ROOT 'platform-tools/adb.exe' }
$target = @('-P',"$AdbPort",'-s',$Device)
function Run([string[]]$Arguments) {
    & $adb @target @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Navigation compatibility step failed: $($Arguments[0])" }
}
$artifacts = @{
    'hwcomposer.rk30board.so' = '12d98f95c676b3fa80d83be92c28e228ca6f3ca6752d9c3c4a4d7eee557c2248'
    'libsurfaceflinger.so' = '5c18aa1b4fe35545809b2c3b895a9c79472e874428323fd788a2ae8bf02ef6f6'
}
if ($Mode -eq 'Apply') {
    foreach ($name in $artifacts.Keys) {
        $file = Join-Path $package "bin/display/$name"
        if ((Get-FileHash -LiteralPath $file).Hash -ne $artifacts[$name]) { throw "Unsupported display image: $file" }
    }
}
$stage = (Run @('shell','mktemp -d /data/local/tmp/boxide-nav.XXXXXX')).Trim()
if ($stage -notmatch '^/data/local/tmp/boxide-nav\.[A-Za-z0-9]{6}$') { throw 'Unexpected staging directory' }
try {
    foreach ($name in @('install_display_composition.sh','configure_baidu_audio.sh')) {
        Run @('push',(Join-Path $PSScriptRoot $name),"$stage/$name")
    }
    if ($Mode -eq 'Apply') {
        foreach ($name in $artifacts.Keys) { Run @('push',(Join-Path $package "bin/display/$name"),"$stage/$name") }
    }
    $action = if ($Mode -eq 'RollbackDisplay') { 'rollback' } else { $Mode.ToLowerInvariant() }
    Run @('shell',"su -mm -c 'sh $stage/install_display_composition.sh $action $stage'")
    if ($Mode -ne 'RollbackDisplay') {
        Run @('shell',"su -mm -c 'sh $stage/configure_baidu_audio.sh $action'")
    }
} finally {
    # Remove only the named files created by this invocation.
    & $adb @target shell "cd $stage && rm -f install_display_composition.sh configure_baidu_audio.sh hwcomposer.rk30board.so libsurfaceflinger.so && rmdir $stage"
}

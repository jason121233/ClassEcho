# 把 Android App 的 JDWP 端口转发到本机 8700，供 VS Code Java 调试器附加
$ErrorActionPreference = 'Stop'
$adb = 'C:\dev\android-sdk\platform-tools\adb.exe'
$package = 'io.github.ztfang.eye'

if (-not (Test-Path $adb)) {
    Write-Error "找不到 adb：$adb"
    exit 1
}

$devices = & $adb devices
if ($devices -notmatch 'device\s*$') {
    Write-Error '没有已授权的 Android 设备。请用 USB 连接手机并打开 USB 调试。'
    exit 1
}

$appPid = (& $adb shell pidof $package | Out-String).Trim()
if ([string]::IsNullOrWhiteSpace($appPid)) {
    Write-Error "App 未运行（package=$package）。请先执行 android: launch。"
    exit 1
}
$appPid = ($appPid -split "`r?`n")[0].Trim()

& $adb forward tcp:8700 "jdwp:$appPid"
if ($LASTEXITCODE -ne 0) {
    Write-Error "adb forward 失败（pid=$appPid）"
    exit 1
}
Write-Host "已转发 tcp:8700 -> jdwp:$appPid（package=$package）"

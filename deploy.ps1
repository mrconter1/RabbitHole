# Rabbithole deploy script
#
# Builds the debug APK and installs it on the phone. Tries, in order:
#   1. any already-connected adb device (USB or previously-connected WiFi)
#   2. wireless auto-discovery over mDNS (phone must have Wireless debugging on,
#      and have been paired to this PC once before)
# Falls back to copying the APK into a folder of your choice (for example a synced
# cloud folder) if no device can be reached. The folder comes from -DestDir or the
# RABBITHOLE_DEPLOY_DIR environment variable; with neither set the copy is skipped.
#
# Usage:
#   .\deploy.ps1                 # build + install on phone (WiFi or USB)
#   .\deploy.ps1 -DestDir D:\Apps\Rabbithole   # also copy the APK to that folder
#   .\deploy.ps1 -Copy           # also copy the APK to $env:RABBITHOLE_DEPLOY_DIR
#   .\deploy.ps1 -NoLaunch       # install but don't relaunch the app

param(
    [string]$DestDir = $env:RABBITHOLE_DEPLOY_DIR,
    [switch]$Copy,
    [switch]$NoLaunch
)

$ErrorActionPreference = "Stop"
$root = $PSScriptRoot
$pkg  = "se.lindahl.rabbithole"

# Android Studio's bundled JDK (no system Java required).
$jbr = "C:\Program Files\Android\Android Studio\jbr"
if (Test-Path $jbr) { $env:JAVA_HOME = $jbr }

$adb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"

function Get-ConnectedDevice {
    $lines = & $adb devices | Select-String "\tdevice$"
    if ($lines) { return ($lines[0].ToString() -split "\t")[0] }
    return $null
}

# --- Build ---
Write-Host "Building debug APK..." -ForegroundColor Cyan
# -p so the build works no matter which directory the script is started from.
& "$root\gradlew.bat" -p $root :app:assembleDebug --console=plain
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed (exit $LASTEXITCODE)" }

$apk = Join-Path $root "app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path $apk)) { throw "APK not found at $apk" }

# --- Find a device (USB / already-connected, else discover over WiFi) ---
$device = Get-ConnectedDevice
if (-not $device) {
    Write-Host "No device connected; scanning WiFi (mDNS)..." -ForegroundColor Cyan
    $svc = & $adb mdns services 2>$null | Select-String "_adb-tls-connect._tcp"
    if ($svc) {
        $addr = [regex]::Match($svc[0].ToString(), "(\d+\.\d+\.\d+\.\d+:\d+)").Value
        if ($addr) {
            Write-Host "  found $addr, connecting..." -ForegroundColor DarkCyan
            & $adb connect $addr | Out-Null
            Start-Sleep -Milliseconds 800
            $device = Get-ConnectedDevice
        }
    }
}

# --- Install ---
if ($device) {
    Write-Host "Installing on $device ..." -ForegroundColor Cyan
    # -r updates in place and keeps the app's data. If the signing key differs from
    # the installed copy, adb refuses (INSTALL_FAILED_UPDATE_INCOMPATIBLE) rather than
    # wiping anything; never "fix" that with an uninstall - back up the data first.
    & $adb -s $device install -r $apk
    if ($LASTEXITCODE -ne 0) { throw "adb install failed (exit $LASTEXITCODE)" }
    if (-not $NoLaunch) {
        & $adb -s $device shell am force-stop $pkg
        # NOTE: use `am start`, NOT `adb shell monkey`. Monkey is the UI-exerciser tool
        # and can inject device-state events (e.g. toggling auto-rotate) as side effects.
        # The activity class keeps the code namespace (com.rabbithole.app) while the
        # installed package id is se.lindahl.rabbithole, so spell out the full component.
        & $adb -s $device shell am start -n "$pkg/com.rabbithole.app.MainActivity" | Out-Null
    }
    Write-Host "Installed on $device." -ForegroundColor Green
} else {
    Write-Host "No device reachable over USB or WiFi." -ForegroundColor Yellow
    $Copy = $true  # force the fallback so the build isn't wasted
    Write-Host "Tip: enable Wireless debugging on the phone (same WiFi), then re-run." -ForegroundColor DarkYellow
}

# --- Optional / fallback: copy the APK to a folder ---
if ($Copy -or $PSBoundParameters.ContainsKey('DestDir')) {
    if ([string]::IsNullOrWhiteSpace($DestDir)) {
        Write-Host "Skipping the APK copy: no destination set. Pass -DestDir <folder> or set RABBITHOLE_DEPLOY_DIR." -ForegroundColor Yellow
        Write-Host "The APK is at $apk" -ForegroundColor Yellow
    } else {
        if (-not (Test-Path $DestDir)) { New-Item -ItemType Directory -Force -Path $DestDir | Out-Null }
        $destApk = Join-Path $DestDir "rabbithole-latest.apk"
        Copy-Item $apk $destApk -Force
        Write-Host "Copied APK to $destApk" -ForegroundColor Green
    }
}

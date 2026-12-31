# Windows one-shot setup for the BalaSpeak Android project.
#   .\scripts\windows-setup.bat   -> fetches the source branch (no extra downloads:
#                                    every voice comes from the phone's own TTS)
[CmdletBinding()]
param(
    [string]$Branch = "arena/05c3abe6-apk-revarcing"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
Set-Location $root

try { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 } catch {}

function Step($text) { Write-Host ""; Write-Host "==> $text" -ForegroundColor Cyan }

# The default branch of this repository is only a stub; the real sources live on
# the work branch. Fetch it when settings.gradle.kts is missing.
if (-not (Test-Path (Join-Path $root "settings.gradle.kts"))) {
    Step "Fetching branch $Branch (the main branch only holds a README)"
    git fetch origin $Branch
    if ($LASTEXITCODE -ne 0) { throw "git fetch failed - check your network or run: git remote -v" }
    git checkout -B v34 FETCH_HEAD
    if ($LASTEXITCODE -ne 0) { throw "git checkout failed" }
}
else {
    Write-Host "sources present (settings.gradle.kts found)" -ForegroundColor DarkGray
}

Step "Done. Next: open this folder in Android Studio and press Run."
Write-Host "  build release APK : gradlew.bat :app:assembleRelease" -ForegroundColor Yellow
Write-Host "  install to phone  : adb install -r app\build\outputs\apk\release\app-release.apk" -ForegroundColor Yellow

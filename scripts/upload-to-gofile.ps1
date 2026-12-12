# Mirrors every voice model the app uses into a gofile.io folder, then writes the links.
#
#   powershell -ExecutionPolicy Bypass -File scripts\upload-to-gofile.ps1
#
# Result: gofile-links.txt next to this script (folder link + per-file links) and a
# gofile block you can paste into scripts\voice-catalog.json -> "sources.gofile".
#
# Note: gofile deletes free files after ~10 days without a download. Keep a second copy
# (GitHub release assets or your own cloud) if you want them forever.
[CmdletBinding()]
param(
    [string]$OutDir = "$env:TEMP\balaspeak-models",
    [string]$FolderId = ""     # optional: an existing gofile folder id
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$catalogPath = Join-Path $root "scripts\voice-catalog.json"
try { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 } catch {}

$catalog = Get-Content $catalogPath -Raw | ConvertFrom-Json
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

# 1. download every file once
$files = @()
foreach ($p in $catalog.packs) { foreach ($f in $p.files) { $files += $f } }
foreach ($e in $catalog.engine) { $files += $e }

foreach ($f in $files) {
    $target = Join-Path $OutDir $f.name
    if ((Test-Path $target) -and (Get-Item $target).Length -gt 1000) {
        Write-Host "have $($f.name)" -ForegroundColor DarkGray
        continue
    }
    Write-Host "downloading $($f.name)" -ForegroundColor Cyan
    Invoke-WebRequest -Uri $f.url -OutFile $target -UseBasicParsing
    Write-Host ("  {0:N0} bytes" -f (Get-Item $target).Length) -ForegroundColor DarkGray
}

# 2. pick a gofile upload server
$servers = Invoke-RestMethod -Uri "https://api.gofile.io/servers" -UseBasicParsing
$server = $servers.data.servers[0].name
if (-not $server) { throw "gofile did not return an upload server" }
Write-Host "uploading through $server" -ForegroundColor Cyan

# 3. upload, one file at a time
$lines = New-Object System.Collections.Generic.List[string]
$folder = $FolderId
foreach ($f in $files) {
    $path = Join-Path $OutDir $f.name
    Write-Host "uploading $($f.name) ..." -ForegroundColor Yellow
    $form = @{ file = Get-Item $path }
    if ($folder) { $form["folderId"] = $folder }
    $uri = "https://$server.gofile.io/contents/uploadfile"
    $resp = Invoke-RestMethod -Uri $uri -Method Post -Form $form -UseBasicParsing
    if ($resp.status -ne "ok") { Write-Host "  failed: $($resp.status)" -ForegroundColor Red; continue }
    if (-not $folder) { $folder = $resp.data.parentFolder }
    $lines.Add("$($f.name)`t$($resp.data.downloadPage)") | Out-Null
    Write-Host "  ok -> $($resp.data.downloadPage)" -ForegroundColor Green
}

$out = Join-Path $root "gofile-links.txt"
$lines | Set-Content -Path $out -Encoding UTF8
Write-Host ""
Write-Host "folder: https://gofile.io/d/$folder" -ForegroundColor Green
Write-Host "links:  $out" -ForegroundColor Green

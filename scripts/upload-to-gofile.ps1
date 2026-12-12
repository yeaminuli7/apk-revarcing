# Mirrors every voice model the app can use into one gofile.io folder, then writes the links.
#
#   powershell -ExecutionPolicy Bypass -File scripts\upload-to-gofile.ps1
#
# Optional:  -FolderId  "<uuid>"   upload into an existing gofile folder
#            -Token     "<token>"  your own gofile account token
#            -OnlyFiles "bn-model.onnx,vocos.int8.onnx"
#            -OutDir    "D:\models"  keep the downloads (default: %TEMP%\balaspeak-models)
#
# Result: gofile-links.txt in the repo root (folder link + one line per file) and a
# "gofile" block to paste into scripts\voice-catalog.json -> sources.gofile.
#
# Works with Windows PowerShell 5.1 (the one that ships with Windows 10).
# gofile deletes free/guest content after ~10 days without a download, so keep a second
# copy (GitHub release assets) if you want the models forever.
[CmdletBinding()]
param(
    [string]$OutDir   = "$env:TEMP\balaspeak-models",
    [string]$FolderId = "",
    [string]$Token    = "",
    [string]$OnlyFiles = ""
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$catalogPath = Join-Path $root "scripts\voice-catalog.json"

try { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 } catch {}
Add-Type -AssemblyName System.Net.Http | Out-Null

if (-not (Test-Path $catalogPath)) { throw "catalog not found: $catalogPath" }
$catalog = Get-Content $catalogPath -Raw | ConvertFrom-Json
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

# ------------------------------------------------------------------ 1. what to upload
$files = New-Object System.Collections.Generic.List[object]
foreach ($p in $catalog.packs)  { foreach ($f in $p.files) { $files.Add($f) } }
foreach ($e in $catalog.engine) { $files.Add($e) }
if ($OnlyFiles) {
    $keep = $OnlyFiles.Split(",") | ForEach-Object { $_.Trim() }
    $files = @($files | Where-Object { $keep -contains $_.name })
}
Write-Host ("{0} file(s), total {1:N0} bytes" -f $files.Count, (($files | Measure-Object -Property bytes -Sum).Sum)) -ForegroundColor Cyan

# ------------------------------------------------------------------ 2. download once
foreach ($f in $files) {
    $target = Join-Path $OutDir $f.name
    if ((Test-Path $target) -and ((Get-Item $target).Length -gt 1000)) {
        Write-Host "have        $($f.name)" -ForegroundColor DarkGray
        continue
    }
    Write-Host "downloading $($f.name)" -ForegroundColor Cyan
    $old = $ProgressPreference; $ProgressPreference = "SilentlyContinue"
    $wc = New-Object System.Net.WebClient
    $wc.Headers.Add("User-Agent", "BalaSpeak-model-mirror/1.0")
    $wc.DownloadFile($f.url, $target)
    $ProgressPreference = $old
    Write-Host ("            {0:N0} bytes" -f (Get-Item $target).Length) -ForegroundColor DarkGray
}

# ------------------------------------------------------------------ 3. upload
# Current gofile API: POST https://upload.gofile.io/uploadfile (multipart: file, folderId, token).
# Without a token the first upload creates a guest account + folder; both ids come back in the
# response and are reused for the remaining files so everything lands in ONE folder.
$UPLOAD = "https://upload.gofile.io/uploadfile"
$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromHours(6)

function Upload-One([string]$path, [string]$name, [string]$folder, [string]$tok) {
    $fs  = [System.IO.File]::OpenRead($path)
    $mp  = New-Object System.Net.Http.MultipartFormDataContent
    $sc  = New-Object System.Net.Http.StreamContent($fs)
    $sc.Headers.ContentType = New-Object System.Net.Http.Headers.MediaTypeHeaderValue("application/octet-stream")
    $mp.Add($sc, "file", $name)
    if ($folder) { $mp.Add((New-Object System.Net.Http.StringContent($folder)), "folderId") }
    if ($tok)    { $mp.Add((New-Object System.Net.Http.StringContent($tok)), "token") }
    try {
        $resp = $client.PostAsync($UPLOAD, $mp).GetAwaiter().GetResult()
        $body = $resp.Content.ReadAsStringAsync().GetAwaiter().GetResult()
    } finally {
        $mp.Dispose(); $fs.Dispose()
    }
    return $body
}

$lines = New-Object System.Collections.Generic.List[string]
$folder = $FolderId
$guestToken = $Token
$failed = 0

foreach ($f in $files) {
    $path = Join-Path $OutDir $f.name
    $size = (Get-Item $path).Length
    Write-Host ("uploading   {0}  ({1:N0} bytes) ..." -f $f.name, $size) -ForegroundColor Yellow

    $body = $null
    for ($attempt = 1; $attempt -le 3; $attempt++) {
        try { $body = Upload-One $path $f.name $folder $guestToken } catch {
            Write-Host "  attempt $attempt failed: $($_.Exception.Message)" -ForegroundColor Red
            $body = $null; Start-Sleep -Seconds (5 * $attempt); continue
        }
        $obj = $null
        try { $obj = $body | ConvertFrom-Json } catch { $obj = $null }
        if ($obj -and $obj.status -eq "ok") { break }
        if ($obj) { $msg = "$($obj.status) - $($obj.data)" } else { $msg = $body }
        Write-Host "  attempt $attempt answered: $msg" -ForegroundColor Red
        $obj = $null; Start-Sleep -Seconds (5 * $attempt)
    }

    if (-not $obj) { Write-Host "  FAILED $($f.name)" -ForegroundColor Red; $failed++; continue }
    $d = $obj.data
    if (-not $folder)     { $folder = $d.parentFolder }
    if (-not $guestToken -and $d.guestToken) { $guestToken = $d.guestToken }
    $lines.Add("$($f.name)`t$($d.downloadPage)") | Out-Null
    Write-Host "  ok        $($d.downloadPage)" -ForegroundColor Green
}

$client.Dispose()

$out = Join-Path $root "gofile-links.txt"
$lines | Set-Content -Path $out -Encoding UTF8
Write-Host ""
if ($folder) {
    Write-Host "FOLDER  https://gofile.io/d/$folder" -ForegroundColor Green
    Add-Content -Path $out -Value "FOLDER`thttps://gofile.io/d/$folder" -Encoding UTF8
}
Write-Host "LINKS   $out" -ForegroundColor Green
if ($guestToken) {
    Write-Host "TOKEN   $guestToken  (only for continuing this upload later; it is not needed to download)" -ForegroundColor DarkGray
}
if ($failed -gt 0) { Write-Host "$failed file(s) failed - run the script again, finished files are kept." -ForegroundColor Red; exit 1 }
Write-Host "All files uploaded." -ForegroundColor Green

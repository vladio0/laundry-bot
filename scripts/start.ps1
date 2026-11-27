# Starts a Cloudflare quick tunnel, then the bot with MINIAPP_URL pointing at it.
# A quick tunnel gets a new *.trycloudflare.com address on every start; the app re-registers
# the Telegram menu button and the Monobank webhook with that address on startup.
#
# Usage (from the project root):  .\scripts\start.ps1
# Requirements: Java 21+, cloudflared (winget install Cloudflare.cloudflared), built jar (mvn package)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$jar = Join-Path $root "target\laundry-706.jar"
if (-not (Test-Path $jar)) { throw "Build first: mvn package  (expected $jar)" }
if (-not (Get-Command cloudflared -ErrorAction SilentlyContinue)) {
    throw "cloudflared not found. Install it: winget install Cloudflare.cloudflared"
}

$port = if ($env:PORT) { $env:PORT } else { "8080" }
$log = Join-Path $env:TEMP "laundry-706-tunnel.log"
Remove-Item $log -ErrorAction SilentlyContinue

Write-Host "Starting Cloudflare tunnel -> http://localhost:$port ..."
$tunnel = Start-Process cloudflared -ArgumentList "tunnel", "--no-autoupdate", "--url", "http://localhost:$port", "--logfile", $log `
    -WindowStyle Hidden -PassThru

try {
    $url = $null
    for ($i = 0; $i -lt 60 -and -not $url; $i++) {
        Start-Sleep -Seconds 1
        if (Test-Path $log) {
            $m = Select-String -Path $log -Pattern "https://[a-z0-9-]+\.trycloudflare\.com" | Select-Object -First 1
            if ($m) { $url = $m.Matches[0].Value }
        }
    }
    if (-not $url) { throw "Tunnel did not report a URL in 60s, see $log" }

    Write-Host "Mini App URL: $url" -ForegroundColor Green
    $env:MINIAPP_URL = $url
    $env:PORT = $port
    java -jar $jar
}
finally {
    Write-Host "Stopping tunnel..."
    Stop-Process -Id $tunnel.Id -ErrorAction SilentlyContinue
}

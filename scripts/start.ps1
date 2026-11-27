# Starts a public HTTPS tunnel, then the bot with MINIAPP_URL pointing at it.
#
#   * ngrok (preferred): set NGROK_DOMAIN in .env to your free static domain from
#     https://dashboard.ngrok.com/domains - the URL then never changes.
#     One-time setup:  winget install ngrok.ngrok ;  ngrok config add-authtoken <token>
#   * Cloudflare quick tunnel (fallback when NGROK_DOMAIN is empty): new *.trycloudflare.com URL
#     on every start. Requires: winget install Cloudflare.cloudflared
#
# On startup the app re-registers the Telegram menu button and the Monobank webhook with the URL.
# Usage (from the project root):  .\scripts\start.ps1

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$jar = Join-Path $root "target\laundry-706.jar"
if (-not (Test-Path $jar)) { throw "Build first: mvn package  (expected $jar)" }

function Get-DotEnv([string]$name) {
    $envFile = Join-Path $root ".env"
    if (-not (Test-Path $envFile)) { return $null }
    $line = Get-Content $envFile | Where-Object { $_ -match "^\s*$name\s*=" } | Select-Object -First 1
    if ($line) { return ($line -split "=", 2)[1].Trim() }
    return $null
}

function Find-Exe([string]$name, [string[]]$extraPaths) {
    $cmd = Get-Command $name -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    foreach ($p in $extraPaths) { if (Test-Path $p) { return $p } }
    return $null
}

$port = if ($env:PORT) { $env:PORT } else { "8080" }
$ngrokDomain = if ($env:NGROK_DOMAIN) { $env:NGROK_DOMAIN } else { Get-DotEnv "NGROK_DOMAIN" }
$tunnel = $null

try {
    if ($ngrokDomain) {
        $ngrokDomain = $ngrokDomain -replace "^https?://", "" -replace "/+$", ""
        if ($ngrokDomain -notmatch "^[a-z0-9-]+(\.[a-z0-9-]+)+$") {
            throw "NGROK_DOMAIN in .env must be a domain like name.ngrok-free.dev (the authtoken goes to: ngrok config add-authtoken ...)"
        }
        $wingetNgrok = Get-ChildItem "$env:LOCALAPPDATA\Microsoft\WinGet\Packages\Ngrok.Ngrok_*\ngrok.exe" -ErrorAction SilentlyContinue |
            Select-Object -First 1 -ExpandProperty FullName
        $ngrok = Find-Exe "ngrok" @("$env:LOCALAPPDATA\Microsoft\WinGet\Links\ngrok.exe", $wingetNgrok)
        if (-not $ngrok) { throw "ngrok not found. Install it: winget install ngrok.ngrok (then open a new terminal)" }

        Write-Host "Starting ngrok tunnel https://$ngrokDomain -> http://localhost:$port ..."
        $tunnel = Start-Process $ngrok -ArgumentList "http", "--domain=$ngrokDomain", $port -WindowStyle Hidden -PassThru
        $url = $null
        for ($i = 0; $i -lt 30 -and -not $url; $i++) {
            Start-Sleep -Seconds 1
            if ($tunnel.HasExited) { throw "ngrok exited (code $($tunnel.ExitCode)). Run it by hand to see why: ngrok http --domain=$ngrokDomain $port" }
            try {
                $t = Invoke-RestMethod "http://127.0.0.1:4040/api/tunnels" -TimeoutSec 2
                $url = ($t.tunnels | Where-Object { $_.public_url -like "https://*" } | Select-Object -First 1).public_url
            } catch { }
        }
        if (-not $url) { throw "ngrok did not open a tunnel in 30s. Run it by hand to see why: ngrok http --domain=$ngrokDomain $port" }
    }
    else {
        $cloudflared = Find-Exe "cloudflared" @("${env:ProgramFiles(x86)}\cloudflared\cloudflared.exe", "$env:ProgramFiles\cloudflared\cloudflared.exe")
        if (-not $cloudflared) { throw "No tunnel tool found. Set NGROK_DOMAIN in .env (recommended) or install cloudflared." }

        $log = Join-Path $env:TEMP "laundry-706-tunnel.log"
        Remove-Item $log -ErrorAction SilentlyContinue
        Write-Host "Starting Cloudflare quick tunnel -> http://localhost:$port ..."
        $tunnel = Start-Process $cloudflared -ArgumentList "tunnel", "--no-autoupdate", "--url", "http://localhost:$port", "--logfile", $log `
            -WindowStyle Hidden -PassThru
        $url = $null
        for ($i = 0; $i -lt 60 -and -not $url; $i++) {
            Start-Sleep -Seconds 1
            if (Test-Path $log) {
                $m = Select-String -Path $log -Pattern "https://[a-z0-9-]+\.trycloudflare\.com" | Select-Object -First 1
                if ($m) { $url = $m.Matches[0].Value }
            }
        }
        if (-not $url) {
            if (Test-Path $log) { Get-Content $log -Tail 5 | Write-Host -ForegroundColor DarkGray }
            throw "Cloudflare did not give a tunnel URL in 60s (api.trycloudflare.com may be blocked on this network). Use ngrok: set NGROK_DOMAIN in .env."
        }
    }

    Write-Host "Mini App URL: $url" -ForegroundColor Green
    $env:MINIAPP_URL = $url
    $env:PORT = $port
    java -jar $jar
}
finally {
    if ($tunnel -and -not $tunnel.HasExited) {
        Write-Host "Stopping tunnel..."
        Stop-Process -Id $tunnel.Id -ErrorAction SilentlyContinue
    }
}

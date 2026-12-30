param(
    [switch]$SkipBackendTests
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

docker compose -f compose.local.yml up -d --build

$deadline = (Get-Date).AddMinutes(8)
do {
    try {
        Invoke-WebRequest -UseBasicParsing -Uri "http://localhost:8000/api/public/config" -TimeoutSec 5 | Out-Null
        break
    } catch {
        if ((Get-Date) -gt $deadline) { throw "Timed out waiting for the local stack" }
        Start-Sleep -Seconds 3
    }
} while ($true)

$checks = @(
    @("/", "200"),
    @("/api/public/config", "200"),
    @("/account", "200"),
    @("/remotes/family/remoteEntry.js", "200"),
    @("/remotes/admin/remoteEntry.js", "200"),
    @("/api/me", "401"),
    @("/m/no-such-memorial", "404")
)

foreach ($check in $checks) {
    $status = (& curl.exe -s -o NUL -w "%{http_code}" ("http://localhost:8000" + $check[0])).Trim()
    if ($status -ne $check[1]) {
        throw "$($check[0]) returned $status, expected $($check[1])"
    }
    Write-Host "$($check[0]) -> $status"
}

if (-not $SkipBackendTests) {
    docker run --rm -v "${root}:/src" -w /src/services/core --network digital-legacy-local_default `
        maven:3.9-eclipse-temurin-21 mvn -B -ntp `
        "-DDB_URL=jdbc:postgresql://postgres:5432/legacy" `
        "-DDB_USER=legacy" "-DDB_PASSWORD=legacy" verify
}

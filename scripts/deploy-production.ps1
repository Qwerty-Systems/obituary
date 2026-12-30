param(
    [string]$EnvFile = "docker-stack.env",
    [string]$StackName = "digital-legacy"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

if (-not (Test-Path $EnvFile)) {
    throw "Environment file '$EnvFile' was not found"
}

Get-Content $EnvFile | ForEach-Object {
    $line = $_.Trim()
    if ($line -and -not $line.StartsWith("#") -and $line.Contains("=")) {
        $key, $value = $line.Split("=", 2)
        [Environment]::SetEnvironmentVariable($key.Trim(), $value.Trim(), "Process")
    }
}

docker stack deploy --with-registry-auth --resolve-image=always -c docker-stack.yml $StackName

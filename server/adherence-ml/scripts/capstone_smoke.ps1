# PowerShell 5.1 capstone smoke check for dosezy-adherence-ml.
# Saves real command output to server/adherence-ml/docs/evidence/docker-smoke.txt.
# Stops at the first failure with a clear message.

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$AdherenceDir = Split-Path -Parent $ScriptDir
$RepoRoot = Split-Path -Parent (Split-Path -Parent $AdherenceDir)
$EvidenceDir = Join-Path $AdherenceDir "docs\evidence"
$OutFile = Join-Path $EvidenceDir "docker-smoke.txt"

if (-not (Test-Path $EvidenceDir)) {
    New-Item -ItemType Directory -Path $EvidenceDir -Force | Out-Null
}

function Invoke-Step {
    param(
        [Parameter(Mandatory = $true)][string]$Label,
        [Parameter(Mandatory = $true)][scriptblock]$Command
    )
    Write-Host "==> $Label"
    "=== $Label ===" | Out-File -FilePath $OutFile -Append -Encoding utf8
    $global:LASTEXITCODE = 0
    try {
        $output = & $Command 2>&1
    } catch {
        $_ | Out-String | Out-File -FilePath $OutFile -Append -Encoding utf8
        Write-Host "FAILED: $Label" -ForegroundColor Red
        Write-Host $_.Exception.Message -ForegroundColor Red
        exit 1
    }
    if ($null -ne $output) {
        $output | Out-String | Out-File -FilePath $OutFile -Append -Encoding utf8
        $output | Write-Host
    }
    if ($LASTEXITCODE -ne 0) {
        Write-Host "FAILED: $Label (exit code $LASTEXITCODE)" -ForegroundColor Red
        exit $LASTEXITCODE
    }
    return $output
}

if (-not $env:ADHERENCE_SERVICE_TOKEN -or $env:ADHERENCE_SERVICE_TOKEN.Length -lt 16) {
    Write-Host "ERROR: Set ADHERENCE_SERVICE_TOKEN (at least 16 characters) before running this script." -ForegroundColor Red
    exit 2
}

"Capstone smoke evidence - $(Get-Date -Format o)" | Out-File -FilePath $OutFile -Encoding utf8
Push-Location $RepoRoot
try {
    Invoke-Step "docker compose --profile adherence up -d --build" {
        docker compose --profile adherence up -d --build
    } | Out-Null

    Invoke-Step "docker compose ps" {
        docker compose --profile adherence ps
    } | Out-Null

    $healthStatus = (Invoke-Step "health status inspect" {
        docker inspect --format '{{.State.Health.Status}}' dosezy-adherence-ml
    } | Out-String).Trim()
    if ($healthStatus -ne "healthy" -and $healthStatus -ne "starting") {
        Write-Host "FAILED: unexpected container health status '$healthStatus'" -ForegroundColor Red
        exit 1
    }

    $idOut = (Invoke-Step "non-root user check" {
        docker compose exec -T dosezy-adherence-ml id
    } | Out-String).Trim()
    if ($idOut -match "uid=0\(") {
        Write-Host "FAILED: container is running as root ($idOut)" -ForegroundColor Red
        exit 1
    }

    Invoke-Step "in-container /health check" {
        docker compose exec -T dosezy-adherence-ml python -c "import urllib.request; print(urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=3).read().decode())"
    } | Out-Null

    $portJson = (Invoke-Step "confirm port 8000 is not published" {
        docker inspect --format '{{json .NetworkSettings.Ports}}' dosezy-adherence-ml
    } | Out-String).Trim()
    if ($portJson -notmatch '"8000/tcp":null') {
        Write-Host "FAILED: port 8000 should NOT be published, got: $portJson" -ForegroundColor Red
        exit 1
    }

    Invoke-Step "docker stats memory footprint" {
        docker stats --no-stream dosezy-adherence-ml
    } | Out-Null

    Write-Host "SUCCESS: smoke evidence saved to $OutFile" -ForegroundColor Green
} finally {
    Pop-Location
}

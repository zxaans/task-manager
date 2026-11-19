# Security scan entry point: semgrep (SAST) + trivy (dependency CVEs) + gitleaks (secrets).
#
# Usage:
#   .\scripts\security-scan.ps1
#   .\scripts\security-scan.ps1 -Target src
#
# Each tool is optional: a missing one prints an install hint and the rest still run.

param(
    [string]$Target = "."
)

$projectRoot = Split-Path -Parent $PSScriptRoot
Set-Location $projectRoot

function Test-CommandExists([string]$name) {
    return [bool](Get-Command $name -ErrorAction SilentlyContinue)
}

$exit = 0

# ---- semgrep: source-level patterns (injection, crypto misuse, unsafe deserialization)
if (Test-CommandExists "semgrep") {
    Write-Host "== semgrep (SAST) =="
    # p/java covers common Java issues; p/owasp-top-ten adds web-specific checks.
    semgrep scan --config p/java --config p/owasp-top-ten --error --quiet --exclude target --exclude logs $Target
    if ($LASTEXITCODE -ne 0) { $exit = 1 }
} else {
    Write-Host "semgrep not installed: pip install semgrep"
}

# ---- trivy: dependency vulnerability scan (pom.xml and transitive jars)
if (Test-CommandExists "trivy") {
    Write-Host "== trivy (dependencies) =="
    trivy fs --scanners vuln --severity HIGH,CRITICAL --skip-dirs target --skip-dirs logs --skip-dirs .git $Target
    if ($LASTEXITCODE -ne 0) { $exit = 1 }
} else {
    Write-Host "trivy not installed: winget install AquaSecurity.Trivy"
}

# ---- secrets: gitleaks preferred; fall back to detect-secrets when GitHub downloads are blocked
if (Test-CommandExists "gitleaks") {
    Write-Host "== gitleaks (secrets) =="
    gitleaks detect --source $Target --no-git --no-banner --redact --verbose
    if ($LASTEXITCODE -ne 0) { $exit = 1 }
} elseif (Test-CommandExists "detect-secrets") {
    Write-Host "== detect-secrets (secrets) =="
    # Print detector type and line only; never echo the secret value.
    $tmp = Join-Path $env:TEMP "detect-secrets-scan.json"
    detect-secrets scan --all-files `
        --exclude-files "^target/" `
        --exclude-files "^logs/" `
        --exclude-files "^\.git/" `
        --exclude-files "\.log$" > $tmp
    $parsed = Get-Content $tmp -Raw | ConvertFrom-Json
    $found = $parsed.results.PSObject.Properties
    if ($found.Count -eq 0) {
        Write-Host "no secrets found"
    } else {
        foreach ($f in $found) {
            foreach ($item in $f.Value) {
                Write-Host "  $($f.Name):$($item.line_number)  $($item.type)"
            }
        }
        Write-Host "note: .env is expected here and is covered by .gitignore"
    }
} else {
    Write-Host "no secret scanner: install gitleaks (winget) or detect-secrets (pip)"
}

exit $exit

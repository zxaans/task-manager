# Initialize the dedicated test database (task_manager_test).
#
# Why this exists: schema.sql hardcodes "CREATE DATABASE task_manager", so a fresh
# machine following README only creates the dev database, while tests point at
# task_manager_test and fail with "Unknown database" or "Access denied".
#
# Steps:
#   1. create database + grant to the app account (needs root)
#   2. apply schema.sql with the database name rewritten
#   3. apply migrations V1..V11 in order
#
# Usage:
#   .\scripts\init-test-db.ps1
#   .\scripts\init-test-db.ps1 -RootUser root -RootPassword secret
#
# The app account is read from .env (DB_USERNAME / DB_PASSWORD).

param(
    [string]$RootUser = "root",
    [string]$RootPassword
)

$ErrorActionPreference = "Stop"
$projectRoot = Split-Path -Parent $PSScriptRoot
Set-Location $projectRoot

$mysql = "C:\Program Files\MySQL\MySQL Server 5.7\bin\mysql.exe"
if (-not (Test-Path $mysql)) {
    throw "mysql.exe not found at $mysql"
}

if (-not (Test-Path ".env")) {
    throw ".env not found; copy .env.example first"
}

$cfg = @{}
Get-Content ".env" | ForEach-Object {
    if ($_ -match '^\s*([A-Za-z_]+)\s*=\s*(.*)$') { $cfg[$matches[1]] = $matches[2].Trim() }
}
$dbUser = $cfg['DB_USERNAME']
$dbPass = $cfg['DB_PASSWORD']
if (-not $dbUser) { throw "DB_USERNAME missing in .env" }

if (-not $RootPassword) {
    $sec = Read-Host "MySQL root password" -AsSecureString
    $RootPassword = [System.Runtime.InteropServices.Marshal]::PtrToStringAuto(
        [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec))
}

$testDb = "task_manager_test"

Write-Host "1/3 creating $testDb and granting to $dbUser"
$grantSql = "CREATE DATABASE IF NOT EXISTS $testDb DEFAULT CHARACTER SET utf8mb4 DEFAULT COLLATE utf8mb4_unicode_ci; " +
"GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, DROP, INDEX, ALTER ON $testDb.* TO '$dbUser'@'localhost'; " +
"FLUSH PRIVILEGES;"
& $mysql -u $RootUser "-p$RootPassword" --default-character-set=utf8mb4 -e $grantSql
if ($LASTEXITCODE -ne 0) { throw "create database or grant failed" }

Write-Host "2/3 applying schema.sql"
$schema = (Get-Content "src\main\resources\schema.sql" -Raw) -replace 'task_manager', $testDb
$tmp = Join-Path $env:TEMP "schema-test.sql"
[System.IO.File]::WriteAllText($tmp, $schema, (New-Object System.Text.UTF8Encoding($false)))
& $mysql -u $dbUser "-p$dbPass" --default-character-set=utf8mb4 -e "source $($tmp -replace '\\','/')"
if ($LASTEXITCODE -ne 0) { throw "schema.sql failed" }

Write-Host "3/3 applying migrations"
$files = Get-ChildItem "src\main\resources\db\migration\*.sql" |
    Sort-Object { [int](($_.Name -split '__')[0] -replace 'V','') }
foreach ($f in $files) {
    $p = $f.FullName -replace '\\','/'
    & $mysql -u $dbUser "-p$dbPass" --default-character-set=utf8mb4 -D $testDb -e "source $p"
    if ($LASTEXITCODE -ne 0) { throw "$($f.Name) failed" }
    Write-Host "  ok $($f.Name)"
}

Write-Host "done: $testDb is ready; run mvn test"

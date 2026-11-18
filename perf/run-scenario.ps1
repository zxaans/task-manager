# 一键跑单个压测场景：确保 Redis 与应用在跑，重置环境后调 k6
# 用法：
#   .\perf\run-scenario.ps1 -Script s2-list-page1.js -Env "VUS=10,DURATION=15s"
#   .\perf\run-scenario.ps1 -Script s0-auth-noise.js -Env "VUS=5,DURATION=10s"

param(
    [string]$Script = "s0-auth-noise.js",
    [string]$Env = "VUS=10,DURATION=15s"
)

$ErrorActionPreference = "Continue"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

function Test-Port([int]$port) {
    try {
        $client = New-Object System.Net.Sockets.TcpClient
        $client.Connect("127.0.0.1", $port)
        $client.Close()
        return $true
    } catch {
        return $false
    }
}

# 1. Redis
if (-not (Test-Port 6379)) {
    $redisDir = "D:\_agent\_shared\bin\redis"
    Start-Process "$redisDir\redis-server.exe" -WorkingDirectory $redisDir -ArgumentList "--port", "6379" -WindowStyle Hidden | Out-Null
    Start-Sleep -Seconds 2
    Write-Host "redis started"
}

# 2. 应用
$appUp = $false
try {
    $code = curl.exe -s -o NUL -w "%{http_code}" http://127.0.0.1:9090/actuator/health 2>$null
    if ($code -eq "200") { $appUp = $true }
} catch { }

if (-not $appUp) {
    $env:DB_URL = "jdbc:mysql://localhost:3306/task_manager_perf?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true"
    $env:MYBATIS_LOG_IMPL = "org.apache.ibatis.logging.nologging.NoLoggingImpl"
    $env:LOG_LEVEL_APP = "INFO"
    $env:LOG_LEVEL_MYBATIS = "WARN"
    $env:LOG_FILE_NAME = "NUL"
    $env:TASK_REMINDER_SCAN_ENABLED = "false"
    Start-Process java -ArgumentList "-jar", "target\task-manager-1.0.0-SNAPSHOT.jar" -WorkingDirectory $root -RedirectStandardOutput "$root\perf\results\app.log" -RedirectStandardError "$root\perf\results\app.err.log" -WindowStyle Hidden | Out-Null
    for ($i = 0; $i -lt 40; $i++) {
        Start-Sleep -Seconds 2
        try {
            $code = curl.exe -s -o NUL -w "%{http_code}" http://127.0.0.1:9090/actuator/health 2>$null
            if ($code -eq "200") { $appUp = $true; break }
        } catch { }
    }
    Write-Host "app up: $appUp"
}

if (-not $appUp) {
    Write-Error "应用没起来，看 perf/results/app.log"
    exit 1
}

# 3. k6
$k6 = "C:\Program Files\k6\k6.exe"
$k6Args = @("run", "perf\scripts\$Script")
foreach ($pair in $Env.Split(',')) {
    $kv = $pair.Split('=', 2)
    if ($kv.Count -eq 2) { $k6Args += "-e"; $k6Args += "$($kv[0])=$($kv[1])" }
}

& $k6 @k6Args
exit $LASTEXITCODE

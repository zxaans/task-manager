# 关闭本地 Redis
#
# 用 redis-cli shutdown 走正常退出流程，别直接 Stop-Process：
# 配置里开了 RDB 快照，直接杀进程会丢最后一次落盘。
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\stop-redis.ps1

param(
    [string]$RedisHome = $(if ($env:REDIS_HOME) { $env:REDIS_HOME } else { "D:\_agent\_shared\bin\redis" }),
    [int]$Port = 6379
)

$cli = Join-Path $RedisHome "redis-cli.exe"

if (-not (Test-Path $cli)) {
    Write-Host "[redis] 找不到 redis-cli.exe：$cli" -ForegroundColor Red
    exit 1
}

try {
    $pong = & $cli -p $Port ping 2>$null
} catch {
    $pong = $null
}

if ($pong -ne "PONG") {
    Write-Host "[redis] 本来就没在跑（端口 $Port）"
    exit 0
}

& $cli -p $Port shutdown | Out-Null
Start-Sleep -Milliseconds 500

if (Test-Path $cli) {
    try {
        $still = & $cli -p $Port ping 2>$null
    } catch {
        $still = $null
    }
    if ($still -eq "PONG") {
        Write-Host "[redis] 关闭失败，进程还在（端口 $Port）" -ForegroundColor Red
        exit 1
    }
}

Write-Host "[redis] 已关闭"

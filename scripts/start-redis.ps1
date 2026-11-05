# 启动本地 Redis（幂等）
#
# 已经在跑就直接返回，不重复起第二个进程；没跑才后台拉起并等 PONG。
# 给 IDEA 的 External Tool 和命令行共用，路径可用 REDIS_HOME 覆盖。
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\start-redis.ps1

param(
    [string]$RedisHome = $(if ($env:REDIS_HOME) { $env:REDIS_HOME } else { "D:\_agent\_shared\bin\redis" }),
    [int]$Port = 6379
)

$ErrorActionPreference = "Stop"

$server = Join-Path $RedisHome "redis-server.exe"
$cli = Join-Path $RedisHome "redis-cli.exe"
$conf = Join-Path $RedisHome "redis.windows.conf"

if (-not (Test-Path $server)) {
    Write-Host "[redis] 找不到 redis-server.exe：$server" -ForegroundColor Red
    Write-Host "[redis] 设置环境变量 REDIS_HOME 指向 Redis 目录，或改脚本里的默认路径" -ForegroundColor Yellow
    exit 1
}
if (-not (Test-Path $cli)) {
    Write-Host "[redis] 找不到 redis-cli.exe：$cli" -ForegroundColor Red
    exit 1
}

function Test-RedisUp {
    try {
        $pong = & $cli -p $Port ping 2>$null
        return ($pong -eq "PONG")
    } catch {
        return $false
    }
}

if (Test-RedisUp) {
    Write-Host "[redis] 已在运行（端口 $Port），跳过启动"
    exit 0
}

Write-Host "[redis] 没检测到服务，开始启动…"
Start-Process -FilePath $server `
    -ArgumentList "`"$conf`"" `
    -WorkingDirectory $RedisHome `
    -WindowStyle Hidden | Out-Null

# 最多等 5 秒；redis-server 起不来通常是端口被占或配置写错
for ($i = 0; $i -lt 20; $i++) {
    Start-Sleep -Milliseconds 250
    if (Test-RedisUp) {
        Write-Host "[redis] 启动成功（端口 $Port）"
        exit 0
    }
}

Write-Host "[redis] 启动超时，检查 $Port 是否被占用，或手动运行 redis-server.exe 看报错" -ForegroundColor Red
exit 1

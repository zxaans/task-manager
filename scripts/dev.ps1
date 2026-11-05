# 本地一键开发：先确保 Redis 起来了，再用 Maven 启动应用
#
# IDEA 里用 External Tool + Before launch 可以达到同样的效果（见 AGENTS.md）；
# 这个脚本是给命令行用的，不用开 IDEA 也能一条命令跑起来。
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\dev.ps1
#   powershell ... -File scripts\dev.ps1 -SkipRedis     # 只想跑应用，Redis 自己管

param(
    [string]$RedisHome = $(if ($env:REDIS_HOME) { $env:REDIS_HOME } else { "D:\_agent\_shared\bin\redis" }),
    [int]$Port = 6379,
    [string]$Mvn = $(if (Test-Path "D:\_agent\opencode\40-工具\wrappers\mvn.cmd") {
            "D:\_agent\opencode\40-工具\wrappers\mvn.cmd"
        } else {
            "mvn"
        }),
    [switch]$SkipRedis
)

$ErrorActionPreference = "Stop"

if (-not $SkipRedis) {
    & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot "start-redis.ps1") -RedisHome $RedisHome -Port $Port
    if ($LASTEXITCODE -ne 0) {
        Write-Host "[dev] Redis 没起来，应用照样能启动，但注销会返回 503。已中止。" -ForegroundColor Red
        exit $LASTEXITCODE
    }
}

Write-Host "[dev] 启动应用：$Mvn spring-boot:run" -ForegroundColor Cyan
& $Mvn spring-boot:run

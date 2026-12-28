# 本地启动脚本：读取项目根目录 .env 后启动后端服务
# 用法：
#   .\run-local.ps1              # 使用 .env 中的真实外部服务配置
#   .\run-local.ps1 -DevStub     # 外部服务（微信/天气/识别/试穿）走本地模拟，便于无凭据联调
param(
    [switch]$DevStub,
    [string]$Jar = "target\digital-wardrobe-server-1.0.0.jar"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root

if (-not (Test-Path $Jar)) {
    Write-Host "未找到 $Jar，先执行打包：mvn -s maven-settings.xml -DskipTests package"
    exit 1
}

$envFile = Join-Path $root ".env"
if (Test-Path $envFile) {
    Get-Content $envFile -Encoding UTF8 | ForEach-Object {
        $line = $_.Trim()
        if ($line -eq "" -or $line.StartsWith("#")) { return }
        $idx = $line.IndexOf("=")
        if ($idx -le 0) { return }
        $k = $line.Substring(0, $idx).Trim()
        $v = $line.Substring($idx + 1).Trim()
        if ($v.Length -ge 2 -and (($v.StartsWith('"') -and $v.EndsWith('"')) -or ($v.StartsWith("'") -and $v.EndsWith("'")))) {
            $v = $v.Substring(1, $v.Length - 2)
        }
        [Environment]::SetEnvironmentVariable($k, $v, "Process")
    }
}

if ($DevStub) {
    [Environment]::SetEnvironmentVariable("DEV_STUB_ENABLED", "true", "Process")
    Write-Host "[dev-stub] 外部服务使用本地模拟结果"
}

java -jar $Jar

$ErrorActionPreference = "Stop"
$TargetDir = Join-Path $PSScriptRoot "..\app\src\main\cpp\third_party\LibRaw"

if (Test-Path (Join-Path $TargetDir "libraw\libraw.h")) {
    Write-Host "LibRaw уже установлен в $TargetDir" -ForegroundColor Green
    exit 0
}

Write-Host "Клонирую LibRaw 0.21.3 в $TargetDir ..." -ForegroundColor Cyan
New-Item -ItemType Directory -Force -Path (Split-Path $TargetDir) | Out-Null
git clone --depth 1 --branch 0.21.3 https://github.com/LibRaw/LibRaw.git $TargetDir

Write-Host "Готово! Выполните Build -> Refresh Linked C++ Projects в Android Studio." -ForegroundColor Green

param(
    [switch]$SkipMaven
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root

$jpackage = $null
if ($env:JAVA_HOME) {
    $candidate = Join-Path $env:JAVA_HOME 'bin\jpackage.exe'
    if (Test-Path $candidate) {
        $jpackage = $candidate
    }
}
if (-not $jpackage) {
    $jpackage = (Get-Command jpackage -ErrorAction Stop).Source
}

if (-not $SkipMaven) {
    & mvn clean package
    if ($LASTEXITCODE -ne 0) {
        throw 'Maven 构建失败'
    }
}

$input = Join-Path $root 'target\jpackage-input'
New-Item -ItemType Directory -Force $input | Out-Null
Copy-Item (Join-Path $root 'target\water_meter_win-1.0-SNAPSHOT.jar') $input -Force

$dist = Join-Path $root 'dist'
New-Item -ItemType Directory -Force $dist | Out-Null
$appImage = Join-Path $dist 'WaterMeter'
if (Test-Path $appImage) {
    Remove-Item -LiteralPath $appImage -Recurse -Force
}

$commonArgs = @(
    '--name', 'WaterMeter',
    '--app-version', '1.0.0',
    '--vendor', 'WaterMeter',
    '--description', 'Water meter PC client',
    '--input', $input,
    '--main-jar', 'water_meter_win-1.0-SNAPSHOT.jar',
    '--main-class', 'com.watermeter.ui.MainFrame',
    '--icon', (Join-Path $root 'packaging\water_meter.ico'),
    '--add-modules', 'java.base,java.desktop',
    '--java-options', '-Dfile.encoding=UTF-8',
    '--dest', $dist
)

Write-Host '==> 生成绿色版 app-image ...'
& $jpackage @commonArgs --type app-image
if ($LASTEXITCODE -ne 0) {
    throw 'jpackage 生成 app-image 失败'
}

$zip = Join-Path $dist 'WaterMeter-1.0.0-portable-windows-x64.zip'
if (Test-Path $zip) {
    Remove-Item -LiteralPath $zip -Force
}
Write-Host '==> 压缩绿色版 ...'
Compress-Archive -Path $appImage -DestinationPath $zip -CompressionLevel Optimal

$hasWix = (Get-Command candle.exe -ErrorAction SilentlyContinue) -and (Get-Command light.exe -ErrorAction SilentlyContinue)
if ($hasWix) {
    Write-Host '==> 生成安装版 setup.exe ...'
    & $jpackage @commonArgs --type exe --win-dir-chooser --win-menu `
        --win-menu-group 'WaterMeter' --win-shortcut --win-per-user-install
    if ($LASTEXITCODE -ne 0) {
        throw 'jpackage 生成安装版失败'
    }
    $generated = Join-Path $dist 'WaterMeter-1.0.0.exe'
    $setup = Join-Path $dist 'WaterMeter-1.0.0-setup.exe'
    if (Test-Path $generated) {
        Move-Item -LiteralPath $generated -Destination $setup -Force
    }
    Write-Host "安装版：$setup"
} else {
    Write-Warning '未找到 WiX（candle.exe / light.exe），跳过安装版 exe；绿色版已生成。'
}

Write-Host "绿色版目录：$appImage"
Write-Host "绿色版压缩包：$zip"

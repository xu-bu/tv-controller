param()

$ErrorActionPreference = 'Stop'

$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$appMsix = Join-Path $here 'TvController_1.0.0.0_x64.msix'
$certFile = Join-Path $here 'TvController.cer'
$runtimeDir = Join-Path $here 'Dependencies\x64'

function Write-Step([string]$text) {
    Write-Host "`n==> $text" -ForegroundColor Cyan
}

function Write-Ok([string]$text) {
    Write-Host "    $text" -ForegroundColor Green
}

function Assert-Admin {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $principal = New-Object Security.Principal.WindowsPrincipal($identity)
    if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
        Write-Host '需要管理员权限，正在重新启动...' -ForegroundColor Yellow
        $arg = '-NoProfile -ExecutionPolicy Bypass -File "{0}"' -f $MyInvocation.MyCommand.Path
        Start-Process -FilePath 'powershell.exe' -ArgumentList $arg -Verb RunAs
        exit
    }
}

function Test-PackageInstalled([string]$prefix) {
    $packages = Get-AppxPackage -ErrorAction SilentlyContinue
    return [bool]($packages | Where-Object { $_.Name -like "$prefix*" } | Select-Object -First 1)
}

function Install-Dependency([string]$prefix, [string]$path, [string]$label) {
    if (Test-PackageInstalled $prefix) {
        Write-Ok "$label 已安装，跳过"
        return
    }
    if (-not (Test-Path $path)) {
        Write-Host "    $label 包缺失: $path" -ForegroundColor Yellow
        return
    }
    Write-Host "    正在安装 $label ..." -ForegroundColor Yellow
    Add-AppxPackage -Path $path
    Write-Ok "$label 安装完成"
}

Assert-Admin

if (-not (Test-Path $appMsix)) {
    throw "找不到应用包: $appMsix`n请把本脚本与 msix、cer、Dependencies 目录放在同一目录后运行。"
}

Write-Step '1/5 信任签名证书'
if (Test-Path $certFile) {
    Import-Certificate -FilePath $certFile -CertStoreLocation 'Cert:\LocalMachine\TrustedPeople' | Out-Null
    Write-Ok '证书已导入「受信任的人」'
} else {
    Write-Host "    未找到 $certFile，若之前已信任过证书可继续" -ForegroundColor Yellow
}

Write-Step '2/5 检查 .NET 10 桌面运行库'
$dotnetOk = $false
try {
    $dotnetList = & dotnet --list-runtimes 2>$null
    $dotnetOk = [bool]($dotnetList | Where-Object { $_ -match 'Microsoft.WindowsDesktop.App 10\.' })
} catch {
    $dotnetOk = $false
}
if ($dotnetOk) {
    Write-Ok '.NET 10 Desktop Runtime 已安装'
} else {
    Write-Host '    未检测到 .NET 10 Desktop Runtime，正在通过 winget 安装...' -ForegroundColor Yellow
    try {
        & winget install --id Microsoft.DotNet.DesktopRuntime.10 -e --accept-source-agreements --accept-package-agreements
        Write-Ok '.NET 10 Desktop Runtime 安装完成'
    } catch {
        Write-Host '    自动安装失败，请手动安装 .NET 10 Desktop Runtime 后重试:' -ForegroundColor Red
        Write-Host '    https://dotnet.microsoft.com/download/dotnet/10.0' -ForegroundColor Red
        throw
    }
}

Write-Step '3/5 安装 VCLibs 运行库'
$vclibs = Get-ChildItem -Path (Join-Path $here 'Dependencies') -Recurse -Filter 'Microsoft.VCLibs*.appx' -ErrorAction SilentlyContinue | Select-Object -First 1
if ($vclibs) {
    Install-Dependency 'Microsoft.VCLibs.140.00' $vclibs.FullName 'VCLibs'
} else {
    Write-Ok 'VCLibs 未随包提供；Windows 11 通常已内置，安装应用时会自动校验'
}

Write-Step '4/5 安装 Windows App SDK 运行库'
Install-Dependency 'Microsoft.WindowsAppRuntime.2' (Join-Path $runtimeDir 'Microsoft.WindowsAppRuntime.2.msix') 'Windows App SDK Runtime 2.7'

Write-Step '5/5 安装电视遥控'
$installed = Get-AppxPackage -Name 'TvController.Remote' -ErrorAction SilentlyContinue
if ($installed) {
    Write-Host '    检测到旧版本，正在卸载...' -ForegroundColor Yellow
    Remove-AppxPackage -Package $installed.PackageFullName
}
Add-AppxPackage -Path $appMsix
Write-Ok '电视遥控安装完成'

Write-Host "`n完成。可从开始菜单打开「电视遥控」。" -ForegroundColor Green
Write-Host '按 Enter 退出...' -ForegroundColor Gray
Read-Host | Out-Null

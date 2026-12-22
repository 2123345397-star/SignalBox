param(
    [string]$Changelog = "常规功能优化与稳定性修复",
    [string]$SshTarget = "root@47.114.104.30",
    [string]$RemoteDir = "/opt/SignalBox",
    [string]$BaseUrl = "http://47.114.104.30/signalbox/",
    [string]$IdentityFile = "",
    [switch]$SkipBuild,
    [switch]$SkipUpload
)

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$tools = Join-Path $root '.local-tools'
$sdkDir = Join-Path $tools 'android-sdk'
$gradleHome = Join-Path $tools 'gradle-home'
$androidUserHome = Join-Path $tools 'android-user-home'
$gradleBat = Join-Path $tools 'gradle-9.3.1\bin\gradle.bat'
$appGradleFile = Join-Path $root 'app\build.gradle.kts'
$distDir = Join-Path $root 'dist'

New-Item -ItemType Directory -Force -Path $distDir | Out-Null

# Read versionCode & versionName from app/build.gradle.kts
$gradleContent = Get-Content $appGradleFile -Raw -Encoding UTF8
if ($gradleContent -notmatch 'versionCode\s*=\s*(\d+)') {
    throw "Could not parse versionCode from app/build.gradle.kts"
}
$versionCode = [int]$Matches[1]
if ($gradleContent -notmatch 'versionName\s*=\s*"([^"]+)"') {
    throw "Could not parse versionName from app/build.gradle.kts"
}
$versionName = $Matches[1]
Write-Host "==> SignalBox Release v$versionName (versionCode=$versionCode)" -ForegroundColor Cyan

if (-not $SkipBuild) {
    if (-not (Test-Path (Join-Path $root 'keystore.properties'))) {
        throw "Missing keystore.properties; cannot build signed Release APK."
    }
    $env:JAVA_HOME = 'C:\Program Files\Java\jdk-25.0.2'
    $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
    $env:ANDROID_HOME = $sdkDir
    $env:ANDROID_SDK_ROOT = $sdkDir
    $env:ANDROID_USER_HOME = $androidUserHome
    $env:GRADLE_USER_HOME = $gradleHome

    Write-Host "==> Running :core-domain:test..." -ForegroundColor Cyan
    & $gradleBat :core-domain:test
    if ($LASTEXITCODE -ne 0) { throw ":core-domain:test failed" }

    Write-Host "==> Building signed :app:assembleRelease..." -ForegroundColor Cyan
    & $gradleBat :app:assembleRelease
    if ($LASTEXITCODE -ne 0) { throw ":app:assembleRelease failed" }
    & $gradleBat --stop | Out-Null
}

$srcApk = Join-Path $root 'app\build\outputs\apk\release\app-release.apk'
if (-not (Test-Path $srcApk)) {
    throw "Release APK not found at $srcApk"
}

$apkFileName = "SignalBox-v$versionName.apk"
$dstApk = Join-Path $distDir $apkFileName
Copy-Item $srcApk $dstApk -Force

Write-Host "==> Verifying APK signature..." -ForegroundColor Cyan
$apksigner = Join-Path $sdkDir 'build-tools\36.0.0\apksigner.bat'
if (Test-Path $apksigner) {
    $env:JAVA_HOME = 'C:\Program Files\Java\jdk-25.0.2'
    & $apksigner verify $dstApk
    if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }
}

$apkInfo = Get-Item $dstApk
$sha256 = (Get-FileHash $dstApk -Algorithm SHA256).Hash.ToLowerInvariant()
$normalizedBase = if ($BaseUrl.EndsWith('/')) { $BaseUrl } else { "$BaseUrl/" }

$manifest = [ordered]@{
    versionCode   = $versionCode
    versionName   = $versionName
    apkUrl        = "$normalizedBase$apkFileName"
    sha256        = $sha256
    fileSizeBytes = $apkInfo.Length
    minAndroidSdk = 26
    changelog     = $Changelog
}
$jsonText = $manifest | ConvertTo-Json -Depth 4
$versionJsonPath = Join-Path $distDir 'version.json'
# Write UTF-8 without BOM so Nginx/Android JSON parsers see clean JSON
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllText($versionJsonPath, $jsonText, $utf8NoBom)

Write-Host "==> Generated $versionJsonPath" -ForegroundColor Green
Write-Host $jsonText

if (-not $SkipUpload) {
    $resolvedKey = $IdentityFile
    if (-not $resolvedKey -and $env:SIGNALBOX_SSH_KEY) {
        $resolvedKey = $env:SIGNALBOX_SSH_KEY
    }
    if (-not $resolvedKey) {
        $pemFiles = @(Get-ChildItem "$env:USERPROFILE\.ssh" -Filter "*.pem" -File -ErrorAction SilentlyContinue)
        if ($pemFiles.Count -eq 1) {
            $resolvedKey = $pemFiles[0].FullName
        }
    }
    $scpArgs = @()
    if ($resolvedKey) {
        if (-not (Test-Path $resolvedKey)) { throw "SSH key not found: $resolvedKey" }
        Write-Host "==> Using SSH key: $resolvedKey" -ForegroundColor Cyan
        $scpArgs += @('-i', $resolvedKey)
    }

    Write-Host "==> Uploading APK first (atomic rollout order) to ${SshTarget}:${RemoteDir}/ ..." -ForegroundColor Cyan
    & scp @scpArgs $dstApk "${SshTarget}:${RemoteDir}/$apkFileName"
    if ($LASTEXITCODE -ne 0) { throw "scp APK upload failed" }

    Write-Host "==> Uploading version.json to ${SshTarget}:${RemoteDir}/ ..." -ForegroundColor Cyan
    & scp @scpArgs $versionJsonPath "${SshTarget}:${RemoteDir}/version.json"
    if ($LASTEXITCODE -ne 0) { throw "scp version.json upload failed" }

    Write-Host "==> Published! Check: ${normalizedBase}version.json" -ForegroundColor Green
} else {
    Write-Host "==> SkipUpload specified. Local artifacts ready in $distDir" -ForegroundColor Yellow
}

# TaskTrek телефон — сборка APK (Kotlin/Compose/Room/Ktor, БЕЗ NDK).
# NDK и cargo-apk больше не используются: Rust phone crate (cdylib/NDK путь) остаётся только
# как эталон сервера/контракта, apk собирается из android-app/ обычным Gradle.
#
# Разово:
#   открыть android-app/ в Android Studio (она подхватит SDK из %LOCALAPPDATA%\Android\Sdk),
#   или: gradle wrapper (если есть gradle) -> ./gradlew.bat assembleDebug в android-app/
#
# Этот скрипт только выставляет ANDROID_HOME (SDK; НЕ ANDROID_NDK_ROOT!) и запускает wrapper.

$ErrorActionPreference = "Stop"
$sdk = Join-Path $env:LOCALAPPDATA "Android\Sdk"
if (-not (Test-Path "$sdk\platforms")) { Write-Error "В SDK нет platforms (SDK Manager -> платформы android-35)."; exit 1 }
$env:ANDROID_HOME = $sdk
Set-Location (Split-Path -Parent $MyInvocation.MyCommand.Path)
Set-Location android-app

if (Test-Path "gradlew.bat") {
    Write-Host "== gradlew assembleDebug (NDK не нужен: Kotlin+Compose+Room+Ktor, чистый байткод) =="
    .\gradlew.bat assembleDebug
    $apk = Get-ChildItem -Recurse -Filter *.apk -Path "app\build\outputs\apk" -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($apk) { Write-Host "APK: $($apk.FullName)" -ForegroundColor Green }
} else {
    Write-Host "gradlew.bat нет — открой android-app/ в Android Studio -> Build -> Build APK(s)" -ForegroundColor Yellow
    Write-Host "(Studio создаст gradlew и соберёт без NDK; SDK уже есть)" -ForegroundColor Yellow
}

@echo off
cd /d C:\project\task-trek\android-app
set APK_PATH=app\build\outputs\apk\release\app-release.apk

echo Проверка наличия файла...
if not exist "%APK_PATH%" (
    echo ОШИБКА: Файл APK не найден по пути: %APK_PATH%
    pause
    exit /b 1
)

echo Файл найден. Размер: %~z1 байт
echo Установка релизного APK на эмулятор...
adb install -r "%APK_PATH%"
pause
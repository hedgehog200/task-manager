@echo off
cd /d C:\project\task-trek\android-app
echo Запуск сборки отладочного APK...
call gradlew.bat :app:assembleDebug --no-daemon
echo.
echo Сборка завершена. Проверяем наличие файла...
if exist app\build\outputs\apk\debug\app-debug.apk (
    echo УСПЕХ: APK собран!
    echo Путь: app\build\outputs\apk\debug\app-debug.apk
) else (
    echo ОШИБКА: Файл APK не найден. Сборка завершилась с ошибками.
    echo Проверьте логи выше.
)
pause
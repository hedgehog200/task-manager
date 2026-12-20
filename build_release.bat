@echo off
cd /d C:\project\task-trek\android-app
echo Запуск сборки релизного APK...
call gradlew.bat :app:assembleRelease --no-daemon
echo.
echo Сборка завершена. Проверяем наличие файла...
if exist app\build\outputs\apk\release\app-release.apk (
    echo УСПЕХ: Релизный APK собран!
    echo Путь: app\build\outputs\apk\release\app-release.apk
) else (
    echo ОШИБКА: Файл APK не найден. Сборка завершилась с ошибками.
    echo Проверьте логи выше.
)
pause
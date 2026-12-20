@echo off
cd /d C:\project\task-trek\android-app
call gradlew.bat :app:assembleDebug --no-daemon
pause
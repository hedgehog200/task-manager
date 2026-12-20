@echo off
cd /d C:\project\task-trek\android-app
echo Генерация хранилища ключей для релиза...
keytool -genkeypair -v -keystore tasktrek-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias tasktrek -storepass Ivan20082018 -keypass Ivan20082018 -dname "CN=TaskTrek, OU=Development, O=TaskTrek, L=Moscow, C=RU"
echo Готово.
pause
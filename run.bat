@echo off
rem Starts web UI (http://localhost:8080) + CLI. Extra options are passed through, e.g. run.bat --port 9090
cd /d "%~dp0"
if not exist out\stopwatch\Main.class call build.bat || exit /b 1
java -cp out stopwatch.Main %*

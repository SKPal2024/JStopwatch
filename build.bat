@echo off
rem Compiles all sources into .\out (requires JDK 17+)
cd /d "%~dp0"
if exist out rmdir /s /q out
dir /s /b src\*.java > sources.txt
javac -encoding UTF-8 -Xlint:all -d out @sources.txt
set ERR=%ERRORLEVEL%
del sources.txt
if %ERR% neq 0 (echo Build FAILED & exit /b %ERR%)
echo Build OK. Run with: run.bat

@echo off
REM Hot Gradle container — nhanh hon docker build full. Lan dau cham (warm).
setlocal
cd /d "%~dp0"

REM Goi qua Git Bash neu co
where bash >nul 2>&1
if %ERRORLEVEL%==0 (
  bash "./build-debug-fast.sh"
  exit /b %ERRORLEVEL%
)

echo Can Git Bash de chay build-debug-fast.sh
echo Hoac: bash build-debug-fast.sh
exit /b 1

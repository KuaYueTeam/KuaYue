@echo off
chcp 65001 >nul
cd /d "%~dp0"
title KuayueFix v1.0

set "MODE=exe"
if exist "%~dp0KuayueFix.exe" goto run

set "MODE=py"
python -c "import sys" >nul 2>nul
if errorlevel 1 goto nopy
if not exist "%~dp0tools\kuayue_fix.py" goto nopy
goto run

:nopy
echo.
echo [ERROR] KuayueFix.exe not found, and no usable Python 3 on PATH.
echo   - Just run KuayueFix.exe directly, OR
echo   - Install Python 3 and tick "Add python.exe to PATH"
echo     https://www.python.org/downloads/
echo   - See README.md for Chinese instructions
echo.
pause
exit /b 1

:run
if "%~1"=="" (
  if "%MODE%"=="exe" (
    "%~dp0KuayueFix.exe" --menu
  ) else (
    python "%~dp0tools\kuayue_fix.py" --menu
  )
) else (
  if "%MODE%"=="exe" (
    "%~dp0KuayueFix.exe" %*
  ) else (
    python "%~dp0tools\kuayue_fix.py" %*
  )
)
echo.
pause

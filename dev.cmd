@echo off
setlocal DisableDelayedExpansion
where.exe py.exe >nul 2>&1
if errorlevel 1 goto python
py.exe -3 -X utf8 "%~dp0dev" %*
exit /b %errorlevel%
:python
python.exe -X utf8 "%~dp0dev" %*
exit /b %errorlevel%

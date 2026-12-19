@echo off
chcp 65001 >nul
cd /d "%~dp0"
where node >nul 2>&1 || (echo Install Node.js 22 first & pause & exit /b 1)
if not defined IMI_API_BASE_URL set /p "IMI_API_BASE_URL=Android API URL (https) : "
node scripts/handoff.mjs --init
pause

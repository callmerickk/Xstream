@echo off
cd /d "%~dp0"
node -e "process.exit(+process.versions.node.split(\".\")[0]>=20?0:1)" 2>nul
if errorlevel 1 (
  echo Install Node.js 20 or newer from nodejs.org, then run this again.
  pause
  exit /b 1
)
if not exist node_modules (
  echo Installing, one moment...
  call npm install --no-audit --no-fund
)
start "" cmd /c "timeout /t 3 /nobreak >nul & start http://127.0.0.1:4545"
node server.js

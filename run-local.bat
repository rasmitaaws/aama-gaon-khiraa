@echo off
cd /d "%~dp0"
docker info >nul 2>&1
if errorlevel 1 (
  echo Docker is not running. Open Docker Desktop, wait until it says it is running, then try again.
  pause
  exit /b 1
)
if not exist .env (
  copy .env.example .env >nul
  echo Fill in DB_PASSWORD, ADMIN_PHONE and ADMIN_PASSWORD, save the file and close Notepad.
  notepad .env
)
for %%K in (DB_PASSWORD ADMIN_PHONE ADMIN_PASSWORD) do (
  findstr /r /c:"^%%K=." .env >nul || (
    echo %%K is empty in the .env file. Fill it in and run this again.
    notepad .env
    exit /b 1
  )
)
echo Starting. The first time takes several minutes.
docker compose up -d --build
if errorlevel 1 (
  echo It did not start. The message above says why.
  pause
  exit /b 1
)
echo Open http://localhost:8080 and choose Staff sign in. If the page does not load, wait a minute and refresh.
start http://localhost:8080
pause

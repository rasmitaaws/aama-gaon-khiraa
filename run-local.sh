#!/bin/sh
# Starts the dairy system on this computer with Docker.
cd "$(dirname "$0")" || exit 1
if ! docker info >/dev/null 2>&1; then echo "Docker is not running. Open Docker Desktop and try again."; exit 1; fi
[ -f .env ] || cp .env.example .env
for key in DB_PASSWORD ADMIN_PHONE ADMIN_PASSWORD; do
  if ! grep -q "^$key=." .env; then echo "Fill in DB_PASSWORD, ADMIN_PHONE and ADMIN_PASSWORD in the .env file, then run this again."; exit 1; fi
done
echo "Starting. The first time takes several minutes."
docker compose up -d --build || exit 1
echo "Open http://localhost:8080 and choose Staff sign in. If the page does not load, wait a minute and refresh."

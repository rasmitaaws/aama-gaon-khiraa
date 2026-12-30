# Run the dairy system on your own computer

This runs the whole system, with its own database, on one computer. Use it for the first weeks of testing.

## Start it

1. Install [Docker Desktop](https://www.docker.com/products/docker-desktop/) and open it. Wait until it says it is running.
2. Get the project: on GitHub press **Code**, then **Download ZIP**, and unzip it. Or run `git clone` with the repository address.
3. **Windows:** double-click `run-local.bat`. **Mac or Linux:** run `./run-local.sh` in a terminal.
4. The first time, fill in three lines in the `.env` file and save it:

   | Line | What to write |
   | --- | --- |
   | `DB_PASSWORD` | Any long password, letters and numbers only |
   | `ADMIN_PHONE` | Your 10-digit mobile number |
   | `ADMIN_PASSWORD` | A password of 8 or more letters and numbers |

   On Mac and Linux, run the script again after saving.
5. Open http://localhost:8080, choose **Staff sign in** and use the admin number and password.

The first start downloads everything it needs and takes several minutes. Later starts are quick.

## Try each part

1. **Admin:** in **Setup**, fill in the farmer base rate and the collector commission, tick **Customers can order now** and save.
2. **Farmers:** in **Farmers**, paste two or three farmers.
3. **Collection centre:** in **Setup**, add a collection centre login. Open a private browser window and sign in with it to record milk.
4. **Customer:** customers can use only the installed app. In Chrome on the same computer, open http://localhost:8080 and press the install icon in the address bar. Open the new app and register. If you are signed in as admin, sign out first or use another Chrome profile.
5. **Wallet:** as admin, add money for that customer under **Wallets**, then subscribe in the app.

A phone cannot install the app from your computer, because phones need an HTTPS address. Test phones with the free online setup in the [README](../README.md).

## Stop, start again and reset

| To do this | Run this in the project folder |
| --- | --- |
| Stop | `docker compose down` |
| Start again | `run-local.bat` or `./run-local.sh` |
| See messages from the server | `docker compose logs app` |
| **Delete every record** and start empty | `docker compose down -v` |

## If something goes wrong

- **"Docker is not running":** open Docker Desktop and wait a minute.
- **"port is already allocated":** another program uses port 8080. In `docker-compose.yml`, change `127.0.0.1:8080:8080` to `127.0.0.1:8090:8080` and open http://localhost:8090.
- **The admin password does not work:** the `.env` password is used only once, for the first admin. To change it, run `docker compose run --rm app java -jar dairy.jar create-admin` and enter the same number.
- **"password authentication failed":** `DB_PASSWORD` was changed after the first start. Put the old one back, or delete every record as shown above.

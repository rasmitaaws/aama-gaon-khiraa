# Pilot plan for Aama Gaon Khira

30 December 2026

Milk starts around 1 March 2027. Until then, the system is tested with pretend milk and pretend money, first by the dairy team, then by a few farmers and buyers. Every page shows "Testing only", so nobody pays by mistake.

## Plan

| When | Who | What to finish |
| --- | --- | --- |
| 4–10 January | Developer | Put the system online and sign in as admin |
| 11–24 January | Dairy team | Enter milk every evening, make bills, mark deliveries |
| 25 January – 7 February | 10 farmers, 10 buyers | Use the app on their own phones |
| 8–21 February | Everyone | Seven full days in a row without a wrong total |
| 22–28 February | Dairy team | Settle prices and licences, then start with an empty database |

## Tests the dairy team does

- [ ] Add 10 farmers by pasting a list from Excel.
- [ ] Record one night's milk at the collection centre, and reject one can that is below the limit.
- [ ] Check three farmer amounts with a calculator.
- [ ] Make farmer bills and mark one paid, with a deduction.
- [ ] Check that the collector commission is right, on accepted milk only.
- [ ] Copy the delivery list and send it to the driver.
- [ ] Mark one delivery missed and see the money return to the wallet.
- [ ] Try the collection centre login and check that customers, wallets and bills are hidden.
- [ ] Make a copy of the records and restore it into another database.

## Tests buyers do

- [ ] Scan the QR code, install the app and register, on one Android phone and one iPhone.
- [ ] Subscribe, skip a day, pause for three days and unsubscribe.
- [ ] Send a pretend UPI reference and see the wallet change after the admin confirms it.
- [ ] Let the wallet run out and see the delivery go on hold.
- [ ] Check that no farmer price or commission appears anywhere.

## Tests farmers do

- [ ] Sign in with the password from the dairy.
- [ ] Compare last night's litres, fat and SNF with the slip or notebook.
- [ ] Find the last bill and say how much is still to come.

## Before real milk starts

- [ ] FSSAI licence or registration is in hand, and its number is entered in Setup.
- [ ] Paneer price is set, or paneer stays off sale.
- [ ] Tanker times for Trident Galaxy 1, 2 and 3 are entered.
- [ ] The spelling ଆମ ଗାଁ କ୍ଷୀର is checked before the tanker is painted.
- [ ] The backend moves from the free plan to a paid one, so it never sleeps.
- [ ] A new empty database is connected and the "Testing only" message is off.
- [ ] A copy of the records is made every day.
- [ ] The QR poster is printed from the final website address.

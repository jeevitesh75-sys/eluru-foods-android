# Eluru Foods Android apps (3 apps from one project)

| App | Opens | Alerts |
|---|---|---|
| Eluru Foods (customer) | elurufoods.shop | Order updates (accepted, ready, on the way, delivered) |
| Eluru Restaurant | /restaurant/login.html | **New order rings loudly until the app is opened** |
| Eluru Delivery | /delivery/login.html | **New delivery rings loudly until the app is opened** |

The website keeps working in the browser exactly as before. The apps just open the website and add push alerts and Google login on top.

## Step 1: Firebase (project food-delivery-app-97300) — one time
1. Firebase console > Project settings (gear) > Your apps > **Add app > Android**. Do this THREE times:
   - `shop.elurufoods.customer`
   - `shop.elurufoods.restaurant`
   - `shop.elurufoods.delivery`
   For each one, paste this **SHA-1** in the box (it is the fixed key in this project):
   `C0:0D:64:A7:35:DB:4E:B5:66:9A:6E:CB:E8:B0:EA:B9:DE:CA:A1:DD`
2. Authentication > Sign-in method: Google must be enabled (it already is for the website).
3. Project settings > Your apps: download **google-services.json** (after adding all three apps and the SHA-1). Put it in this project at `app/google-services.json`. It must contain all three package names.
4. Firestore > Rules: add the block from `website-update/firestore-rules-add.txt` and Publish.

## Step 2: Update the website (so alerts get sent)
Copy everything inside `website-update/` into your website repo (same folders), then push to GitHub. Vercel redeploys.
Make sure `firebase-admin` is in the website repo's package.json (in Termux: `npm install firebase-admin`). The FIREBASE_* variables you already use for emailRestaurant are reused.

## Step 3: Build the apps
Push this android folder to a new GitHub repo. Actions builds the 3 APKs and puts them in **Releases > latest**.

## Phone settings for loud alerts (restaurant and delivery)
- Tap Allow when the app asks for notifications and battery (unrestricted).
- Samsung: Settings > Apps > the app > Battery > Unrestricted. Also turn off "Put unused apps to sleep" for it.
- Do not swipe-kill / "Force stop" the app. A normal closed app is fine.
- Alarm stops when the app is opened. Safety stop after 15 minutes.

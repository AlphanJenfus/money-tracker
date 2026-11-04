# Money Tracker: setup guide (no coding needed)

Builds an Android app (APK) in the cloud using free GitHub. You need a computer with a browser
(a phone browser in "Desktop site" mode can work but is harder) and your Android phone.

## Part 1: put the files on GitHub

1. Go to https://github.com and create a free account (or sign in).
2. Click **+** (top right) > **New repository**. Name it `money-tracker`, keep it **Private**,
   click **Create repository**.
3. On the new repository page click **uploading an existing file**.
4. Unzip `MoneyTracker.zip` on your computer. Open the unzipped `MoneyTracker` folder and drag
   **everything inside it** (the `app` folder, `build.gradle.kts`, `settings.gradle.kts`,
   `gradle.properties`) into the GitHub page. Wait for the upload to finish, then click
   **Commit changes**.

   Do NOT worry about the `.github` folder here: it is hidden on many computers and often does
   not upload. You will create it by hand in the next step.

## Part 2: add the build instructions (one small file)

1. In your repository click **Add file** > **Create new file**.
2. In the name box type exactly: `.github/workflows/build.yml`
   (typing the `/` creates the folders automatically).
3. Paste the contents of the file `build.yml` from the zip (also shown in the chat message).
4. Click **Commit changes**.

## Part 3: get the APK

1. Click the **Actions** tab. A run called "Build APK" starts by itself. If it does not, click
   "Build APK" on the left, then **Run workflow**.
2. Wait 5 to 10 minutes until it shows a green tick.
3. Click the finished run, scroll to **Artifacts**, and download **MoneyTracker-APK**.
   It downloads as a zip: unzip it to get `app-debug.apk`.
   Easiest: do this step on your phone's browser, signed in to GitHub.

If the run shows a red cross, open it, copy the error text, and send it to me. I will fix it.

## Part 4: install on your phone

1. Open `app-debug.apk` from your Downloads. Android asks permission to install from this source
   (your browser or file manager): allow it.
2. If Play Protect warns about an unknown app, choose **Install anyway**. It is your own app.
3. Open **Money Tracker** and allow the **SMS** permission.
   If the permission is greyed out or refused (common on Android 13+):
   Settings > Apps > Money Tracker > ⋮ (top right) > **Allow restricted settings**, then reopen the app.

## Using the app

- It reads your past bank SMS (last 12 months) when you open it, and records every new bank
  SMS automatically, even when the app is closed.
- **Bank balance**: taken from "Avl Bal" in the SMS if present. If your TMB messages do not show
  a balance, tap the green card once and type your current balance. After that the app adjusts
  it with every transaction.
- **Tap a transaction** to change its category or delete it.
- **+ Add** records cash spending or income by hand.
- **Test SMS**: paste any bank SMS to see how the app reads it. If something is read wrongly,
  send me that SMS (hide your account number) and I will adjust the reading rules.

## Privacy

All data stays on your phone. The app has no internet permission and sends nothing anywhere.

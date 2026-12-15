# Install the Wristlink iPhone app with SideStore (no Mac)

The iPhone app is **optional**. Notifications and music controls work without it. It adds
**Find my iPhone / Find my watch**, shows the watch battery, and copies heart rate, steps and
distance into **Apple Health**.

Apple only lets you install apps it has signed. SideStore signs Wristlink with **your own free
Apple ID**. The catch: the app must be refreshed every **7 days**. SideStore can do that on the
phone itself, without a computer.

> SideStore's setup steps change from time to time. Follow the official guide at
> **https://docs.sidestore.io** for steps 1–2. This page covers what is specific to Wristlink.

## 1. One-time: install SideStore (needs a Windows PC or Linux, about 20 minutes)

Follow the official SideStore install guide. In short it:
- installs SideStore on your iPhone using your Apple ID,
- creates a "pairing file" so SideStore can sign apps on the phone later,
- installs the free VPN app SideStore uses to refresh apps on-device (named in the guide).

## 2. One-time: enable Developer Mode (iOS 16+)

**Settings › Privacy & Security › Developer Mode** → On → restart the iPhone and confirm.

## 3. Get the Wristlink .ipa

1. On the iPhone, open the repository on GitHub in Safari (signed in), then go to **Actions › iOS app**.
2. Open the latest successful run and download the **Wristlink-ios** artifact.
3. Safari saves a `.zip` to **Files › Downloads**. Tap it once to unzip and get `Wristlink.ipa`.

## 4. Install

Open **SideStore › My Apps › +**, pick `Wristlink.ipa`, and sign in with your Apple ID if asked.
When Wristlink opens, allow **Bluetooth** and **Notifications**.

## 5. Use it

1. Pair the watch first, as in the main README (iPhone **Settings › Bluetooth**).
2. Open Wristlink on the **watch**, then on the **iPhone**. The iPhone app should show
   *Connected* and the watch battery.
3. Try **Find my watch** on the iPhone, and **Find my iPhone** on the watch.

## Apple Health

1. On the **watch**, open Wristlink and tap **Sync health to iPhone**. Allow the requests, then tap
   **Allow heart rate all the time** and choose *Allow all the time*.
2. On the **iPhone**, open Wristlink and tap **Connect Apple Health**. Turn on all categories.
3. Readings arrive in batches (the watch collects them every few minutes). Open **Health › Browse
   › Heart › Heart Rate › Show All Data** and look for source *Wristlink*.

> **Not verified:** whether a *free* Apple ID allows the HealthKit permission when sideloading.
> If **Connect Apple Health** shows an error about a missing entitlement, health sync needs the
> paid developer account (TestFlight route). Everything else keeps working.

## Contacts, camera remote and album art

- **Contacts:** turn on *Sync contacts to watch* in the iPhone app and allow access. The watch
  gets a **Contacts** entry. Turning the switch off deletes the watch's copy.
- **Camera remote:** on the iPhone tap *Camera remote*. On the watch open **Camera remote**, then
  press the big button (optionally with the 3 s timer). Photos go to the iPhone's photo library.
- **Album art:** on by default (*Music › Album art on watch*). The cover appears behind
  **Now playing** and on its chip a second or two after a track starts. The iPhone sends the
  song, artist and album names to Apple's iTunes search to find it; turn the switch off if you
  don't want that.

## Keeping it working

- **Refresh at least every 7 days** in SideStore (*My Apps › Refresh All*). SideStore can also
  refresh in the background. If you miss it, the app won't open; just refresh and it comes back.
  Your settings are kept.
- Free Apple IDs can have **3 sideloaded apps** at once (SideStore counts as one).
- To update Wristlink, download the newer artifact and install it the same way.

## Limits of the iPhone side

- iOS decides when a background app runs. **Find my iPhone** works best if Wristlink was opened
  at least once since the iPhone restarted. If iOS won't let the app start its sound, you still
  get a notification with an alert sound, but that one obeys silent mode.
- If you swipe Wristlink away in the app switcher, iOS stops relaunching it in the background
  until you open it again.

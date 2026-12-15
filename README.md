# Retro Phone

A rotary-dial phone app for Android 10+ that replaces the default Phone app.

**Part 1 includes:**
- Rotary dial: put a finger in a hole, spin to the brass stop and let go
- Recents and Contacts: tap to dial, long-press to block
- Incoming-call and in-call screens (answer, decline, mute, speaker, keypad, hang up)
- Spam blocker: block list (numbers or prefixes like `+1800*`), block unknown numbers, block hidden numbers, and a log of blocked calls
- Adding-machine calculator with a paper tape

## Build without a PC (GitHub)
1. Put this folder in a GitHub repository.
2. Each push runs **Actions → Build Retro Phone**, which publishes `RetroPhone.apk` under **Releases → latest**.
3. On the phone, open `https://github.com/<you>/<repo>/releases/latest`, download `RetroPhone.apk` and tap it.

## Build on a PC
Open the folder in Android Studio, plug in the phone (USB debugging on) and press ▶ Run.

## First launch
1. Tap **Set as default** when asked (or the red "Set" banner).
2. Allow calls, contacts, call history and notifications.
3. On the **Spam** tab, tap **Use as spam blocker**.

To go back to the normal Phone app: Settings → Apps → Default apps → Phone app.

Every build is signed with the same key (`app/debug.keystore`), so new builds install as updates.

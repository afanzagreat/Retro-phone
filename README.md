# Retro Phone

A cherry-red 1950s rotary phone for Android 10+ that replaces the default Phone app.

- **Dial:** photoreal chrome finger wheel on a red bakelite face. Spin a hole to the stop and let go; the number appears on an engraved brass plate. Swipe up to call.
- **Sounds:** dial tone, a click per pulse as the dial winds back, and a mechanical bell for incoming calls (all synthesised in `art/sounds.py`).
- **Incoming call:** lift the handset off the cradle to answer.
- **On a call:** steel control panel with a glowing window, toggle switches (mute, speaker, keys) and a big red hang-up button. Keys gives you a mini rotary dial or push buttons for phone menus.
- **Cards:** contacts as a rolodex. **Log:** typewritten call register.
- **Settings (brass gear):** default app, spam blocker (block list, unknown and hidden numbers, blocked-call log), sounds.

The art is rendered from height maps by the scripts in `art/` (`dial.py`, `assets.py`, `sounds.py`).
Fonts: Limelight and Special Elite (SIL Open Font License).

Each push builds `RetroPhone.apk` under **Releases → latest**.
To go back to the normal Phone app: Settings → Apps → Default apps → Phone app.

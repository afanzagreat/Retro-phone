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

# Retro Calc

A separate app in `calc/`: a mid-70s pocket calculator with a brushed-silver body, soft black rubber keys and a red bubble-LED display.

- **Paper tape** prints out of the top. Tap any printed line to change it and everything after it recalculates. Drag the tape up (or press TEAR) to tear it off: it's saved under **TAPES** and you can share it.
- **SIMPLE / FULL** switch. Full mode adds **VAT+ / VAT−** (15%, SAR), **−%** discounts that chain and print what you saved, **+%** tips, and **SPLIT** between people.

# Retro Clock

A separate app in `clock/`: nixie tubes in a black steel instrument case, switched with a chicken-head selector knob.

- **Clock:** glowing nixie hours and minutes, small tubes for seconds, a blinking neon colon.
- **Alarms:** set the time by dragging the tubes, pick days with jewel lamps, and choose a sound per alarm (twin bell, a soft chime that gets louder, or your own song).
- **Waking up:** no snooze. The alarm volume is held at maximum and the volume buttons do nothing. It stops only when you solve a random hard puzzle: three sums, an 8-lamp memory pattern, the 8-tile slide puzzle, or an 8-digit code on the rotary dial.
- **Timer** as a black steel hourglass: glowing sand drains over the time you set, leans when you tilt the phone; turn the phone over to restart. **Stopwatch** on the nixie tubes, with laps.

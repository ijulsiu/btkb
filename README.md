# BTKB

Turns an Android phone into a Bluetooth keyboard for a ROG Ally X, or any other PC. The phone shows up as a standard Bluetooth keyboard, so the PC needs no extra software.

## Requirements

- Android 9 or newer, on a phone whose maker left Bluetooth keyboard (HID device) mode enabled. The app says so if yours did not.
- A US keyboard layout in Windows. Keyboards send key positions, so other layouts type different symbols than the labels show.

## Pair

1. If the phone is already in the Ally's Bluetooth device list, remove it there. Windows only finds the keyboard while pairing.
2. Open BTKB, allow the Bluetooth permission, tap **Pair**, then **Make phone visible**.
3. On the Ally: Settings > Bluetooth & devices > Add device > Bluetooth, then pick the phone.
4. Accept the code on both screens. Keep BTKB open while pairing.

After that, BTKB reconnects to the last PC when you open it. **Connect** lists the other paired devices. The app must stay on screen: Android turns keyboard mode off in the background.

## Keys

- Hold keys with several fingers, like a real keyboard. Up to 6 keys plus modifiers.
- **Sticky keys** on: a quick tap on Ctrl, Shift, Alt or AltGr applies to the next key. Tap again to cancel. Turn it off for games.
- **Win** opens Start on a tap. Hold it for shortcuts such as Win+D.
- **Fn** switches the arrows to Home, End, PgUp and PgDn, Del to Ins, and PrtSc to Menu. Tap again to switch back.

## Build

Needs JDK 17 or newer and the Android SDK (platform 36).

```
./gradlew testDebugUnitTest assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

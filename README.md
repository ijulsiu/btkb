# BTKB

Turns an Android phone into a keyboard for a ROG Ally X, or any other Windows PC. It connects over Bluetooth or Wi-Fi. The **Use Wi-Fi** / **Use Bluetooth** button switches between them.

| | Bluetooth | Wi-Fi |
|---|---|---|
| Needed on the PC | Nothing | `btkb-receiver.exe`, open while you type |
| Lock screen and admin prompts | Yes | No |
| Phone support | Only if the maker left Bluetooth keyboard (HID device) mode on | Any phone with Android 9 or newer |

Use a US keyboard layout in Windows. The app sends key positions, so other layouts type different symbols than the labels show.

## Pair over Bluetooth

1. If the phone is already in the Ally's Bluetooth device list, remove it there. Windows only finds the keyboard while pairing.
2. Open BTKB, allow the Bluetooth permission, tap **Pair**, then **Make phone visible**.
3. On the Ally: Settings > Bluetooth & devices > Add device > Bluetooth, then pick the phone.
4. Accept the code on both screens. Keep BTKB open while pairing.

After that, BTKB reconnects to the last PC when you open it. The app must stay on screen: Android turns keyboard mode off in the background.

## Pair over Wi-Fi

1. Put the phone and the Ally on the same network.
2. Open `btkb-receiver.exe` on the Ally. If Windows Firewall asks, allow it for the network type you use. The window shows a code and an address.
3. In BTKB, tap **Use Wi-Fi**, then **Pair**. Enter the code. The address fills in by itself when the phone finds the PC.

The phone remembers the code. Anyone who has it can type on the PC while the receiver is open. To get a new code, close the receiver, delete `%AppData%\btkb\code.txt` and open it again.

Key presses are encrypted with AES-256-GCM. Windows does not let the receiver type into programs that run as administrator, unless you run the receiver as administrator too. Some game anti-cheat systems ignore or object to software key presses; use Bluetooth for those games.

## Keys

- Hold keys with several fingers, like a real keyboard. Up to 6 keys plus modifiers.
- **Sticky keys** on: a quick tap on Ctrl, Shift, Alt or AltGr applies to the next key. Tap again to cancel. Turn it off for games.
- **Win** opens Start on a tap. Hold it for shortcuts such as Win+D.
- **Fn** switches the arrows to Home, End, PgUp and PgDn, Del to Ins, and PrtSc to Menu. Tap again to switch back.

## Build

The app needs JDK 17 or newer and the Android SDK (platform 36). The receiver needs Go 1.24 or newer.

```
./gradlew testDebugUnitTest assembleDebug
cd receiver
go test ./...
GOOS=windows GOARCH=amd64 go build -o ../dist/btkb-receiver.exe .
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

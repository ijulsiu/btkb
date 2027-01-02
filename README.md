# BTKB

Turns an Android phone into a keyboard and touchpad for a ROG Ally X, or any other Windows PC. It connects over Wi-Fi or Bluetooth. Switch between them under **More**.

| | Wi-Fi | Bluetooth |
|---|---|---|
| Needed on the PC | `btkb-receiver`, running in the tray | Nothing |
| Lock screen and admin prompts | No | Yes |
| Accents and emoji in the Text tab | Yes | No, plain English characters only |
| Phone support | Any phone with Android 9 or newer | Only if the maker left Bluetooth keyboard (HID device) mode on |

Download `btkb-<version>.apk` and `btkb-receiver-<version>.zip` from the [newest release](https://github.com/ijulsiu/btkb/releases/latest). Use the same version of both.

Use a US keyboard layout in Windows. The app sends key positions, so other layouts type different symbols than the labels show.

## Pair over Wi-Fi

1. Put the phone and the Ally on the same network. The phone's own hotspot works too. Windows usually treats a hotspot as a public network, so allow the receiver in the firewall for public networks.
2. On the Ally, extract the `.exe` to a folder where it can stay, and open it. If Windows Firewall asks, allow it for the network type you use. It shows a QR code, and then asks whether to start with Windows.
3. Open BTKB. It looks for PCs by itself and opens pairing when it finds one. If nothing happens, tap **Pair**. Tap **Scan QR code** and point the camera at the code on the Ally. Or type the address and code shown beside it. In Bluetooth mode, choose **More > Use Wi-Fi** first.

The receiver then stays in the tray, next to the clock. Click its icon and choose **Show code** to see the code again. There you can also make a new code, turn starting with Windows on or off, or exit. If you move the file later, turn **Start with Windows** off and on again.

The phone remembers the code and reconnects by itself while the app is on screen. Anyone who has the code can type on the PC while the receiver runs, so keep it private. **New code** locks out every phone that used the old one.

Everything sent is encrypted with AES-256-GCM. Windows does not let the receiver control programs that run as administrator, unless the receiver runs as administrator too. Some game anti-cheat systems ignore or object to software key presses. Use Bluetooth for those games.

## Pair over Bluetooth

1. In BTKB, choose **More > Use Bluetooth**. If the phone is already in the Ally's Bluetooth device list, remove it there. Windows only finds the keyboard while pairing.
2. Open BTKB, allow the Bluetooth permission, tap **Pair**, then **Make phone visible**.
3. On the Ally: Settings > Bluetooth & devices > Add device > Bluetooth, then pick the phone.
4. Accept the code on both screens. Keep BTKB open while pairing.

If the phone was paired with version 1.0, remove it on the Ally and pair again. Windows only learns about the touchpad and media keys while pairing.

After that, BTKB reconnects to the last PC when you open it. The app must stay on screen: Android turns keyboard mode off in the background.

## Tabs

**Keys** is a full keyboard.

- Hold keys with several fingers, like a real keyboard. Up to 6 keys plus modifiers.
- **Sticky keys** on: a quick tap on Ctrl, Shift, Alt or AltGr applies to the next key. Tap again to cancel.
- **Win** opens Start on a tap. Hold it for shortcuts such as Win+E.
- **Fn** switches the arrows to Home, End, PgUp and PgDn, Del to Ins, and PrtSc to Menu. Tap again to switch back.

**Touchpad** moves the pointer.

- Tap to click. Tap and then drag to hold the left button. Tap with two fingers to right-click, with three to middle-click.
- Drag with two fingers to scroll.

**Text** uses the phone's own keyboard, with swipe typing, autocorrect, dictation and paste. Nothing reaches the PC until you tap **Send**.

**Game** has big W, A, S, D, Space, Shift and Ctrl keys and eight keys you choose under **More > Change game keys**. Keys never stick, and a thumb can slide from one key to the next.

**D-pad** is for games that turn the camera with right-click. The left pad walks with W, A, S and D, in eight directions. The right pad holds right-click while you touch it and keeps turning the camera towards your thumb, faster the further out you push. Set the speed under **More > Camera speed**.

Games with controls on the screen can be played by touch instead. Under **More**, over Wi-Fi only:

- **Move pad**: touches the PC's screen and drags toward your thumb. Drag the ring onto the game's joystick.
- **Camera pad**: *Swipe on screen* slides a finger again and again for as long as you hold, for games that turn the camera that way. *Joystick on screen* works like the move pad. **Camera speed** applies to swipes too.
- **Buttons and volume keys**: choose a button, then tap its place in the picture. Buttons without a place press their key. The phone's volume keys are two more buttons, which you can feel without looking. They touch their places while the D-pad tab is open. Without a place they change the volume.

While you place something, the PC shows a ring at that spot on its main screen. **Tap on PC** is more exact: the PC's screen dims, and the next tap on it sets the place. The game does not get that tap. Games in exclusive fullscreen may hide both; use borderless or windowed mode then.

Each game can have its own places, macro and camera speed. The button between the pads shows the game in use. Tap it to switch, or to add, rename or delete one.

**More > Macro** lines up buttons that the PC then presses by itself. Tap the buttons in order and type the wait after each. **New group** starts a group of steps that repeats by itself, for example button 3 five times, then a walk, then button 3 again. Tap a group's name to add steps to it. **Repeat all** says how often the groups play in a row. **Move** holds the move pad in one of eight directions for as long as you type. It moves the game's joystick if the move pad touches the screen, and presses W, A, S and D otherwise. **Start macro** appears between the pads. The receiver plays the macro, so it goes on when you close the app or lose the connection. To stop it, tap **Stop macro** on the phone, or right-click the tray icon on the PC and choose **Stop macro**. Choosing a place on the PC, a new code and exiting the receiver stop it too. Many online games forbid macros and ban accounts for them, so check the rules of yours first.

Over Wi-Fi, the delay next to the PC's name is how long the PC takes to answer, there and back. A range such as "6 to 140 ms" means that some answers in the last ten seconds were late.

While a phone is connected or a macro runs, the receiver closes the Windows touch keyboard as soon as it opens, so that it does not cover the game. It changes no Windows setting, and the keyboard works as usual once the phone disconnects.

To save battery, the phone's screen dims after ten seconds on **Game** and **D-pad** while connected. Playing keeps it dim. Touch the bar at the top or a button between the pads to brighten it. Turn this off under **More > Dim screen while playing**. While connected over Wi-Fi, the app also asks Android to keep the phone's Wi-Fi awake, so that presses arrive with less delay. That uses some more battery.

The row above Keys and Touchpad has shortcuts such as Alt+Tab, Copy and volume. Hide it under **More**.

## Updates

The app asks GitHub once a day whether there is a newer release, and when you tap **More > Check for updates**. It sends nothing about you or your PCs. Android asks before it installs, and refuses an update that is not signed with the same key. The receiver does the same: it asks GitHub once a day, and when you choose **Check for updates** in its tray menu. It shows a notification when there is a newer release and installs it only after you agree. It refuses a download that is not signed with the app's key. After its first update the file is called `btkb-receiver.exe`, without the version, so that Windows Firewall asks about it only once more. The tray menu shows the version.

Receivers before 1.5 cannot update themselves: exit the old one from the tray, delete its file and open the new one. If BTKB starts with Windows, it uses the file you opened last.

## Build

The app needs JDK 17 or newer and the Android SDK (platform 36). The receiver needs Go 1.24 or newer.

```
./gradlew testDebugUnitTest assembleDebug
cd receiver
go test ./...
GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build -trimpath -ldflags "-s -w -H windowsgui" -o ../dist/btkb-receiver.exe .
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Release

Raise `versionCode` and `versionName` in `app/build.gradle.kts` and push to `main`. GitHub Actions tests and builds that version, then publishes it with the app and the receiver. Phones are offered it as an update. A push without a new version releases nothing.

This needs the repository secret `BTKB_KEYSTORE`, which is the signing key in base64. Without that same key, installed apps cannot be updated. Never commit the key. To publish a release by hand, name the app `btkb-<version>.apk` and the receiver `btkb-receiver-<version>.exe`, and add the signature that `receiver/sign.sh` makes: both look for those names.

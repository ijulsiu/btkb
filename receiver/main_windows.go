// btkb-receiver lets the BTKB phone app type on this PC over Wi-Fi. It lives in the tray.
package main

import (
	_ "embed"
	"os"
	"runtime"
	"slices"
	"strings"
	"syscall"
	"unsafe"
)

//go:embed icon.ico
var iconFile []byte

const (
	wmDestroy     = 0x0002
	wmCommand     = 0x0111
	wmTimer       = 0x0113
	wmNull        = 0x0000
	wmLeftUp      = 0x0202
	wmRightUp     = 0x0205
	wmTray        = 0x8001 // WM_APP + 1
	wmTask        = 0x8004 // WM_APP + 4
	balloonClick  = 0x0405 // NIN_BALLOONUSERCLICK
	refreshMillis = 250

	nimAdd    = 0
	nimModify = 1
	nimDelete = 2
	nifFlags  = 1 | 2 | 4 // message, icon, tip
	nifInfo   = 0x10      // balloon
	infoIcon  = 1

	menuCode = iota + 100
	menuAutostart
	menuNewCode
	menuUpdates
	menuExit
	menuMacro

	mfChecked   = 0x0008
	mfSeparator = 0x0800

	boxYesNo   = 0x0004
	boxError   = 0x0010
	boxFront   = 0x10000
	answerYes  = 6
	vkCapital  = 0x14
	vkNumLock  = 0x90
	returnCmd  = 0x0100
	rightAlign = 0x0008
	showNormal = 1
)

type ui struct {
	app      *app
	injector *windowsInjector
	hwnd     uintptr
	icon     notifyIconData
	// taskbarCreated is broadcast when Explorer restarts and has lost every tray icon.
	taskbarCreated uint32
	boxOpen        bool
	codes          codeWindow

	tasks    chan func() // for the window thread, see later
	updater  *updater
	offered  *release // what the last balloon was about
	updating bool
}

func main() {
	// Windows ties a window to the thread that made it.
	runtime.LockOSThread()
	updated := removeReplaced(os.Args)
	u := &ui{injector: &windowsInjector{}, tasks: make(chan func(), 8), updater: newUpdater()}
	var err error
	if u.app, err = startApp(u.injector); err != nil {
		u.box(err.Error(), boxError)
		os.Exit(1)
	}
	u.createWindow()
	if autostartEnabled() {
		setAutostart(true) // the file may have moved since
	}
	go u.checkDaily()
	go keepKeyboardAway(func() bool { return u.app.server.connected() || u.app.server.typist.macroRunning() })
	if updated {
		u.balloon("BTKB " + version + " is installed.")
	} else if !slices.Contains(os.Args, quietFlag) {
		u.welcome()
	}
	var m message
	for {
		r, _, _ := procGetMessage.Call(uintptr(unsafe.Pointer(&m)), 0, 0, 0)
		if int32(r) <= 0 {
			return
		}
		procTranslateMessage.Call(uintptr(unsafe.Pointer(&m)))
		procDispatchMessage.Call(uintptr(unsafe.Pointer(&m)))
	}
}

func (u *ui) welcome() {
	u.showCode("BTKB keeps running in the tray, next to the clock. Click its icon for options.")
	exe, _ := os.Executable()
	unpacked := !strings.HasPrefix(strings.ToLower(exe), strings.ToLower(os.TempDir()))
	if unpacked && !autostartEnabled() && u.app.once("autostart-asked") && u.box("Start BTKB with Windows, so your phone can connect at any time?", boxYesNo) == answerYes {
		u.enableAutostart(true)
	}
}

func (u *ui) createWindow() {
	instance, _, _ := procGetModuleHandle.Call(0)
	name, _ := syscall.UTF16PtrFromString("btkb-receiver")
	class := windowClass{wndProc: syscall.NewCallback(u.windowProc), instance: instance, className: name}
	class.size = uint32(unsafe.Sizeof(class))
	procRegisterClass.Call(uintptr(unsafe.Pointer(&class)))
	created, _, _ := procRegisterWindowMessage.Call(utf16Ptr("TaskbarCreated"))
	u.taskbarCreated = uint32(created)
	u.hwnd, _, _ = procCreateWindow.Call(0, uintptr(unsafe.Pointer(name)), utf16Ptr("BTKB"), 0, 0, 0, 0, 0, 0, 0, instance, 0)

	image := iconFile[22:] // after the ICO header and its single directory entry
	u.icon = notifyIconData{hwnd: u.hwnd, id: 1, flags: nifFlags, callbackMessage: wmTray}
	u.icon.size = uint32(unsafe.Sizeof(u.icon))
	u.icon.icon, _, _ = procCreateIcon.Call(uintptr(unsafe.Pointer(&image[0])), uintptr(len(image)), 1, 0x00030000, 0, 0, 0)
	u.setTip()
	u.notify(nimAdd)
	procSetTimer.Call(u.hwnd, 1, refreshMillis, 0)
}

func (u *ui) notify(action uintptr) {
	procNotifyIcon.Call(action, uintptr(unsafe.Pointer(&u.icon)))
}

// setTip reports whether the text changed.
func (u *ui) setTip() bool {
	text := "BTKB: waiting for your phone"
	if u.app.server.connected() {
		text = "BTKB: phone connected"
	}
	if u.app.server.typist.macroRunning() {
		text = "BTKB: macro running"
	}
	var tip [128]uint16
	encoded, _ := syscall.UTF16FromString(text)
	copy(tip[:], encoded)
	changed := tip != u.icon.tip
	u.icon.tip = tip
	return changed
}

func (u *ui) refresh() {
	var leds uint32
	if toggled(vkNumLock) {
		leds |= 1
	}
	if toggled(vkCapital) {
		leds |= 2
	}
	u.injector.leds.Store(leds)
	if u.setTip() {
		u.notify(nimModify)
	}
}

func toggled(vk uintptr) bool {
	state, _, _ := procGetKeyState.Call(vk)
	return state&1 != 0
}

func (u *ui) windowProc(hwnd uintptr, msg uint32, wparam, lparam uintptr) uintptr {
	switch msg {
	case wmTimer:
		u.refresh()
	case wmTray:
		if event := uint32(lparam) & 0xFFFF; event == wmLeftUp || event == wmRightUp {
			u.showMenu()
		} else if event == balloonClick && u.offered != nil {
			u.offer(u.offered)
		}
	case wmTask:
		(<-u.tasks)()
	case wmCommand:
		u.command(wparam & 0xFFFF)
	case wmDestroy:
		procPostQuitMessage.Call(0)
	case u.taskbarCreated:
		u.notify(nimAdd)
	default:
		r, _, _ := procDefWindowProc.Call(hwnd, uintptr(msg), wparam, lparam)
		return r
	}
	return 0
}

func (u *ui) showMenu() {
	if u.boxOpen {
		return
	}
	menu, _, _ := procCreatePopupMenu.Call()
	defer procDestroyMenu.Call(menu)
	add := func(flags, id uintptr, text string) { procAppendMenu.Call(menu, flags, id, utf16Ptr(text)) }
	if u.app.server.typist.macroRunning() {
		add(0, menuMacro, "Stop macro")
		add(mfSeparator, 0, "")
	}
	add(0, menuCode, "Show code")
	check := uintptr(0)
	if autostartEnabled() {
		check = mfChecked
	}
	add(check, menuAutostart, "Start with Windows")
	add(0, menuNewCode, "New code")
	add(0, menuUpdates, "Check for updates ("+version+")")
	add(mfSeparator, 0, "")
	add(0, menuExit, "Exit")

	var p point
	procGetCursorPos.Call(uintptr(unsafe.Pointer(&p)))
	// Without these two calls the menu stays open when you click elsewhere.
	procSetForegroundWindow.Call(u.hwnd)
	id, _, _ := procTrackPopupMenu.Call(menu, returnCmd|rightAlign, uintptr(p.x), uintptr(p.y), 0, u.hwnd, 0)
	procPostMessage.Call(u.hwnd, wmNull, 0, 0)
	if id != 0 {
		u.command(id)
	}
}

func (u *ui) command(id uintptr) {
	switch id {
	case menuCode:
		u.showCode("")
	case menuAutostart:
		u.enableAutostart(!autostartEnabled())
	case menuNewCode:
		if u.box("Create a new code? Paired phones are disconnected and must pair again.", boxYesNo) != answerYes {
			return
		}
		if err := u.app.replaceCode(); err != nil {
			u.box(err.Error(), boxError)
			return
		}
		u.showCode("")
	case menuUpdates:
		u.checkNow()
	case menuMacro:
		u.app.server.typist.StopMacro()
	case menuExit:
		u.exit()
	}
}

func (u *ui) exit() {
	u.app.server.typist.StopMacro()
	u.notify(nimDelete)
	procPostQuitMessage.Call(0)
}

func (u *ui) enableAutostart(on bool) {
	if err := setAutostart(on); err != nil {
		u.box("Windows did not allow the change: "+err.Error(), boxError)
	}
}

func (u *ui) box(text string, style uintptr) uintptr {
	u.boxOpen = true
	defer func() { u.boxOpen = false }()
	r, _, _ := procMessageBox.Call(0, utf16Ptr(text), utf16Ptr("BTKB"), style|boxFront)
	return r
}

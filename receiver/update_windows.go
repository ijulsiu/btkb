package main

import (
	"os"
	"syscall"
	"time"
	"unsafe"
)

// later runs f on the window thread, the only one that may touch the ui.
func (u *ui) later(f func()) {
	u.tasks <- f
	procPostMessage.Call(u.hwnd, wmTask, 0, 0)
}

// checkDaily never opens a window by itself, because a game may be running.
func (u *ui) checkDaily() {
	time.Sleep(time.Minute) // right after Windows starts there is often no network yet
	announced := ""
	for ; ; time.Sleep(24 * time.Hour) {
		found, err := u.updater.latest(version)
		for err != nil {
			time.Sleep(time.Hour)
			found, err = u.updater.latest(version)
		}
		if found == nil || found.version == announced {
			continue
		}
		announced = found.version
		u.later(func() {
			u.offered = found
			u.balloon("BTKB " + found.version + " is available. Click here to install it.")
		})
	}
}

func (u *ui) checkNow() {
	if u.updating {
		return
	}
	u.updating = true
	go func() {
		found, err := u.updater.latest(version)
		u.later(func() {
			u.updating = false
			switch {
			case err != nil:
				u.box("Could not check for updates. Is this PC online?\n\n"+err.Error(), boxError)
			case found == nil:
				u.box("BTKB "+version+" is the newest version.", 0)
			default:
				u.offer(found)
			}
		})
	}()
}

func (u *ui) offer(r *release) {
	if u.updating || u.boxOpen || u.box("Install BTKB "+r.version+" now? Your phone reconnects by itself afterwards.", boxYesNo) != answerYes {
		return
	}
	u.updating = true
	go func() {
		program, err := u.updater.download(r)
		u.later(func() {
			u.updating = false
			if err == nil {
				err = u.install(program)
			}
			if err != nil && u.box("The update failed. Open the download page instead?\n\n"+err.Error(), boxYesNo) == answerYes {
				procShellExecute.Call(0, utf16Ptr("open"), utf16Ptr(downloadPage), 0, 0, showNormal)
			}
		})
	}()
}

// install ends this program once the new one is started.
func (u *ui) install(program []byte) error {
	exe, err := os.Executable()
	if err != nil {
		return err
	}
	if err := replaceProgram(exe, version, program); err != nil {
		return err
	}
	u.exit()
	return nil
}

// balloon shows a Windows notification.
func (u *ui) balloon(text string) {
	icon := u.icon
	icon.flags |= nifInfo
	icon.infoFlags = infoIcon
	copyText(icon.info[:], text)
	copyText(icon.infoTitle[:], "BTKB")
	procNotifyIcon.Call(nimModify, uintptr(unsafe.Pointer(&icon)))
}

func copyText(to []uint16, text string) {
	encoded, _ := syscall.UTF16FromString(text)
	copy(to[:len(to)-1], encoded)
}

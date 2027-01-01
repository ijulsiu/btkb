package main

import (
	"fmt"
	"os"
	"syscall"
	"unsafe"
)

const (
	currentUser  = 0x80000001
	runKey       = `Software\Microsoft\Windows\CurrentVersion\Run`
	runValue     = "BTKB"
	regString    = 1
	allowString  = 2
	quietFlag    = "-quiet"
	errorSuccess = 0
)

func autostartEnabled() bool {
	r, _, _ := procRegGetValue.Call(currentUser, utf16Ptr(runKey), utf16Ptr(runValue), allowString, 0, 0, 0)
	return r == errorSuccess
}

// setAutostart starts this exact file with Windows, for the current user only.
func setAutostart(on bool) error {
	if !on {
		procRegDeleteKeyValue.Call(currentUser, utf16Ptr(runKey), utf16Ptr(runValue))
		return nil
	}
	exe, err := os.Executable()
	if err != nil {
		return err
	}
	command, err := syscall.UTF16FromString(fmt.Sprintf(`"%s" %s`, exe, quietFlag))
	if err != nil {
		return err
	}
	r, _, _ := procRegSetKeyValue.Call(currentUser, utf16Ptr(runKey), utf16Ptr(runValue), regString,
		uintptr(unsafe.Pointer(&command[0])), uintptr(2*len(command)))
	if r != errorSuccess {
		return syscall.Errno(r)
	}
	return nil
}

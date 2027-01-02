package main

import (
	"fmt"
	"os"
	"os/exec"
	"runtime"
	"syscall"
	"testing"
	"time"
	"unsafe"
)

func guid(a uint32, b, c uint16, d [8]byte) syscall.GUID {
	return syscall.GUID{Data1: a, Data2: b, Data3: c, Data4: d}
}

func TestProbeTouchKeyboard(t *testing.T) {
	if os.Getenv("BTKB_PROBE") == "" {
		t.Skip()
	}
	ready := make(chan uintptr)
	go func() {
		runtime.LockOSThread()
		h, _, _ := procCreateWindow.Call(8, utf16Ptr("EDIT"), utf16Ptr("type here"), 0x90CF0004, 50, 50, 600, 300, 0, 0, 0, 0)
		ready <- h
		var m message
		for {
			if r, _, _ := procGetMessage.Call(uintptr(unsafe.Pointer(&m)), 0, 0, 0); int32(r) <= 0 {
				return
			}
			procTranslateMessage.Call(uintptr(unsafe.Pointer(&m)))
			procDispatchMessage.Call(uintptr(unsafe.Pointer(&m)))
		}
	}()
	<-ready
	runtime.LockOSThread()
	ole := syscall.NewLazyDLL("ole32.dll")
	ole.NewProc("CoInitializeEx").Call(0, 2)
	clsid := guid(0xD5120AA3, 0x46BA, 0x44C5, [8]byte{0x82, 0x2D, 0xCA, 0x80, 0x92, 0xC1, 0xFC, 0x72})
	iid := guid(0x5752238B, 0x24F0, 0x495A, [8]byte{0x82, 0xF1, 0x2F, 0xD5, 0x93, 0x05, 0x67, 0x96})
	var pane **[7]uintptr
	hr, _, _ := ole.NewProc("CoCreateInstance").Call(uintptr(unsafe.Pointer(&clsid)), 0, 1, uintptr(unsafe.Pointer(&iid)), uintptr(unsafe.Pointer(&pane)))
	t.Logf("input pane %x", hr)
	where := func() string {
		if hr != 0 {
			return "?"
		}
		var r [4]int32
		h, _, _ := syscall.SyscallN((**pane)[6], uintptr(unsafe.Pointer(pane)), uintptr(unsafe.Pointer(&r)))
		return fmt.Sprintf("%x %v", h, r)
	}
	ty := newTypist(&windowsInjector{})
	w, _, _ := procGetSystemMetrics.Call(0)
	h, _, _ := procGetSystemMetrics.Call(1)
	tap := func(x, y float64) {
		p := touchPoint{x: x / float64(w), y: y / float64(h)}
		ty.hand.press(1, p)
		time.Sleep(80 * time.Millisecond)
		ty.hand.lift(1)
	}
	run := func(args ...string) {
		out, err := exec.Command(args[0], args[1:]...).CombinedOutput()
		t.Logf("%v: %s %v", args[1:], out, err)
	}
	key := `HKCU\Software\Microsoft\TabletTip\1.7`
	run("reg", "query", key)
	run("cmd", "/c", "ver")
	run("tasklist", "/fi", "imagename eq TextInputHost.exe")
	run("cmd", "/c", `dir "C:\Program Files\Common Files\microsoft shared\ink\TabTip.exe"`)
	t.Log("screen", w, h)
	for i, v := range []string{"none", "2", "1", "0", "2", "0", "2"} {
		if v != "none" {
			run("reg", "add", key, "/v", "TouchKeyboardTapInvoke", "/t", "REG_DWORD", "/d", v, "/f")
		}
		tap(900, 500)
		time.Sleep(1500 * time.Millisecond)
		before := where()
		tap(200, 200)
		time.Sleep(4 * time.Second)
		t.Logf("VALUE %s: before %s, after the tap %s", v, before, where())
		exec.Command("powershell", "-c", fmt.Sprintf(`Add-Type -A System.Windows.Forms,System.Drawing;$b=New-Object Drawing.Bitmap %d,%d;[Drawing.Graphics]::FromImage($b).CopyFromScreen(0,0,0,0,$b.Size);$b.Save("$env:GITHUB_WORKSPACE\shot%d-%s.png")`, w, h, i, v)).Run()
	}
}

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
		procCreateWindow.Call(8, utf16Ptr("BUTTON"), utf16Ptr("elsewhere"), 0x90000000, 700, 50, 300, 300, 0, 0, 0, 0)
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
	shot := func(name string) {
		out, _ := exec.Command("powershell", "-c", fmt.Sprintf(`Add-Type -A System.Windows.Forms,System.Drawing;$b=New-Object Drawing.Bitmap %d,%d;[Drawing.Graphics]::FromImage($b).CopyFromScreen(0,0,0,0,$b.Size);$c=New-Object Drawing.Bitmap $b,640,480;$m=New-Object IO.MemoryStream;$c.Save($m,[Drawing.Imaging.ImageFormat]::Jpeg);[Convert]::ToBase64String($m.ToArray())`, w, h)).Output()
		fmt.Printf("\nSHOT %s %s\n", name, out)
	}
	tip := `C:\Program Files\Common Files\microsoft shared\ink\TabTip.exe`
	run("powershell", "-c", `Get-Process | Where-Object MainWindowTitle | Format-Table Name,Id,MainWindowTitle; Stop-Process -Force -ErrorAction SilentlyContinue -Name WWAHost,CloudExperienceHostBroker,UserOOBEBroker,WebExperienceHostApp,WebExperienceHost,msoobe,FirstLogonAnim; Start-Sleep 3; Get-Process | Where-Object {$_.SessionId -eq 2} | ForEach-Object Name | Sort-Object -Unique | Join-String -Separator ' '; (Get-Process | Where-Object {$_.SessionId -eq 2}).Name -join ' '`)
	_, err := os.Stat(tip)
	t.Log("TabTip", err)
	run("powershell", "-c", `Get-Service TabletInputService,TextInputManagementService -ErrorAction SilentlyContinue | Format-Table Name,Status; Get-Process explorer,ctfmon,TabTip,TextInputHost,ShellExperienceHost,StartMenuExperienceHost -ErrorAction SilentlyContinue | Format-Table Name,Id,SessionId; (Get-Process -Id $PID).SessionId; query user`)
	shot("start")
	clsidTip := guid(0x4CE576FA, 0x83DC, 0x4F88, [8]byte{0x95, 0x1C, 0x9D, 0x07, 0x82, 0xB4, 0xE3, 0x76})
	iidTip := guid(0x37C994E7, 0x432B, 0x4834, [8]byte{0xA2, 0xF7, 0xDC, 0xE1, 0xF1, 0x3B, 0x83, 0x4B})
	toggle := func() {
		var inv **[4]uintptr
		r, _, _ := ole.NewProc("CoCreateInstance").Call(uintptr(unsafe.Pointer(&clsidTip)), 0, 5, uintptr(unsafe.Pointer(&iidTip)), uintptr(unsafe.Pointer(&inv)))
		var r2 uintptr = 1
		if r == 0 {
			desk, _, _ := syscall.NewLazyDLL("user32.dll").NewProc("GetDesktopWindow").Call()
			r2, _, _ = syscall.SyscallN((**inv)[3], uintptr(unsafe.Pointer(inv)), desk)
		}
		t.Logf("toggle %x %x", r, r2)
	}
	run("reg", "add", key, "/v", "TouchKeyboardTapInvoke", "/t", "REG_DWORD", "/d", "2", "/f")
	run("reg", "add", key, "/v", "EnableDesktopModeAutoInvoke", "/t", "REG_DWORD", "/d", "1", "/f")
	run("cmd", "/c", "start", "", tip)
	time.Sleep(3 * time.Second)
	t.Log("after starting TabTip", where())
	visible := func() bool { return where() != "0 [0 0 0 0]" }
	set := func(name, v string) {
		exec.Command("reg", "add", key, "/v", name, "/t", "REG_DWORD", "/d", v, "/f").Run()
	}
	try := func(label string) {
		tap(850, 200)
		time.Sleep(1500 * time.Millisecond)
		if visible() {
			toggle()
			time.Sleep(1500 * time.Millisecond)
		}
		before := visible()
		tap(200, 200)
		time.Sleep(3 * time.Second)
		t.Logf("TRY %s: before %v, after the tap %v", label, before, visible())
	}
	both := func(v string) { set("TouchKeyboardTapInvoke", v); set("EnableDesktopModeAutoInvoke", v) }
	try("baseline")
	both("0")
	area, _ := syscall.UTF16PtrFromString(`Software\\Microsoft\\TabletTip\\1.7`)
	for _, l := range []uintptr{0, uintptr(unsafe.Pointer(area))} {
		syscall.NewLazyDLL("user32.dll").NewProc("SendMessageTimeoutW").Call(0xFFFF, 0x1A, 0, l, 2, 2000, 0)
	}
	try("0 and a broadcast")
	run("taskkill", "/f", "/im", "TextInputHost.exe")
	time.Sleep(2 * time.Second)
	try("0 and a new TextInputHost")
	run("taskkill", "/f", "/im", "TabTip.exe")
	time.Sleep(time.Second)
	try("0 without TabTip")
	run("taskkill", "/f", "/im", "ctfmon.exe")
	run("cmd", "/c", "start", "", "ctfmon.exe")
	time.Sleep(3 * time.Second)
	try("0 and a new ctfmon")
	for n := range 6 {
		tap(850, 200)
		time.Sleep(1500 * time.Millisecond)
		if visible() {
			toggle()
			time.Sleep(time.Second)
		}
		tap(200, 200)
		began := time.Now()
		for time.Since(began) < 4*time.Second && !visible() {
			time.Sleep(20 * time.Millisecond)
		}
		shown := time.Since(began)
		if !visible() {
			t.Logf("CLOSE %d: never shown", n)
			continue
		}
		toggle()
		for time.Since(began) < 8*time.Second && visible() {
			time.Sleep(20 * time.Millisecond)
		}
		hidden := time.Since(began)
		time.Sleep(2 * time.Second)
		t.Logf("CLOSE %d: shown after %v, gone after %v, back later %v", n, shown, hidden, visible())
	}
}

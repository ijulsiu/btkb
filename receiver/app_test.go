package main

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestCodeSurvivesRestarts(t *testing.T) {
	path := filepath.Join(t.TempDir(), "btkb", "code.txt")
	first := &app{codePath: path}
	if err := first.loadCode(); err != nil {
		t.Fatal(err)
	}
	second := &app{codePath: path}
	if err := second.loadCode(); err != nil || second.code != first.code {
		t.Errorf("second run: %+v %v", second, err)
	}
}

func TestDamagedCodeFileIsReplaced(t *testing.T) {
	path := filepath.Join(t.TempDir(), "code.txt")
	os.WriteFile(path, []byte("short"), 0o600)
	a := &app{codePath: path}
	if err := a.loadCode(); err != nil || len(normalizeCode(a.code)) != 16 {
		t.Errorf("%q %v", a.code, err)
	}
}

func TestOnceHappensOnce(t *testing.T) {
	a := &app{codePath: filepath.Join(t.TempDir(), "code.txt")}
	if !a.once("asked") || a.once("asked") || !a.once("other") {
		t.Error("once did not fire exactly once per name")
	}
}

// PairingCodeTest.kt on the phone reads the same text.
func TestQRTextHoldsCodeAddressAndName(t *testing.T) {
	a := &app{code: "10JZ-BQRZ-FS67-6J62", name: "ALLY"}
	if got := a.qrText([]string{"192.168.1.20", "10.0.0.5"}); got != "BTKB:10JZBQRZFS676J62:192.168.1.20:ALLY" {
		t.Error(got)
	}
	if got := a.qrText(nil); got != "" {
		t.Errorf("no network, but got %q", got)
	}
}

func TestMainAddressComesFirst(t *testing.T) {
	all := []string{"172.20.0.1", "192.168.1.20", "10.0.0.5"}
	if got := strings.Join(mainFirst(all, "192.168.1.20"), " "); got != "192.168.1.20 172.20.0.1 10.0.0.5" {
		t.Error(got)
	}
	if got := strings.Join(mainFirst(all, "8.8.8.8"), " "); got != "172.20.0.1 192.168.1.20 10.0.0.5" {
		t.Error(got)
	}
}

func TestInstructionsSayWhenThereIsNoNetwork(t *testing.T) {
	a := &app{code: "10JZ-BQRZ-FS67-6J62"}
	with, without := a.instructions([]string{"192.168.1.20"}), a.instructions(nil)
	if !strings.Contains(with, a.code) || !strings.Contains(with, "192.168.1.20") || !strings.Contains(with, "QR code") {
		t.Error(with)
	}
	if strings.Contains(without, "QR code") || !strings.Contains(without, "Connect this PC to Wi-Fi") {
		t.Error(without)
	}
}

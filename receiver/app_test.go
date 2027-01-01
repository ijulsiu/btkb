package main

import (
	"os"
	"path/filepath"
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

package main

import (
	"bytes"
	"crypto"
	"crypto/rand"
	"crypto/rsa"
	"crypto/sha256"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"testing"
	"time"
)

// The test program also plays both parts of an update, as real processes.
func TestMain(m *testing.M) {
	exe, _ := os.Executable()
	if len(os.Args) == 3 && os.Args[1] == replacesFlag {
		removeReplaced(os.Args)
		os.WriteFile(filepath.Join(filepath.Dir(exe), "started"), []byte(filepath.Base(exe)), 0o600)
		time.Sleep(3 * time.Second)
		os.Exit(0)
	}
	if file := os.Getenv("BTKB_UPDATE_TO"); file != "" {
		program, _ := os.ReadFile(file)
		if err := replaceProgram(exe, "1.0", program); err != nil {
			fmt.Println(err)
			os.Exit(1)
		}
		os.Exit(0)
	}
	os.Exit(m.Run())
}

func TestNewerVersions(t *testing.T) {
	for _, c := range []struct {
		tag, installed string
		want           bool
	}{{"v1.5", "1.4", true}, {"v1.10", "1.9", true}, {"v2", "1.9", true}, {"v1.5", "1.5", false}, {"v1.4", "1.5", false}, {"v1.5.1", "1.5", true}, {"v1.5", "dev", false}, {"beta", "1.5", false}} {
		if got := isNewer(c.tag, c.installed); got != c.want {
			t.Errorf("%s after %s: %t", c.tag, c.installed, got)
		}
	}
}

// fakeRelease serves version 1.5 like GitHub does.
func fakeRelease(t *testing.T, program, signature []byte) *updater {
	t.Helper()
	var s *httptest.Server
	s = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/latest":
			fmt.Fprintf(w, `{"tag_name":"v1.5","assets":[{"name":"btkb-1.5.apk","browser_download_url":"%[1]s/apk"},
				{"name":"btkb-receiver-1.5.exe","browser_download_url":"%[1]s/exe"},
				{"name":"btkb-receiver-1.5.exe.sig","browser_download_url":"%[1]s/sig"}]}`, s.URL)
		case "/exe":
			w.Write(program)
		case "/sig":
			w.Write(signature)
		default:
			http.NotFound(w, r)
		}
	}))
	t.Cleanup(s.Close)
	return &updater{api: s.URL + "/latest", client: s.Client()}
}

func TestOnlySignedProgramsAreAccepted(t *testing.T) {
	key, err := rsa.GenerateKey(rand.Reader, 2048)
	if err != nil {
		t.Fatal(err)
	}
	sign := func(text string) []byte {
		sum := sha256.Sum256([]byte(text))
		signature, _ := rsa.SignPKCS1v15(nil, key, crypto.SHA256, sum[:])
		return signature
	}
	program := []byte("MZ new program")
	hash := fmt.Sprintf("%x", sha256.Sum256(program))
	good := sign("btkb-receiver-1.5.exe " + hash)
	for name, c := range map[string]struct {
		program, signature []byte
		ok                 bool
	}{
		"signed":                         {program, good, true},
		"changed program":                {[]byte("MZ bad program"), good, false},
		"no signature":                   {program, nil, false},
		"older program under a new name": {program, sign("btkb-receiver-1.2.exe " + hash), false},
	} {
		u := fakeRelease(t, c.program, c.signature)
		u.key = &key.PublicKey
		found, err := u.latest("1.4")
		if err != nil || found == nil || found.version != "1.5" {
			t.Fatalf("%s: %+v %v", name, found, err)
		}
		got, err := u.download(found)
		if (err == nil) != c.ok || c.ok && !bytes.Equal(got, program) {
			t.Errorf("%s: %q %v", name, got, err)
		}
	}
}

func TestCurrentVersionNeedsNoUpdate(t *testing.T) {
	if found, err := fakeRelease(t, nil, nil).latest("1.5"); found != nil || err != nil {
		t.Errorf("%+v %v", found, err)
	}
}

func TestReleaseKeyIsReadable(t *testing.T) {
	if k := releaseKey(); k.N.BitLen() < 2048 {
		t.Errorf("%d bits", k.N.BitLen())
	}
}

func suffix() string {
	if runtime.GOOS == "windows" {
		return ".exe"
	}
	return ""
}

// A running program replaces its own file, which Windows does not allow directly.
func TestRunningProgramReplacesItself(t *testing.T) {
	self, _ := os.Executable()
	program, err := os.ReadFile(self)
	if err != nil {
		t.Fatal(err)
	}
	for _, c := range []struct{ before, after string }{
		{"btkb-receiver-1.0" + suffix(), "btkb-receiver" + suffix()},
		{"renamed" + suffix(), "renamed" + suffix()},
	} {
		t.Run(c.before, func(t *testing.T) {
			dir := t.TempDir()
			old := filepath.Join(dir, c.before)
			if err := os.WriteFile(old, program, 0o700); err != nil {
				t.Fatal(err)
			}
			// Only now: starting a program while another is written makes that one busy on Linux.
			t.Parallel()
			run := exec.Command(old)
			run.Env = append(os.Environ(), "BTKB_UPDATE_TO="+self)
			if out, err := run.CombinedOutput(); err != nil {
				t.Fatalf("%v: %s", err, out)
			}
			time.Sleep(4 * time.Second) // until the new one has ended, so that the folder can go
			if started, _ := os.ReadFile(filepath.Join(dir, "started")); string(started) != c.after {
				t.Errorf("started %q", started)
			}
			files, _ := filepath.Glob(filepath.Join(dir, "*"))
			for i := range files {
				files[i] = filepath.Base(files[i])
			}
			if got := strings.Join(files, " "); got != c.after+" started" {
				t.Errorf("left behind: %s", got)
			}
		})
	}
}

func TestBrokenProgramIsUndone(t *testing.T) {
	old := filepath.Join(t.TempDir(), "btkb-receiver-1.0"+suffix())
	os.WriteFile(old, []byte("old"), 0o700)
	if err := replaceProgram(old, "1.0", []byte("not a program")); err == nil {
		t.Error("no error")
	}
	files, _ := filepath.Glob(filepath.Join(filepath.Dir(old), "*"))
	if kept, _ := os.ReadFile(old); string(kept) != "old" || len(files) != 1 {
		t.Errorf("%q %v", kept, files)
	}
}

// Signs like the release workflow does. Needs the real key, so it runs only where that is.
func TestReleaseScriptSignsForTheBuiltInKey(t *testing.T) {
	keystore := os.Getenv("BTKB_KEYSTORE")
	if keystore == "" {
		t.Skip("needs the signing key")
	}
	file := filepath.Join(t.TempDir(), "btkb-receiver-1.5.exe")
	program := []byte("MZ new program")
	os.WriteFile(file, program, 0o600)
	if out, err := exec.Command("./sign.sh", keystore, file).CombinedOutput(); err != nil {
		t.Fatalf("%v: %s", err, out)
	}
	signature, _ := os.ReadFile(file + ".sig")
	u := fakeRelease(t, program, signature)
	u.key = releaseKey()
	found, err := u.latest("1.4")
	if err != nil {
		t.Fatal(err)
	}
	if _, err := u.download(found); err != nil {
		t.Error(err)
	}
}

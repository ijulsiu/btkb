package main

import (
	"crypto"
	"crypto/rsa"
	"crypto/sha256"
	"crypto/x509"
	_ "embed"
	"encoding/json"
	"encoding/pem"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"time"
)

const (
	latestRelease = "https://api.github.com/repos/ijulsiu/btkb/releases/latest"
	replacesFlag  = "-replaces" // followed by the file that the new program replaces
	largestFile   = 100 << 20
)

// version is set by the release build. Other builds are never updated.
var version = "dev"

// The public half of the key that also signs the Android app.
//
//go:embed update_key.pem
var updateKey []byte

func releaseKey() *rsa.PublicKey {
	block, _ := pem.Decode(updateKey)
	key, err := x509.ParsePKIXPublicKey(block.Bytes)
	if err != nil {
		panic(err)
	}
	return key.(*rsa.PublicKey)
}

// updater installs this program's releases. A release counts only when its signature matches
// key, so neither GitHub nor the network can put another program on this PC.
type updater struct {
	api    string
	client *http.Client
	key    *rsa.PublicKey
}

func newUpdater() *updater {
	return &updater{api: latestRelease, client: &http.Client{Timeout: 5 * time.Minute}, key: releaseKey()}
}

type release struct {
	version, file, program, signature string
}

// latest returns the newest release, or nil when installed is current.
func (u *updater) latest(installed string) (*release, error) {
	body, err := u.get(u.api)
	if err != nil {
		return nil, err
	}
	var found struct {
		Tag    string `json:"tag_name"`
		Assets []struct {
			Name string `json:"name"`
			URL  string `json:"browser_download_url"`
		} `json:"assets"`
	}
	if err := json.Unmarshal(body, &found); err != nil {
		return nil, err
	}
	if !isNewer(found.Tag, installed) {
		return nil, nil
	}
	r := &release{version: strings.TrimPrefix(found.Tag, "v")}
	r.file = "btkb-receiver-" + r.version + ".exe"
	for _, a := range found.Assets {
		switch a.Name {
		case r.file:
			r.program = a.URL
		case r.file + ".sig":
			r.signature = a.URL
		}
	}
	if r.program == "" || r.signature == "" {
		return nil, fmt.Errorf("release %s has no signed receiver", r.version)
	}
	return r, nil
}

// download returns the program only when its signature is right. The signature covers the
// version too, so an old release cannot pass as a new one.
func (u *updater) download(r *release) ([]byte, error) {
	signature, err := u.get(r.signature)
	if err != nil {
		return nil, err
	}
	program, err := u.get(r.program)
	if err != nil {
		return nil, err
	}
	signed := sha256.Sum256(fmt.Appendf(nil, "%s %x", r.file, sha256.Sum256(program)))
	if rsa.VerifyPKCS1v15(u.key, crypto.SHA256, signed[:], signature) != nil {
		return nil, errors.New("the download is not signed by BTKB, so it was not installed")
	}
	return program, nil
}

func (u *updater) get(url string) ([]byte, error) {
	r, err := u.client.Get(url)
	if err != nil {
		return nil, err
	}
	defer r.Body.Close()
	if r.StatusCode != http.StatusOK {
		return nil, errors.New(r.Status)
	}
	return io.ReadAll(io.LimitReader(r.Body, largestFile))
}

// isNewer compares a release tag such as "v1.2" with the installed version. Unreadable
// versions are never newer, and never updated.
func isNewer(tag, installed string) bool {
	parse := func(v string) []int {
		var numbers []int
		for part := range strings.SplitSeq(strings.TrimPrefix(v, "v"), ".") {
			n, err := strconv.Atoi(part)
			if err != nil {
				return nil
			}
			numbers = append(numbers, n)
		}
		return numbers
	}
	new, old := parse(tag), parse(installed)
	return new != nil && old != nil && slices.Compare(new, old) > 0
}

// replaceProgram puts program in the place of the running file exe and starts it. The caller
// must exit then. Windows lets a running file be renamed, but not deleted, so the new program
// deletes it.
//
// The version leaves the file name: Windows Firewall allows programs by their name, and would
// block the phone after every update otherwise.
func replaceProgram(exe, version string, program []byte) error {
	target := filepath.Join(filepath.Dir(exe), strings.Replace(filepath.Base(exe), "-"+version, "", 1))
	fresh, old := target+".new", exe+".old"
	if err := os.WriteFile(fresh, program, 0o700); err != nil {
		return err
	}
	if err := os.Rename(exe, old); err != nil {
		os.Remove(fresh)
		return err
	}
	err := os.Rename(fresh, target)
	if err == nil {
		if err = exec.Command(target, replacesFlag, old).Start(); err == nil {
			return nil
		}
		os.Remove(target)
	}
	os.Remove(fresh)
	return errors.Join(err, os.Rename(old, exe))
}

// removeReplaced deletes the program that an update replaced. On Windows this also waits until
// that program has ended, so that its port is free. It reports whether there was one.
func removeReplaced(args []string) bool {
	i := slices.Index(args, replacesFlag)
	if i < 0 || i+1 >= len(args) || !strings.HasSuffix(args[i+1], ".old") {
		return false
	}
	for range 100 {
		if err := os.Remove(args[i+1]); err == nil || errors.Is(err, os.ErrNotExist) {
			break
		}
		time.Sleep(100 * time.Millisecond)
	}
	return true
}

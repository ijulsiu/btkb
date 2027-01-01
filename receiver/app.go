package main

import (
	"fmt"
	"net"
	"os"
	"path/filepath"
	"slices"
	"strings"
)

const downloadPage = "https://github.com/ijulsiu/btkb/releases/latest"

// app is the running receiver without its user interface.
type app struct {
	name     string
	code     string
	codePath string
	server   *server
}

func startApp(out injector) (*app, error) {
	dir, err := os.UserConfigDir()
	if err != nil {
		return nil, err
	}
	a := &app{codePath: filepath.Join(dir, "btkb", "code.txt")}
	a.name, _ = os.Hostname()
	// Open the port first: a second copy must not touch the code of the first.
	listener, err := net.Listen("tcp4", fmt.Sprintf(":%d", port))
	if err != nil {
		return nil, fmt.Errorf("BTKB is already running, or another program uses port %d.\n\n%w", port, err)
	}
	if err := a.loadCode(); err != nil {
		listener.Close()
		return nil, err
	}
	if pc, err := net.ListenPacket("udp4", fmt.Sprintf(":%d", port)); err == nil {
		go answerDiscovery(pc, a.name)
	} // without it, the address is typed on the phone
	a.server = newServer(listener, a.code, newTypist(out), out)
	go a.server.serve()
	return a, nil
}

// loadCode keeps one code per PC, so a phone pairs only once.
func (a *app) loadCode() error {
	if saved, err := os.ReadFile(a.codePath); err == nil && len(normalizeCode(string(saved))) == 16 {
		a.code = strings.TrimSpace(string(saved))
		return nil
	}
	return a.saveCode(newCode())
}

// once returns true the first time it is called for a name on this PC.
func (a *app) once(name string) bool {
	path := filepath.Join(filepath.Dir(a.codePath), name)
	if _, err := os.Stat(path); err == nil {
		return false
	}
	return os.WriteFile(path, nil, 0o600) == nil
}

func (a *app) saveCode(code string) error {
	if err := os.MkdirAll(filepath.Dir(a.codePath), 0o700); err != nil {
		return err
	}
	if err := os.WriteFile(a.codePath, []byte(code), 0o600); err != nil {
		return err
	}
	a.code = code
	return nil
}

func (a *app) replaceCode() error {
	if err := a.saveCode(newCode()); err != nil {
		return err
	}
	a.server.setCode(a.code)
	return nil
}

// qrText is what the phone scans to pair. It is empty while there is no address.
func (a *app) qrText(addresses []string) string {
	if len(addresses) == 0 {
		return ""
	}
	return "BTKB:" + normalizeCode(a.code) + ":" + addresses[0] + ":" + a.name
}

func (a *app) instructions(addresses []string) string {
	how := "Connect this PC to Wi-Fi, then open this window again."
	if len(addresses) > 0 {
		how = "In BTKB on your phone, choose Wi-Fi, tap Pair and scan the QR code.\n\n" +
			"Or type this in:\nAddress:  " + strings.Join(addresses, " or ")
	}
	return how + "\nCode:  " + a.code + "\n\n" +
		"Keep the code private: anyone on your network who has it can type on this PC."
}

// addresses lists this PC's addresses at home, the one in use first.
func addresses() []string {
	var found []string
	addrs, _ := net.InterfaceAddrs()
	for _, a := range addrs {
		if ip, ok := a.(*net.IPNet); ok && ip.IP.To4() != nil && ip.IP.IsPrivate() {
			found = append(found, ip.IP.String())
		}
	}
	// This sends nothing. It only asks the system which way out it would take.
	conn, err := net.Dial("udp4", "192.0.2.1:9")
	if err != nil {
		return found
	}
	defer conn.Close()
	return mainFirst(found, conn.LocalAddr().(*net.UDPAddr).IP.String())
}

// mainFirst moves main to the front. Virtual network cards often come first otherwise.
func mainFirst(found []string, main string) []string {
	i := slices.Index(found, main)
	if i < 0 {
		return found
	}
	return append([]string{main}, slices.Delete(slices.Clone(found), i, i+1)...)
}

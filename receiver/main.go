// btkb-receiver lets the BTKB phone app type on this PC over Wi-Fi.
package main

import (
	"fmt"
	"log"
	"net"
	"os"
	"path/filepath"
	"strings"
)

func main() {
	log.SetFlags(log.Ltime)
	if err := run(); err != nil {
		fmt.Println("\nError:", err)
		fmt.Println("Press Enter to close.")
		fmt.Scanln()
		os.Exit(1)
	}
}

func run() error {
	code, err := loadCode()
	if err != nil {
		return err
	}
	listener, err := net.Listen("tcp4", fmt.Sprintf(":%d", port))
	if err != nil {
		return fmt.Errorf("port %d is busy, is the receiver already open? (%w)", port, err)
	}
	name, _ := os.Hostname()
	if pc, err := net.ListenPacket("udp4", fmt.Sprintf(":%d", port)); err != nil {
		log.Print("automatic search is off, type the address on the phone: ", err)
	} else {
		go answerDiscovery(pc, name)
	}
	fmt.Println("BTKB receiver for", name)
	fmt.Println()
	fmt.Println("  Code:    ", code)
	fmt.Println("  Address: ", strings.Join(addresses(), " or "))
	fmt.Println()
	fmt.Println("In BTKB on your phone, switch to Wi-Fi and tap Pair.")
	fmt.Println("Anyone with this code can type on this PC. Keep this window open while you type.")
	fmt.Println()
	out := newInjector()
	return newServer(listener, code, newTypist(out), out).serve()
}

// loadCode keeps one code per PC, so a phone pairs only once. Delete the file for a new code.
func loadCode() (string, error) {
	dir, err := os.UserConfigDir()
	if err != nil {
		return "", err
	}
	path := filepath.Join(dir, "btkb", "code.txt")
	if saved, err := os.ReadFile(path); err == nil && len(normalizeCode(string(saved))) == 16 {
		return strings.TrimSpace(string(saved)), nil
	}
	code := newCode()
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return "", err
	}
	return code, os.WriteFile(path, []byte(code), 0o600)
}

func addresses() []string {
	var found []string
	addrs, _ := net.InterfaceAddrs()
	for _, a := range addrs {
		if ip, ok := a.(*net.IPNet); ok && ip.IP.To4() != nil && ip.IP.IsPrivate() {
			found = append(found, ip.IP.String())
		}
	}
	if len(found) == 0 {
		return []string{"none, connect this PC to Wi-Fi and reopen the receiver"}
	}
	return found
}

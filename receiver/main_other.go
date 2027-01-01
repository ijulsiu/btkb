//go:build !windows

package main

import (
	"fmt"
	"log"
)

// main prints events instead of playing them. It exists for development.
func main() {
	a, err := startApp(logInjector{})
	if err != nil {
		log.Fatal(err)
	}
	fmt.Println(a.instructions(addresses()))
	select {}
}

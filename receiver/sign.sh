#!/bin/sh
# Signs a release of the receiver with the app's key: sign.sh KEYSTORE btkb-receiver-VERSION.exe
# Receivers install an update only with this signature, see download in update.go.
set -eu
key=$(mktemp)
trap 'rm -f "$key"' EXIT
openssl pkcs12 -in "$1" -passin pass:android -nodes -nocerts -out "$key"
hash=$(sha256sum "$2" | cut -d ' ' -f 1)
printf '%s %s' "$(basename "$2")" "$hash" | openssl dgst -sha256 -sign "$key" -out "$2.sig"

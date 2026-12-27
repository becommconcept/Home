#!/bin/sh
# Fabrique app/libs/tunnel.aar : le réseau privé Tailscale, sans ses parties inutiles ici.
# Demande Go, un JDK, le SDK et le NDK Android (ANDROID_HOME, ANDROID_NDK_HOME).
set -eu
cd "$(dirname "$0")"
SANS="logtail aws kube ssh drive taildrop webclient capture relayserver serve acme synology systray tpm tap clientupdate completion completion_scripts cliconndiag desktop_sessions dbus networkmanager resolved qrcodes sdnotify syspolicy wakeonlan webbrowser appconnectors advertiseexitnode advertiseroutes useexitnode useroutes doctor colorable posture conn25 linkspeed flashappliance favorites debugeventbus debugportmapper androidbin androiddns"
TAGS=$(for s in $SANS; do printf 'ts_omit_%s,' "$s"; done | sed 's/,$//')
# Le faux serveur Tailscale des essais a besoin des parties ssh et syspolicy.
if [ "${1:-}" = essai ]; then exec go test -tags "$(echo "$TAGS" | sed "s/ts_omit_ssh,//; s/ts_omit_syspolicy,//")" ./tunnel; fi
PATH="$PATH:$(go env GOPATH)/bin"
go install golang.org/x/mobile/cmd/gomobile golang.org/x/mobile/cmd/gobind
# checklinkname : la bibliothèque du relais des appels demande un accès interne à Go, jamais utilisé ici.
mkdir -p ../app/libs
gomobile bind -target "${CIBLES:-android/arm64,android/arm}" -androidapi 26 -javapkg maison -trimpath -tags "$TAGS" \
    -ldflags "-s -w -checklinkname=0 -extldflags=-Wl,-z,max-page-size=16384" -o ../app/libs/tunnel.aar ./tunnel

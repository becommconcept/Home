package tunnel

import "tailscale.com/net/netmon"

func reseauAndroid(nom, passerelle string) {
	netmon.UpdateLastKnownDefaultRouteInterface(nom)
	netmon.UpdateLastKnownDefaultGateway(passerelle)
}

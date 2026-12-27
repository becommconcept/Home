package tunnel

import (
	"net"
	"testing"
	"time"

	"github.com/pion/logging"
	"github.com/pion/turn/v4"
)

func adresseLocale(t *testing.T) string {
	t.Helper()
	liste, _ := net.InterfaceAddrs()
	for _, a := range liste {
		if n, ok := a.(*net.IPNet); ok && n.IP.To4() != nil && !n.IP.IsLoopback() {
			return n.IP.String()
		}
	}
	t.Skip("aucune adresse")
	return ""
}

func TestRelais(t *testing.T) {
	ip := adresseLocale(t)
	libre, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	port := libre.Addr().(*net.TCPAddr).Port
	libre.Close()
	r, err := OuvrirRelais(ip, port, "0123456789abcdef")
	if err != nil {
		t.Fatal(err)
	}
	defer r.Fermer()

	joindre := func(motDePasse string) (*turn.Client, net.PacketConn, error) {
		c, err := net.Dial("tcp4", (&net.TCPAddr{IP: net.IPv4(127, 0, 0, 1), Port: port}).String())
		if err != nil {
			t.Fatal(err)
		}
		cl, err := turn.NewClient(&turn.ClientConfig{TURNServerAddr: c.RemoteAddr().String(), Conn: turn.NewSTUNConn(c), Username: utilisateur, Password: motDePasse, Realm: royaume, LoggerFactory: logging.NewDefaultLoggerFactory()})
		if err != nil {
			t.Fatal(err)
		}
		if err := cl.Listen(); err != nil {
			t.Fatal(err)
		}
		relais, err := cl.Allocate()
		return cl, relais, err
	}
	if _, _, err := joindre("mauvais mot de passe"); err == nil {
		t.Fatal("mot de passe non vérifié")
	}
	cl, relais, err := joindre("0123456789abcdef")
	if err != nil {
		t.Fatal(err)
	}
	defer cl.Close()
	if got := relais.LocalAddr().(*net.UDPAddr).IP.String(); got != ip {
		t.Fatalf("adresse du relais %s au lieu de %s", got, ip)
	}
	pair, err := net.ListenPacket("udp4", ip+":0")
	if err != nil {
		t.Fatal(err)
	}
	defer pair.Close()
	if _, err := relais.WriteTo([]byte("bonjour"), pair.LocalAddr()); err != nil {
		t.Fatal(err)
	}
	b := make([]byte, 100)
	pair.SetReadDeadline(time.Now().Add(5 * time.Second))
	n, de, err := pair.ReadFrom(b)
	if err != nil || string(b[:n]) != "bonjour" {
		t.Fatal(err, string(b[:n]))
	}
	pair.WriteTo([]byte("salut"), de)
	relais.SetReadDeadline(time.Now().Add(5 * time.Second))
	if n, _, err = relais.ReadFrom(b); err != nil || string(b[:n]) != "salut" {
		t.Fatal(err, string(b[:n]))
	}
	if _, err := relais.WriteTo([]byte("dehors"), &net.UDPAddr{IP: net.IPv4(8, 8, 8, 8), Port: 9}); err == nil {
		t.Fatal("le relais mène à Internet")
	}
}

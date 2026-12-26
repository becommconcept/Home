package tunnel

import (
	"bufio"
	"io"
	"net"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
	"time"

	"tailscale.com/net/netns"
	"tailscale.com/tsnet"
	"tailscale.com/tstest/integration"
	"tailscale.com/tstest/integration/testcontrol"
	"tailscale.com/types/logger"
)

type faux struct{ connexion, ip chan string }

func (f faux) Interfaces() string { return "lo 1 65536 127.0.0.1/8 ::1/128\neth9 2 1500 10.1.2.3/24 fe80::1/64" }
func (f faux) Change(connexion, ip string) {
	if connexion != "" {
		f.connexion <- connexion
	}
	if ip != "" {
		f.ip <- ip
	}
}

func attendre(t *testing.T, c chan string, quoi string) string {
	t.Helper()
	select {
	case s := <-c:
		return s
	case <-time.After(20 * time.Second):
		t.Fatal("trop long : " + quoi)
		return ""
	}
}

// Un faux serveur Tailscale local : identification, liaison, coupure et reprise sans nouvelle identification.
func TestLiaisonComplete(t *testing.T) {
	netns.SetEnabled(false)
	defer netns.SetEnabled(true)
	c := &testcontrol.Server{DERPMap: integration.RunDERPAndSTUN(t, logger.Discard, "127.0.0.1"), RequireAuth: true, Logf: logger.Discard}
	c.HTTPTestServer = httptest.NewUnstartedServer(c)
	c.HTTPTestServer.Start()
	defer c.HTTPTestServer.Close()

	local, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer local.Close()
	port := local.Addr().(*net.TCPAddr).Port
	go func() {
		for {
			p, err := local.Accept()
			if err != nil {
				return
			}
			go io.Copy(p, p)
		}
	}()

	neuf := func(nom, dossier string, port int, identifier bool) (*Tunnel, string) {
		f := faux{make(chan string, 9), make(chan string, 9)}
		s := &tsnet.Server{Dir: dossier, Hostname: nom, ControlURL: c.HTTPTestServer.URL, Logf: logger.Discard, UserLogf: logger.Discard}
		x, err := ouvrir(s, port, f)
		if err != nil {
			t.Fatal(err)
		}
		if identifier && !c.CompleteAuth(attendre(t, f.connexion, "adresse de connexion")) {
			t.Fatal("identification refusée")
		}
		return x, attendre(t, f.ip, "adresse privée")
	}
	central, ip := neuf("central", t.TempDir(), port, true)
	defer central.Fermer()
	if _, reseau, _ := net.ParseCIDR("100.64.0.0/10"); !reseau.Contains(net.ParseIP(ip)) {
		t.Fatal(ip)
	}
	dossier := t.TempDir()
	tel, _ := neuf("tel", dossier, 0, true)

	echo := func(x *Tunnel) {
		t.Helper()
		p, err := x.Chemin(ip, port)
		if err != nil {
			t.Fatal(err)
		}
		if q, _ := x.Chemin(ip, port); q != p {
			t.Fatal("un second chemin a été ouvert")
		}
		prise, err := net.Dial("tcp", net.JoinHostPort("127.0.0.1", strconv.Itoa(p)))
		if err != nil {
			t.Fatal(err)
		}
		defer prise.Close()
		prise.SetDeadline(time.Now().Add(20 * time.Second))
		io.WriteString(prise, "bonsoir\n")
		if s, err := bufio.NewReader(prise).ReadString('\n'); s != "bonsoir\n" {
			t.Fatal(s, err)
		}
	}
	echo(tel)
	tel.ReseauChange("wlan0", "10.1.2.1")
	echo(tel)
	tel.Fermer()
	if _, err := tel.Chemin("100.64.9.9", 1); err == nil {
		t.Fatal("chemin ouvert après l'arrêt")
	}
	// Relance : l'identification est gardée.
	tel, _ = neuf("tel", dossier, 0, false)
	defer tel.Fermer()
	echo(tel)
}

func TestInterfaces(t *testing.T) {
	l := lire("wlan0 5 1500 192.168.1.4/24 fe80::1%wlan0/64\nmal\nlo 1 65536 127.0.0.1/8\n")
	if len(l) != 2 || l[0].Name != "wlan0" || len(l[0].AltAddrs) == 0 || !l[1].IsLoopback() || !strings.HasPrefix(l[0].AltAddrs[0].String(), "192.168.1.4/24") {
		t.Fatalf("%+v", l)
	}
}

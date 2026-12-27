// Package tunnel relie l'écran central et les téléphones par un réseau privé Tailscale
// intégré à l'application : aucun VPN Android, donc ni icône de clé ni autre application.
//
// L'application ne voit que des ports locaux. Tout ce qui y passe est déjà chiffré par la liaison de la maison.
package tunnel

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"net/netip"
	"strconv"
	"strings"
	"sync"
	"time"

	"tailscale.com/ipn"
	"tailscale.com/net/netmon"
	"tailscale.com/tsnet"
)

// Systeme est fourni par l'application Android.
type Systeme interface {
	// Interfaces décrit une interface réseau par ligne : « nom index mtu ip/préfixe ip/préfixe… ».
	// Android interdit à Go de les lister lui-même.
	Interfaces() string
	// Change reçoit l'adresse à ouvrir pour s'identifier, ou l'adresse privée une fois la liaison prête.
	Change(connexion string, ip string)
}

// Tunnel est un appareil du réseau privé.
type Tunnel struct {
	serveur   *tsnet.Server
	systeme   Systeme
	arret     context.Context
	arreter   context.CancelFunc
	pret      chan struct{}
	uneFois   sync.Once
	verrou    sync.Mutex
	chemins   map[string]net.Listener
	connexion string
	ip        string
}

// Ouvrir démarre le réseau privé et rend la main aussitôt ; la suite arrive par Systeme.Change.
// Un portCentral non nul rend ce port local et le suivant accessibles aux autres appareils du réseau privé.
func Ouvrir(dossier, nom string, portCentral int, systeme Systeme) (*Tunnel, error) {
	return ouvrir(&tsnet.Server{Dir: dossier, Hostname: nom, Logf: func(string, ...any) {}, UserLogf: func(string, ...any) {}}, portCentral, systeme)
}

func ouvrir(s *tsnet.Server, portCentral int, systeme Systeme) (*Tunnel, error) {
	netmon.RegisterInterfaceGetter(func() ([]netmon.Interface, error) { return lire(systeme.Interfaces()), nil })
	if err := s.Start(); err != nil {
		return nil, err
	}
	t := &Tunnel{serveur: s, systeme: systeme, pret: make(chan struct{}), chemins: map[string]net.Listener{}}
	t.arret, t.arreter = context.WithCancel(context.Background())
	if portCentral > 0 {
		// Le port suivant est celui du relais des appels.
		for _, port := range []int{portCentral, portCentral + 1} {
			ecoute, err := s.Listen("tcp", ":"+strconv.Itoa(port))
			if err != nil {
				t.Fermer()
				return nil, err
			}
			cible := net.JoinHostPort("127.0.0.1", strconv.Itoa(port))
			go accepter(ecoute, func(ctx context.Context) (net.Conn, error) {
				return new(net.Dialer).DialContext(ctx, "tcp", cible)
			})
		}
	}
	go t.suivre()
	return t, nil
}

func (t *Tunnel) suivre() {
	client, err := t.serveur.LocalClient()
	if err != nil {
		return
	}
	for t.arret.Err() == nil {
		bus, err := client.WatchIPNBus(t.arret, ipn.NotifyInitialState)
		for err == nil {
			var n ipn.Notify
			if n, err = bus.Next(); err != nil {
				break
			}
			if n.BrowseToURL != nil && *n.BrowseToURL != "" {
				t.annoncer(*n.BrowseToURL, "")
			}
			if n.State != nil && *n.State == ipn.Running {
				if ip4, _ := t.serveur.TailscaleIPs(); ip4.IsValid() {
					t.annoncer("", ip4.String())
					t.uneFois.Do(func() { close(t.pret) })
				}
			}
		}
		if bus != nil {
			bus.Close()
		}
		select {
		case <-t.arret.Done():
		case <-time.After(time.Second):
		}
	}
}

func (t *Tunnel) annoncer(connexion, ip string) {
	t.verrou.Lock()
	neuf := connexion != t.connexion || ip != t.ip
	t.connexion, t.ip = connexion, ip
	t.verrou.Unlock()
	if neuf && t.arret.Err() == nil {
		t.systeme.Change(connexion, ip)
	}
}

// Chemin rend un port local qui mène à cette adresse du réseau privé. Il attend que le réseau soit prêt.
func (t *Tunnel) Chemin(ip string, port int) (int, error) {
	if _, err := netip.ParseAddr(ip); err != nil {
		return 0, err
	}
	select {
	case <-t.pret:
	case <-t.arret.Done():
		return 0, errors.New("réseau privé arrêté")
	case <-time.After(15 * time.Second):
		return 0, errors.New("réseau privé pas encore prêt")
	}
	cible := net.JoinHostPort(ip, strconv.Itoa(port))
	t.verrou.Lock()
	defer t.verrou.Unlock()
	ecoute := t.chemins[cible]
	if ecoute == nil {
		var err error
		if ecoute, err = net.Listen("tcp", "127.0.0.1:0"); err != nil {
			return 0, err
		}
		if t.arret.Err() != nil {
			ecoute.Close()
			return 0, errors.New("réseau privé arrêté")
		}
		t.chemins[cible] = ecoute
		go accepter(ecoute, func(ctx context.Context) (net.Conn, error) { return t.serveur.Dial(ctx, "tcp", cible) })
	}
	return ecoute.Addr().(*net.TCPAddr).Port, nil
}

// ReseauChange signale un passage du Wi-Fi au réseau mobile, ou l'inverse.
func (t *Tunnel) ReseauChange(nom, passerelle string) {
	reseauAndroid(nom, passerelle)
	if m, ok := t.serveur.Sys().NetMon.GetOK(); ok {
		m.InjectEvent()
	}
}

// Deconnecter retire cet appareil du compte. Il faudra s'identifier de nouveau.
func (t *Tunnel) Deconnecter() error {
	client, err := t.serveur.LocalClient()
	if err != nil {
		return err
	}
	ctx, fin := context.WithTimeout(context.Background(), 10*time.Second)
	defer fin()
	return client.Logout(ctx)
}

// Fermer arrête le réseau privé. L'identification est conservée.
func (t *Tunnel) Fermer() {
	t.arreter()
	t.verrou.Lock()
	for _, e := range t.chemins {
		e.Close()
	}
	t.verrou.Unlock()
	t.serveur.Close()
}

func accepter(ecoute net.Listener, joindre func(context.Context) (net.Conn, error)) {
	for {
		entrante, err := ecoute.Accept()
		if err != nil {
			return
		}
		go func() {
			defer entrante.Close()
			ctx, fin := context.WithTimeout(context.Background(), 12*time.Second)
			sortante, err := joindre(ctx)
			fin()
			if err != nil {
				return
			}
			defer sortante.Close()
			// La fin d'un sens ferme les deux : la liaison de la maison n'utilise pas de demi-connexion.
			fini := make(chan struct{}, 2)
			go func() { io.Copy(sortante, entrante); fini <- struct{}{} }()
			go func() { io.Copy(entrante, sortante); fini <- struct{}{} }()
			<-fini
		}()
	}
}

func lire(texte string) (liste []netmon.Interface) {
	for _, ligne := range strings.Split(texte, "\n") {
		champs := strings.Fields(ligne)
		if len(champs) < 3 {
			continue
		}
		var index, mtu int
		if _, err := fmt.Sscan(champs[1], &index); err != nil {
			continue
		}
		if _, err := fmt.Sscan(champs[2], &mtu); err != nil {
			continue
		}
		i := netmon.Interface{
			Interface: &net.Interface{Name: champs[0], Index: index, MTU: mtu, Flags: net.FlagUp | net.FlagRunning},
			AltAddrs:  []net.Addr{},
		}
		for _, a := range champs[3:] {
			if p, err := netip.ParsePrefix(a); err == nil {
				ip := p.Addr().WithZone("")
				if ip.IsLoopback() {
					i.Flags |= net.FlagLoopback
				}
				i.AltAddrs = append(i.AltAddrs, &net.IPNet{IP: ip.AsSlice(), Mask: net.CIDRMask(p.Bits(), ip.BitLen())})
			}
		}
		liste = append(liste, i)
	}
	return liste
}

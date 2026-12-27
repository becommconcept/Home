package tunnel

import (
	"errors"
	"net"
	"strconv"
	"sync/atomic"

	"github.com/pion/logging"
	"github.com/pion/turn/v4"
)

const (
	royaume     = "maison"
	utilisateur = "maison"
)

// Relais fait passer la voix et l'image par l'écran central quand deux appareils ne se voient pas directement.
// Tout ce qui y passe est déjà chiffré entre les participants de l'appel.
type Relais struct {
	serveur *turn.Server
	ip      atomic.Pointer[net.IP]
}

// OuvrirRelais écoute sur ce port local. ip est l'adresse de l'écran central sur le réseau de la maison.
func OuvrirRelais(ip string, port int, motDePasse string) (*Relais, error) {
	if len(motDePasse) < 16 {
		return nil, errors.New("mot de passe trop court")
	}
	r := &Relais{}
	if err := r.Adresse(ip); err != nil {
		return nil, err
	}
	ecoute, err := net.Listen("tcp4", ":"+strconv.Itoa(port))
	if err != nil {
		return nil, err
	}
	cle := turn.GenerateAuthKey(utilisateur, royaume, motDePasse)
	r.serveur, err = turn.NewServer(turn.ServerConfig{
		Realm:         royaume,
		LoggerFactory: &logging.DefaultLoggerFactory{Writer: muet{}, DefaultLogLevel: logging.LogLevelDisabled},
		AuthHandler:   func(nom, _ string, _ net.Addr) ([]byte, bool) { return cle, nom == utilisateur },
		ListenerConfigs: []turn.ListenerConfig{{
			Listener:              ecoute,
			RelayAddressGenerator: r,
			// Le relais ne mène qu'aux appareils de la maison, jamais à Internet.
			PermissionHandler: func(_ net.Addr, ip net.IP) bool { return ip.IsPrivate() || ip.Equal(*r.ip.Load()) },
		}},
	})
	if err != nil {
		ecoute.Close()
		return nil, err
	}
	return r, nil
}

// Adresse suit un changement d'adresse de l'écran central. Les appels suivants l'utilisent.
func (r *Relais) Adresse(ip string) error {
	a := net.ParseIP(ip).To4()
	if a == nil {
		return errors.New("adresse inconnue")
	}
	r.ip.Store(&a)
	return nil
}

// Fermer arrête le relais.
func (r *Relais) Fermer() { r.serveur.Close() }

// Validate répond à la bibliothèque TURN.
func (r *Relais) Validate() error { return nil }

// AllocatePacketConn ouvre le port par lequel un participant distant est joint.
func (r *Relais) AllocatePacketConn(_ string, port int) (net.PacketConn, net.Addr, error) {
	c, err := net.ListenPacket("udp4", ":"+strconv.Itoa(port))
	if err != nil {
		return nil, nil, err
	}
	return c, &net.UDPAddr{IP: *r.ip.Load(), Port: c.LocalAddr().(*net.UDPAddr).Port}, nil
}

// AllocateConn n'est pas utilisé : la voix et l'image circulent en UDP.
func (r *Relais) AllocateConn(string, int) (net.Conn, net.Addr, error) {
	return nil, nil, errors.New("non pris en charge")
}

type muet struct{}

func (muet) Write(p []byte) (int, error) { return len(p), nil }

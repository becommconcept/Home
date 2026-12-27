package maison.app

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import maison.regles.Alertes
import maison.regles.Distance
import maison.regles.Relais
import maison.socle.Adresse
import maison.socle.Central
import maison.socle.Noeud
import maison.socle.Telephone
import maison.tunnel.Systeme
import maison.tunnel.Tunnel

/** `connexion` : page où s'identifier. `identifie` : cet appareil appartient déjà au réseau privé. */
data class EtatInternet(
    val actif: Boolean = false, val identifie: Boolean = false,
    val connexion: String? = null, val ip: String? = null, val erreur: Boolean = false,
)

/** Réseau privé ouvert, vu de l'application. */
interface Reseau {
    fun chemin(ip: String, port: Int): Int
    fun reseauChange(interfaceActive: String, passerelle: String)
    /** Ouvre le relais des appels de l'écran central, ou suit son changement d'adresse. */
    fun relais(ip: String, port: Int, mot: String) = Unit
    fun deconnecter()
    fun fermer()
}

fun interface Ouvreur { fun ouvrir(dossier: String, nom: String, portCentral: Int, systeme: Systeme): Reseau }

private val TAILSCALE = Ouvreur { dossier, nom, port, systeme ->
    val t = Tunnel.ouvrir(dossier, nom, port.toLong(), systeme)
    object : Reseau {
        private var relais: maison.tunnel.Relais? = null
        override fun relais(ip: String, port: Int, mot: String) { relais?.adresse(ip) ?: run { relais = Tunnel.ouvrirRelais(ip, port.toLong(), mot) } }
        override fun chemin(ip: String, port: Int) = t.chemin(ip, port.toLong()).toInt()
        override fun reseauChange(interfaceActive: String, passerelle: String) = t.reseauChange(interfaceActive, passerelle)
        override fun deconnecter() = t.deconnecter()
        override fun fermer() { relais?.fermer(); t.fermer() }
    }
}

/**
 * Accès à distance intégré : Tailscale tourne dans l'application, sans VPN Android.
 * L'écran central y reste relié ; un téléphone ne l'ouvre que hors de portée du Wi-Fi de la maison.
 */
class Internet(private val app: Context, private val noeud: () -> Noeud?, private val ouvreur: Ouvreur = TAILSCALE, private val repos: Long = 30_000) : Systeme {
    private val prefs = app.getSharedPreferences("internet", Context.MODE_PRIVATE)
    private val _etat = MutableStateFlow(EtatInternet(prefs.getBoolean("actif", false), prefs.getBoolean("identifie", false)))
    val etat: StateFlow<EtatInternet> = _etat.asStateFlow()

    /** Ouvertures et fermetures passent une par une. */
    private val fil = Executors.newSingleThreadExecutor { Thread(it, "internet").apply { isDaemon = true } }
    @Volatile private var reseau: Reseau? = null
    private var veille: Job? = null

    fun activer() {
        prefs.edit().putBoolean("actif", true).putInt("essais", 0).apply()
        _etat.update { it.copy(actif = true, erreur = false) }
        demarrer()
    }

    fun desactiver() {
        prefs.edit().putBoolean("actif", false).putBoolean("identifie", false).apply()
        _etat.value = EtatInternet()
        noeud()?.let { Alertes.resoudre(it, ALERTE) }
        fil.execute {
            reseau?.let { runCatching { it.deconnecter() }; it.fermer() }
            reseau = null
            dossier().deleteRecursively()
        }
    }

    /** Sans effet si l'accès n'est pas activé ou s'il est déjà ouvert. */
    fun demarrer() { fil.execute(::ouvrir) }

    private fun ouvrir() {
        if (reseau != null || !_etat.value.actif) return
        // Si l'application s'est arrêtée deux fois pendant l'ouverture, on n'insiste pas : elle doit rester utilisable.
        val essais = prefs.getInt("essais", 0)
        if (essais >= 2) { _etat.update { it.copy(erreur = true) }; return }
        prefs.edit().putInt("essais", essais + 1).commit()
        val port = (noeud() as? Central)?.port ?: 0
        val nom = if (port > 0) "maison-ecran-central" else "maison-" + Build.MODEL.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        try {
            reseau = ouvreur.ouvrir(dossier().apply { mkdirs() }.path, nom, port, this)
            annoncerReseau()
            // Sans réseau, aucune réponse ne viendra : tenir vingt secondes suffit à écarter un arrêt brutal.
            CoroutineScope(Dispatchers.Default).launch { delay(20_000); prefs.edit().putInt("essais", 0).apply() }
        } catch (e: Throwable) {
            _etat.update { it.copy(erreur = true) }
        }
    }

    /** Chemin local vers l'écran central, ou nul si l'accès n'est pas prêt. Bloque : jamais sur le fil principal. */
    fun chemin(distante: Adresse): Adresse? {
        if (!_etat.value.actif || _etat.value.connexion != null) return null
        return runCatching {
            fil.submit(::ouvrir).get()
            reseau?.let { Adresse(LOCAL, it.chemin(distante.hote, distante.port)) }
        }.getOrNull()
    }

    /** Revenu sur le Wi-Fi de la maison, un téléphone ferme le réseau privé pour ménager la batterie. */
    fun suivre(t: Telephone) {
        veille?.cancel()
        veille = CoroutineScope(Dispatchers.Default).launch {
            combine(t.voie, _etat) { voie, e -> voie != null && voie.hote != LOCAL && e.ip != null }.collectLatest { inutile ->
                if (!inutile) return@collectLatest
                delay(repos)
                fil.execute { reseau?.fermer(); reseau = null; _etat.update { it.copy(ip = null) } }
            }
        }
    }

    fun reseauChange() { fil.execute(::annoncerReseau) }

    private fun annoncerReseau() {
        val r = reseau ?: return
        val c = app.getSystemService(ConnectivityManager::class.java)
        val p = c.activeNetwork?.let(c::getLinkProperties)
        val passerelle = p?.routes?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address && !it.gateway!!.isAnyLocalAddress }?.gateway?.hostAddress
        runCatching { r.reseauChange(p?.interfaceName.orEmpty(), passerelle.orEmpty()) }
        (noeud() as? Central)?.let { n -> runCatching { ouvrirRelais(n, r) } }
    }

    /** Un téléphone hors de la maison ne peut recevoir la voix et l'image que par l'écran central. */
    private fun ouvrirRelais(n: Central, r: Reseau) {
        val ip = Decouverte.adresseLocale() ?: return
        val mot = prefs.getString("relais", null) ?: ByteArray(24).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }.also { prefs.edit().putString("relais", it).apply() }
        r.relais(ip, n.port + 1, mot)
        Relais.publier(n, Relais(n.port + 1, mot))
    }

    override fun change(connexion: String, ip: String) {
        if (!_etat.value.actif) return
        // Une réponse, même une demande d'identification, prouve que l'ouverture s'est bien passée.
        prefs.edit().putInt("essais", 0).apply()
        val n = noeud()
        if (ip.isNotEmpty()) {
            prefs.edit().putBoolean("identifie", true).apply()
            _etat.update { it.copy(identifie = true, connexion = null, ip = ip, erreur = false) }
            when (n) {
                is Central -> { Distance.publier(n, ip, n.port); Alertes.resoudre(n, ALERTE) }
                is Telephone -> n.reessayer()
                else -> Unit
            }
        } else {
            if (n is Central && _etat.value.identifie) {
                Alertes.signaler(n, ALERTE, "Écran central : accès à distance à reconnecter dans les réglages.", System.currentTimeMillis())
            }
            _etat.update { it.copy(connexion = connexion, ip = null) }
        }
    }

    override fun interfaces(): String = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp }.joinToString("\n") { i ->
            val adresses = i.interfaceAddresses.mapNotNull { a -> a.address?.hostAddress?.let { "${it.substringBefore('%')}/${a.networkPrefixLength}" } }
            (listOf(i.name, i.index, i.mtu) + adresses).joinToString(" ")
        }
    }.getOrDefault("")

    private fun dossier() = File(app.filesDir, "internet")

    companion object {
        const val LOCAL = "127.0.0.1"
        private const val ALERTE = "distance-central"
    }
}

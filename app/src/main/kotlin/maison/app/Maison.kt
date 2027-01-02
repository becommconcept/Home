package maison.app

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import maison.jeux.bombe.Bombe
import maison.jeux.chessy.ArbitreChessy
import maison.jeux.commun.ArbitreSalle
import maison.jeux.commun.ArbitreScores
import maison.jeux.territoires.Territoires
import maison.regles.Agendas
import maison.regles.ArbitreAlarme
import maison.regles.ArbitreMisesAJour
import maison.regles.ArbitreNaval
import maison.regles.ArbitreSerrure
import maison.regles.Distance
import maison.regles.MotDePasse
import maison.regles.Naval
import maison.socle.Adresse
import maison.socle.Central
import maison.socle.Cle
import maison.socle.Noeud
import maison.socle.Role
import maison.socle.Telephone
import maison.socle.json

/** Point d'entrée unique : garde le rôle de l'appareil et son nœud ouverts tant que l'application vit. */
class Maison : Application() {
    private val prefs by lazy { getSharedPreferences("appareil", Context.MODE_PRIVATE) }
    val decouverte by lazy { Decouverte(this) }

    private val _noeud = MutableStateFlow<Noeud?>(null)
    val noeud: StateFlow<Noeud?> = _noeud.asStateFlow()

    val role: Role? get() = prefs.getString("role", null)?.let(Role::valueOf)

    private val _moi = MutableStateFlow<String?>(null)
    /** Profil de la personne qui utilise ce téléphone. Toujours nul sur l'écran central, commun à tous. */
    val moi: StateFlow<String?> = _moi.asStateFlow()

    private val _coupes = MutableStateFlow(emptySet<String>())
    val modulesCoupes: StateFlow<Set<String>> = _coupes.asStateFlow()

    private val _geste = MutableStateFlow(0L)
    /** Dernier toucher de l'écran, pour la mise en veille de l'écran central. */
    val geste: StateFlow<Long> = _geste.asStateFlow()
    /** Pavés que la personne a écartés de l'accueil de cet appareil. */
    val ecartes by lazy { Ecartes(prefs) }
    /** Vrai quand l'application est affichée. */
    var devant = false
    fun toucher() { _geste.value = System.nanoTime() }

    val natives by lazy { Natives(this) }
    val avis by lazy { Avis(this) }
    var connexions: Connexions? = null
        private set
    val agenda by lazy { AgendaTelephone(this, { _noeud.value }, { _moi.value }) }
    val sauvegarde by lazy { SauvegardeDrive(this, { _noeud.value }) { nomAppareil() } }
    private fun nomAppareil() = if (role == Role.CENTRAL) "l’écran central" else _noeud.value?.docs?.value?.get(Cle("profil", _moi.value.orEmpty()))?.let { "le téléphone de ${it.texte("nom")}" } ?: "un téléphone"
    /** Surveillance de la maison, sur l'écran central seulement. */
    var garde: Garde? = null
        private set
    /** Préférences de l'écran central seulement. */
    val motDePasse by lazy { MotDePasse(RangementLocal(this)) }
    /** Images de la caméra en direct. */
    val direct by lazy { Direct { garde } }
    /** Historique des connexions au Wi-Fi, tenu par l'écran central. */
    val passages = PassagesWifi()
    val avisAlarme by lazy { AvisAlarme(this) }
    /** Miroir qui tient la caméra de cet appareil. */
    val miroir = MutableStateFlow<Reflet?>(null)
    private var platine: Platine? = null
    val telephonie by lazy { Telephonie(this) }
    val minuterie by lazy { Minuterie(this) }
    val misesAJour by lazy { MisesAJourApp(this) }
    val internet by lazy { Internet(this, { _noeud.value }) }

    override fun onCreate() {
        super.onCreate()
        // Copie faite pour partager un film de l'alarme : elle ne survit pas au partage.
        File(cacheDir, "film").deleteRecursively()
        _moi.value = prefs.getString("moi", null)
        _coupes.value = prefs.getStringSet("coupes", null).orEmpty().toSet()
        when (role) {
            Role.CENTRAL -> demarrerCentral()
            Role.TELEPHONE -> if (Telephone.estInscrit(dossierTelephone)) demarrerTelephone()
            null -> Unit
        }
    }

    private val dossierCentral get() = File(filesDir, "central")
    private val dossierTelephone get() = File(filesDir, "telephone").apply { mkdirs() }

    fun devenirCentral() {
        prefs.edit().putString("role", Role.CENTRAL.name).apply()
        demarrerCentral()
    }

    /** À appeler hors du fil principal : contacte l'écran central. */
    fun rejoindre(adresse: Adresse, nom: String, code: String) {
        Telephone.inscrire(dossierTelephone, adresse, nom, code)
        prefs.edit().putString("role", Role.TELEPHONE.name).putString("adresse", json.encodeToString(adresse)).apply()
        Handler(Looper.getMainLooper()).post { demarrerTelephone() }
    }

    fun choisirProfil(id: String?) {
        avis.oublier()
        // L'agenda de ce téléphone suit la personne qui l'utilise : il quitte l'ancien profil.
        _moi.value?.takeIf { it != id }?.let { ancien -> _noeud.value?.let { Agendas.partager(it, ancien, emptyList(), false) } }
        if (_moi.value != id) ecartes.oublier()
        prefs.edit().putString("moi", id).apply()
        _moi.value = id
        (_noeud.value as? Telephone)?.utiliser(id)
        agenda.actualiser()
    }

    fun activer(module: String, oui: Boolean) {
        val suite = if (oui) _coupes.value - module else _coupes.value + module
        prefs.edit().putStringSet("coupes", suite).apply()
        _coupes.value = suite
    }

    /** Le téléphone n'est plus reconnu : il revient à la saisie du code. Ses données partagées restent sur l'écran central. */
    fun quitterFoyer() {
        _noeud.value?.fermer()
        avis.arreter()
        avisAlarme.arreter()
        minuterie.arreter()
        telephonie.arreter()
        misesAJour.arreter()
        avis.oublier()
        ecartes.oublier()
        agenda.oublier()
        sauvegarde.oublier()
        internet.desactiver()
        ServiceLiaison.arreter(this)
        decouverte.arreter()
        dossierTelephone.deleteRecursively()
        prefs.edit().remove("role").remove("moi").remove("adresse").apply()
        _moi.value = null
        _noeud.value = null
    }

    private fun demarrerCentral() {
        val n = Central(dossierCentral, arbitres = listOf(ArbitreNaval(), ArbitreSalle(Territoires), ArbitreSalle(Bombe), ArbitreAlarme(), ArbitreSerrure(), ArbitreChessy(), ArbitreMisesAJour(), ArbitreScores(listOf(Naval, Territoires, Bombe))))
        _noeud.value = n
        minuterie.suivre(n)
        chronometrer(n)
        telephonie.suivre(n)
        misesAJour.suivre(n)
        connexions = Connexions(this, n)
        garde = Garde(this, n).also { it.demarrer() }
        passages.demarrer(n, dossierCentral)
        platine = Platine(this, n)
        decouverte.annoncer(n.port)
        internet.demarrer()
        sauvegarde.suivre()
    }

    /** Fait avancer chaque partie à l'heure prévue, même si personne ne joue : fin d'un tour, d'un vote ou d'une partie chronométrée. */
    private fun chronometrer(n: Central) = CoroutineScope(Dispatchers.Default).launch {
        n.docs.map { docs -> listOf(Naval, Territoires, Bombe).flatMap { j -> j.parties(docs).mapNotNull { p -> p.echeance?.let { Triple(j, p.id, it) } } }.minByOrNull { it.third } }
            .distinctUntilChanged().collectLatest { prochaine ->
                val (jeu, id, fin) = prochaine ?: return@collectLatest
                delay((fin - System.currentTimeMillis()).coerceAtLeast(0) + 50)
                jeu.sonner(n, id)
            }
    }

    private fun demarrerTelephone() {
        decouverte.chercher()
        val n = Telephone(dossierTelephone) {
            // L'adresse trouvée sur le réseau l'emporte : celle de l'écran central peut changer.
            val vue = decouverte.trouve.value
            if (vue != null) prefs.edit().putString("adresse", json.encodeToString(vue)).apply()
            val locale = vue ?: prefs.getString("adresse", null)?.let { json.decodeFromString<Adresse>(it) }
            Distance.chemins(locale, Distance.adresse(_noeud.value?.docs?.value.orEmpty()), surWifi(), Decouverte.adressePrivee() != null, internet::chemin)
        }
        n.utiliser(_moi.value)
        _noeud.value = n
        avis.suivre(n)
        avisAlarme.suivre(n, n.lien)
        minuterie.suivre(n)
        telephonie.suivre(n)
        misesAJour.suivre(n)
        agenda.suivre(n)
        internet.suivre(n)
        sauvegarde.suivre()
        if (internet.etat.value.run { actif && !identifie }) internet.demarrer()
    }
}

/** Vrai aussi pour un Wi-Fi sans Internet, que l'appareil n'utilise pas par défaut. */
@Suppress("DEPRECATION")
private fun Context.surWifi(): Boolean = getSystemService(ConnectivityManager::class.java).run {
    allNetworks.mapNotNull(::getNetworkCapabilities).any {
        it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
}

val Context.maison get() = applicationContext as Maison

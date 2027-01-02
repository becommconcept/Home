package maison.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import maison.regles.Taches
import maison.regles.Alarme
import maison.regles.Conversation
import maison.regles.PhaseSerrure
import maison.regles.Serrure
import maison.services.Actualites
import maison.services.Autorisation
import maison.services.Bmw
import maison.services.CalendrierScolaire
import maison.services.Coffre
import maison.services.Commandes
import maison.services.Internet as InternetDirect
import maison.services.Irobot
import maison.services.Meteo
import maison.services.Ohme
import maison.services.Panne
import maison.services.Reconnexion
import maison.services.Refus
import maison.services.RobotVu
import maison.services.Service
import maison.services.ServiceActualites
import maison.services.ServiceBmw
import maison.services.ServiceConges
import maison.services.ServiceMeteo
import maison.services.ServiceOhme
import maison.services.ServiceRobot
import maison.services.ServiceSerrure
import maison.services.ServiceTondeuse
import maison.services.Welock
import maison.services.Stiga
import maison.services.retirerAncienWifi
import maison.socle.Central
import maison.socle.deType

/** Jetons chiffrés par une clé qui ne quitte pas la puce de sécurité de l'appareil. */
class CoffreAndroid(c: Context) : Coffre {
    private val prefs = c.getSharedPreferences("coffre", Context.MODE_PRIVATE)
    private val cle: SecretKey by lazy {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(NOM, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(NOM, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
            )
            generateKey()
        }
    }

    override fun lire(nom: String): String? = prefs.getString(nom, null)?.let { t ->
        // Une clé perdue après une réinitialisation revient à un compte non relié.
        runCatching {
            val o = Base64.decode(t, Base64.NO_WRAP)
            Cipher.getInstance(FORME).run { init(Cipher.DECRYPT_MODE, cle, GCMParameterSpec(128, o, 0, 12)); doFinal(o, 12, o.size - 12) }.decodeToString()
        }.getOrNull()
    }

    override fun garder(nom: String, valeur: String?) {
        if (valeur == null) { prefs.edit().remove(nom).commit(); return }
        val chiffre = Cipher.getInstance(FORME).run { init(Cipher.ENCRYPT_MODE, cle); iv + doFinal(valeur.toByteArray()) }
        prefs.edit().putString(nom, Base64.encodeToString(chiffre, Base64.NO_WRAP)).commit()
    }

    private companion object { const val NOM = "maison-coffre"; const val FORME = "AES/GCM/NoPadding" }
}

private const val MAIL_ENVOYE = "E-mail demandé. Ouvrez-le, choisissez un mot de passe, puis revenez le saisir ici. S’il n’arrive pas en quelques minutes, regardez dans les indésirables et vérifiez l’adresse."

data class EtatConnexion(val relie: Boolean = false, val attente: Boolean = false, val erreur: String? = null, val probleme: String? = null, val autorisation: Autorisation? = null, val info: String? = null, val essai: List<String>? = null)

/** Appareils et services reliés à l'écran central. Rien de ceci ne tourne sur un téléphone. */
class Connexions(app: Maison, private val central: Central, coffre: Coffre = CoffreAndroid(app)) {
    private val ohme = ServiceOhme(central, Ohme(coffre, InternetDirect, BuildConfig.OHME_CLE))
    private val bmw = ServiceBmw(central, Bmw(coffre, InternetDirect))
    private val _bmw = MutableStateFlow(EtatConnexion())
    val etatBmw: StateFlow<EtatConnexion> = _bmw.asStateFlow()
    private val portee = CoroutineScope(Dispatchers.IO)
    private val verrouBmw = Mutex()
    private var demande: Job? = null
    private val irobot = Irobot(coffre, InternetDirect)
    private val _robots = MutableStateFlow(EtatRobots())
    val etatRobots: StateFlow<EtatRobots> = _robots.asStateFlow()
    /** Un robot lent ou éteint ne retarde pas les autres. */
    private val suivis = HashMap<String, Triple<ServiceRobot, Mutex, Job>>()
    private val verrouRobots = Mutex()
    private val stiga = ServiceTondeuse(central, Stiga(coffre, InternetDirect, BuildConfig.STIGA_CLE.split('|').let { Stiga.Secrets(it[0], it.getOrElse(1) { "" }, it.getOrElse(2) { "" }) }))
    val stigaPossible get() = stiga.stiga.possible
    val raccordOhme = Raccord(ohme, { ohme.ohme.relie }, "Ohme ne répond pas. Réessayez dans quelques minutes.", { a, m -> ohme.ohme.relier(a, m) }, { ohme.ohme.motDePasseParMail(it) }) { ohme.ohme.oublier(); ohme.retirer() }
    val raccordStiga = Raccord(stiga, { stiga.stiga.relie }, "Stiga ne répond pas. Réessayez dans quelques minutes.", { a, m -> stiga.stiga.relier(a, m) }, { stiga.stiga.motDePasseParMail(it) }, { stiga.stiga.essayer() }, stiga::oublier)
    private val serrure = ServiceSerrure(central, Welock(coffre, InternetDirect, BluetoothAndroid(app)))
    val raccordSerrure = Raccord(serrure, { serrure.welock.relie }, "WELOCK ne répond pas. Réessayez dans quelques minutes.", { a, m -> serrure.welock.relier(a, m) }, defaire = serrure::oublier)
    private val meteo = ServiceMeteo(central, Meteo(InternetDirect))
    private val conges = ServiceConges(central, CalendrierScolaire(InternetDirect))
    private val actualites = ServiceActualites(central, Actualites(InternetDirect))

    init {
        portee.launch { runCatching { retirerAncienWifi(central, coffre) } }
        // Séparés : un service lent ne retarde pas l'autre.
        suivre(verrouBmw) { _bmw.value = _bmw.value.copy(relie = bmw.bmw.relie, probleme = bmw.probleme); bmw.tour() }
        suivre(Mutex()) { meteo.tour() }
        suivre(Mutex()) { conges.tour() }
        suivre(Mutex()) { actualites.tour() }
        raccordOhme.demarrer(); raccordStiga.demarrer(); raccordSerrure.demarrer()
        // Une lecture lente ne doit pas retarder une ouverture.
        portee.launch { central.docs.map { Serrure.etat(it) }.distinctUntilChanged().filter { it.phase == PhaseSerrure.DEMANDEE }.collect { runCatching { serrure.servir() } } }
        portee.launch { verrouRobots.withLock { suivreRobots() } }
        portee.launch { while (isActive) { runCatching { System.currentTimeMillis().let { Conversation.purger(central, it); Alarme.purger(central, it); Serrure.purger(central, it); java.time.LocalDate.now().let { j -> Taches.desEnfants(central, j); Taches.entretenir(central, j) }; central.fichiers.nettoyer(central.docs.value.values, it) } }; delay(3_600_000) } }
    }

    private fun suivre(verrou: Mutex, tour: () -> Unit) = portee.launch {
        while (isActive) {
            runCatching { verrou.withLock { tour() } }
            // Une demande de la maison réveille le tour sans attendre.
            withTimeoutOrNull(20_000) { central.docs.map { it.deType(Commandes.TYPE).size }.first { it > 0 } }
            delay(300)
        }
    }

    /** Compte relié avec deux saisies. */
    inner class Raccord(private val service: Service, private val relie: () -> Boolean, private val panne: String, private val lier: (String, String) -> Unit, private val mail: (String) -> Unit = {}, private val essai: () -> List<String> = { emptyList() }, private val defaire: () -> Unit) {
        private val _etat = MutableStateFlow(EtatConnexion())
        val etat: StateFlow<EtatConnexion> = _etat.asStateFlow()
        private val verrou = Mutex()

        fun demarrer() { suivre(verrou) { service.tour(); _etat.value = _etat.value.copy(relie = relie(), probleme = service.probleme) } }
        fun relier(a: String, b: String) = portee.launch {
            _etat.value = EtatConnexion(attente = true)
            val erreur = runCatching { verrou.withLock { lier(a, b); service.relire() } }.exceptionOrNull()
            _etat.value = EtatConnexion(relie(), erreur = erreur?.let { if (it is Reconnexion || it is Refus || it is Panne) "${it.message}." else panne }, probleme = service.probleme ?: erreur?.takeIf { relie() }?.message)
        }
        fun demanderMail(email: String) = portee.launch {
            _etat.value = EtatConnexion(attente = true)
            val erreur = runCatching { mail(email) }.exceptionOrNull()
            _etat.value = EtatConnexion(relie(), erreur = erreur?.let { if (it is IOException) "${it.message}." else panne }, info = MAIL_ENVOYE.takeIf { erreur == null })
        }
        fun relire() = portee.launch { _etat.value = _etat.value.copy(attente = true); verrou.withLock { service.relire() }; _etat.value = _etat.value.copy(attente = false, probleme = service.probleme) }
        fun essayer() = portee.launch { _etat.value = _etat.value.copy(attente = true, essai = null); val l = verrou.withLock { runCatching(essai).getOrElse { listOf(panne) } }; _etat.value = _etat.value.copy(attente = false, essai = l) }
        fun oublier() = portee.launch { verrou.withLock { defaire() }; _etat.value = EtatConnexion() }
    }

    private fun suivreRobots() {
        irobot.robots.filter { it.id !in suivis }.forEach { r -> val s = ServiceRobot(central, irobot, r.id); val v = Mutex(); suivis[r.id] = Triple(s, v, suivre(v) { s.tour(); noter(s) }) }
        _robots.value = _robots.value.copy(noms = irobot.robots.map { it.nom })
    }

    private fun noter(s: ServiceRobot) = _robots.update { e -> e.copy(problemes = s.probleme?.let { e.problemes + (s.id to it) } ?: (e.problemes - s.id)) }
    /** Les robots n'acceptent qu'une liaison à la fois : l'écran central se retire pendant que leur application est ouverte. */
    fun laisserRobots(duree: Long) { portee.launch { verrouRobots.withLock { suivis.values.toList() }.forEach { (s, _) -> s.laisser(duree) } } }
    fun relireRobots() = portee.launch {
        _robots.update { it.copy(attente = true) }
        verrouRobots.withLock { suivis.values.toList() }.forEach { (s, v) -> v.withLock { s.relire() }; noter(s) }
        _robots.update { it.copy(attente = false) }
    }

    fun essayerRobots() = agirRobots("Le test n’a pas pu se faire.") {
        // Le robot n'accepte qu'une liaison à la fois : la lecture en cours finit d'abord.
        val verrous = suivis.values.map { it.second }
        kotlinx.coroutines.runBlocking { verrous.forEach { it.lock() } }
        try { _robots.value.copy(attente = false, essai = irobot.essayer()) } finally { verrous.forEach { it.unlock() } }
    }

    private fun agirRobots(panne: String, faire: () -> EtatRobots) = portee.launch {
        _robots.value = _robots.value.copy(attente = true, erreur = null, info = null)
        verrouRobots.withLock {
            _robots.value = runCatching(faire).getOrElse { e -> _robots.value.copy(attente = false, erreur = if (e is Reconnexion || e is Panne || e is Refus) "${e.message}." else panne) }
            suivreRobots()
        }
    }

    fun relierRobots(email: String, motDePasse: String) = agirRobots("iRobot ne répond pas. Réessayez plus tard, ou reliez les robots sans compte.") { irobot.relier(email, motDePasse); EtatRobots(problemes = _robots.value.problemes) }
    fun mailRobots(email: String) = agirRobots("iRobot ne répond pas. Réessayez plus tard.") { irobot.motDePasseParMail(email); _robots.value.copy(attente = false, info = MAIL_ENVOYE) }
    fun chercherRobots() = agirRobots("La recherche n’a pas fonctionné. Vérifiez que l’écran central est sur le Wi-Fi.") { EtatRobots(vus = irobot.chercher(), problemes = _robots.value.problemes) }
    fun relierRobot(r: RobotVu) = agirRobots("Ce robot ne donne pas son accès directement. Utilisez le compte iRobot.") { irobot.relierDirectement(r); EtatRobots(vus = _robots.value.vus, problemes = _robots.value.problemes) }
    fun oublierRobots() = portee.launch {
        verrouRobots.withLock {
            irobot.oublier()
            suivis.values.forEach { (s, v, tache) -> tache.cancel(); v.withLock { s.oublier() } }
            suivis.clear(); _robots.value = EtatRobots()
        }
    }

    fun relierBmw(client: String) {
        demande?.cancel()
        demande = portee.launch {
            _bmw.value = EtatConnexion(attente = true)
            val erreur = runCatching {
                var a = verrouBmw.withLock { bmw.bmw.demander(client) }
                _bmw.value = EtatConnexion(autorisation = a)
                while (System.currentTimeMillis() < a.expire) {
                    delay(a.attente * 1000L)
                    // Une coupure pendant que la personne est sur la page de BMW n'annule pas la demande.
                    val (fait, suite) = try { verrouBmw.withLock { bmw.bmw.verifier(a) } } catch (e: IOException) { if (e is Reconnexion) throw e; continue }
                    if (fait) { verrouBmw.withLock { bmw.relire() }; return@runCatching null }
                    a = suite
                }
                "Le code a expiré. Recommencez."
            }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; if (it is Reconnexion || it is Refus) "${it.message}." else "BMW ne répond pas. Vérifiez l’accès à Internet de la tablette, puis réessayez." }
            _bmw.value = EtatConnexion(bmw.bmw.relie, erreur = erreur, probleme = bmw.probleme)
        }
    }

    fun relireBmw() = portee.launch { _bmw.value = _bmw.value.copy(attente = true); verrouBmw.withLock { bmw.relire() }; _bmw.value = _bmw.value.copy(attente = false, probleme = bmw.probleme) }

    fun oublierBmw() { demande?.cancel(); portee.launch { verrouBmw.withLock { bmw.bmw.oublier(); bmw.retirer() }; _bmw.value = EtatConnexion() } }
}

@Composable
fun ConnexionBmw(e: EtatConnexion, relier: (String) -> Unit, oublier: () -> Unit, relire: () -> Unit = {}) = Bloc {
    val contexte = LocalContext.current
    var client by rememberSaveable { mutableStateOf("") }
    val a = e.autorisation
    when {
        e.relie -> {
            Corps("Compte relié.")
            if (e.probleme == null) Note("BMW limite la lecture : l’état se met à jour toutes les 45 minutes.")
            else {
                Corps("Lecture de la voiture impossible : ${e.probleme}.")
                Bouton(if (e.attente) "Lecture en cours…" else "Réessayer la lecture", Modifier.fillMaxWidth(), fort = true, actif = !e.attente, clic = relire)
            }
            Bouton("Retirer le compte", Modifier.fillMaxWidth(), clic = oublier)
        }
        a != null -> {
            Corps("Ouvrez la page de BMW, connectez-vous et vérifiez ce code :")
            Texte(a.code, t(76, 34), graisse = 800)
            Bouton("Ouvrir la page de BMW", Modifier.fillMaxWidth(), fort = true) { runCatching { contexte.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.page))) } }
            Note("Depuis un autre appareil : ${a.page}")
            Bouton("Annuler", Modifier.fillMaxWidth(), clic = oublier)
        }
        else -> {
            Note("1. Sur le site My BMW, ouvrez votre voiture puis « BMW CarData ».")
            Note("2. Touchez « Créer un client CarData ». Ne touchez pas « Authentifier l’appareil ».")
            Note("3. Activez « CarData API », attendez 30 secondes, puis activez aussi « CarData Stream ». Si un bouton revient en arrière, recommencez.")
            Note("4. Attendez deux minutes, puis collez ici l’identifiant client : c’est une longue suite de chiffres et de lettres, pas votre adresse e-mail.")
            Bouton("Ouvrir le site My BMW", Modifier.fillMaxWidth()) { runCatching { contexte.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.bmw.fr/fr-fr/mybmw/vehicle-overview"))) } }
            Champ(client, { client = it }, "Identifiant client", Modifier.fillMaxWidth(), KeyboardCapitalization.None)
            if (client.isNotBlank() && !Bmw.plausible(client)) Note("L’identifiant a la forme 12345678-abcd-abcd-abcd-1234567890ab.")
            e.erreur?.let { Corps(it) }
            Bouton(if (e.attente) "Connexion…" else "Relier", Modifier.fillMaxWidth(), fort = true, actif = !e.attente && Bmw.plausible(client)) { relier(client) }
        }
    }
}

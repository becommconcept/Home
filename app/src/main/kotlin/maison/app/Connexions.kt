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
import androidx.compose.ui.text.input.ImeAction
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import maison.regles.Conversation
import maison.services.Actualites
import maison.services.Autorisation
import maison.services.Bmw
import maison.services.Coffre
import maison.services.Commandes
import maison.services.Internet as InternetDirect
import maison.services.Meteo
import maison.services.Ohme
import maison.services.Reconnexion
import maison.services.Refus
import maison.services.ServiceActualites
import maison.services.ServiceBmw
import maison.services.ServiceMeteo
import maison.services.ServiceOhme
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

data class EtatConnexion(val relie: Boolean = false, val attente: Boolean = false, val erreur: String? = null, val probleme: String? = null, val autorisation: Autorisation? = null)

/** Appareils et services reliés à l'écran central. Rien de ceci ne tourne sur un téléphone. */
class Connexions(app: Maison, private val central: Central, coffre: Coffre = CoffreAndroid(app)) {
    private val ohme = ServiceOhme(central, Ohme(coffre, InternetDirect, BuildConfig.OHME_CLE))
    private val bmw = ServiceBmw(central, Bmw(coffre, InternetDirect))
    private val _ohme = MutableStateFlow(EtatConnexion())
    val etatOhme: StateFlow<EtatConnexion> = _ohme.asStateFlow()
    private val _bmw = MutableStateFlow(EtatConnexion())
    val etatBmw: StateFlow<EtatConnexion> = _bmw.asStateFlow()
    private val portee = CoroutineScope(Dispatchers.IO)
    private val verrouOhme = Mutex()
    private val verrouBmw = Mutex()
    private var demande: Job? = null
    private val meteo = ServiceMeteo(central, Meteo(InternetDirect))
    private val actualites = ServiceActualites(central, Actualites(InternetDirect))

    init {
        // Séparés : un service lent ne retarde pas l'autre.
        suivre(verrouOhme) { _ohme.value = _ohme.value.copy(relie = ohme.ohme.relie, probleme = ohme.probleme); ohme.tour() }
        suivre(verrouBmw) { _bmw.value = _bmw.value.copy(relie = bmw.bmw.relie, probleme = bmw.probleme); bmw.tour() }
        suivre(Mutex()) { meteo.tour() }
        suivre(Mutex()) { actualites.tour() }
        portee.launch { while (isActive) { runCatching { Conversation.purger(central, System.currentTimeMillis()) }; delay(3_600_000) } }
    }

    private fun suivre(verrou: Mutex, tour: () -> Unit) = portee.launch {
        while (isActive) {
            runCatching { verrou.withLock { tour() } }
            // Une demande de la maison réveille le tour sans attendre.
            withTimeoutOrNull(20_000) { central.docs.map { it.deType(Commandes.TYPE).size }.first { it > 0 } }
            delay(300)
        }
    }

    fun relierOhme(email: String, motDePasse: String) = portee.launch {
        _ohme.value = EtatConnexion(attente = true)
        val erreur = runCatching { verrouOhme.withLock { ohme.ohme.relier(email, motDePasse); ohme.relire() } }.exceptionOrNull()
        _ohme.value = EtatConnexion(ohme.ohme.relie, erreur = erreur?.let { if (it is Reconnexion) "${it.message}." else "Ohme ne répond pas. Réessayez dans quelques minutes." })
    }

    fun oublierOhme() = portee.launch { verrouOhme.withLock { ohme.ohme.oublier(); ohme.retirer() }; _ohme.value = EtatConnexion() }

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
fun ReglagesConnexions(c: Connexions) {
    val ohme by c.etatOhme.collectAsState()
    val bmw by c.etatBmw.collectAsState()
    ConnexionOhme(ohme, { e, m -> c.relierOhme(e, m) }, { c.oublierOhme() })
    ConnexionBmw(bmw, c::relierBmw, c::oublierBmw) { c.relireBmw() }
}

@Composable
fun ConnexionOhme(e: EtatConnexion, relier: (String, String) -> Unit, oublier: () -> Unit) = Section("Borne Ohme") {
    if (e.relie) { Corps("Compte relié."); Bouton("Retirer le compte", Modifier.fillMaxWidth(), clic = oublier); return@Section }
    var email by rememberSaveable { mutableStateOf("") }
    // Volontairement non conservé si l'écran se recrée.
    var motDePasse by remember { mutableStateOf("") }
    Note("Les identifiants de votre application Ohme. Le mot de passe sert une fois et n’est pas gardé.")
    Champ(email, { email = it }, "Adresse e-mail", Modifier.fillMaxWidth(), KeyboardCapitalization.None, ImeAction.Next)
    Champ(motDePasse, { motDePasse = it }, "Mot de passe", Modifier.fillMaxWidth(), KeyboardCapitalization.None, secret = true)
    e.erreur?.let { Corps(it) }
    Bouton(if (e.attente) "Connexion…" else "Relier", Modifier.fillMaxWidth(), fort = true, actif = !e.attente && email.isNotBlank() && motDePasse.isNotEmpty()) { relier(email, motDePasse); motDePasse = "" }
}

@Composable
fun ConnexionBmw(e: EtatConnexion, relier: (String) -> Unit, oublier: () -> Unit, relire: () -> Unit = {}) = Section("Voiture BMW") {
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

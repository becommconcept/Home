package maison.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import maison.app.modules.heureDe
import maison.regles.CarnetPassages
import maison.regles.Passage
import maison.regles.Profils
import maison.services.Voisinage
import maison.socle.Central
import maison.socle.Noeud
import maison.socle.Role
import maison.socle.deType
import maison.socle.json

/** Tient l'historique sur l'écran central, et le demande depuis le téléphone d'un administrateur. */
class PassagesWifi {
    var carnet: CarnetPassages? = null
        private set
    /** Réponse de l'écran central, nulle s'il refuse. */
    private val recus = MutableSharedFlow<List<Passage>?>(extraBufferCapacity = 2)

    fun demarrer(central: Central, dossier: File, sonder: (String) -> Boolean = Voisinage::repond): Job = CoroutineScope(Dispatchers.IO).launch {
        val c = CarnetPassages(dossier, sonder = sonder).also { carnet = it }
        while (isActive) {
            // Un relevé manqué, faute de place par exemple, n'arrête pas les suivants.
            runCatching { c.relever(central.voisins(), central.docs.value.deType("profil").map { it.id }.toSet()) }
            delay(PAS)
        }
    }

    /** Vrai si ce passage concernait l'historique. Appelé hors du fil principal. */
    fun recevoir(n: Noeud, de: String, contenu: String): Boolean {
        when {
            contenu == DEMANDE -> if (n is Central) {
                val admin = Profils.admins(n.docs.value).any { it.id == n.profils.value[de] }
                val liste = carnet?.pourAdministrateur()
                n.direct(de, if (admin && liste != null) REPONSE + json.encodeToString(liste) else REFUS)
            }
            de != Central.ID -> return false
            contenu == REFUS -> recus.tryEmit(null)
            contenu.startsWith(REPONSE) -> runCatching { json.decodeFromString<List<Passage>>(contenu.substring(REPONSE.length)) }.getOrNull()?.let(recus::tryEmit)
            else -> return false
        }
        return true
    }

    /** Rend l'historique, ou la raison de son absence. */
    suspend fun demander(n: Noeud): Pair<List<Passage>?, String?> {
        val r = withTimeoutOrNull(ATTENTE) { recus.onSubscription { n.direct(Central.ID, DEMANDE) }.first() to true }
            ?: return null to "Pas de réponse. L’écran central doit être allumé et avoir la dernière version de l’application."
        return r.first to if (r.first == null) "L’écran central ne remet cet historique qu’à un administrateur." else null
    }

    private companion object {
        const val DEMANDE = "passages?"
        const val REPONSE = "passages:"
        const val REFUS = "passages!refus"
        const val PAS = 30_000L
        const val ATTENTE = 8_000L
    }
}

/** Page réservée aux administrateurs. L'écran central, commun à tous, demande le mot de passe des préférences. */
@Composable
fun HistoriqueWifi(x: Contexte) = Column(Modifier.defile(), Arrangement.spacedBy(d(20, 12))) {
    val app = LocalContext.current.applicationContext as? Maison
    if (x.role == Role.CENTRAL) {
        var ouvert by remember { mutableStateOf(false) }
        if (!ouvert && app != null) return@Column PorteMotDePasse(x, app.motDePasse) { ouvert = true }
        val carnet = app?.passages?.carnet ?: return@Column Vide("L’historique se prépare. Revenez dans un instant.")
        val liste by carnet.passages.collectAsState()
        return@Column ListePassages(x, liste)
    }
    if (Profils.admins(x.docs).none { it.id == x.moi }) return@Column Vide("Cet historique est réservé aux administrateurs.")
    val relie = LocalInterieure.current.relie
    var liste by remember { mutableStateOf<List<Passage>?>(null) }
    var souci by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(relie, app) {
        if (app == null) return@LaunchedEffect
        while (relie) { val (l, s) = app.passages.demander(x.noeud); if (l != null) liste = l; souci = s; delay(60_000) }
    }
    val l = liste
    if (l != null) return@Column ListePassages(x, l)
    Vide(if (!relie) "Écran central injoignable. L’historique est gardé sur l’écran central." else souci ?: "Lecture de l’historique…")
}

/** Les personnes présentes d'abord, puis chaque jour, du plus récent au plus ancien. */
@Composable
fun ListePassages(x: Contexte, passages: List<Passage>) {
    var qui by rememberSaveable { mutableStateOf<String?>(null) }
    var jours by rememberSaveable { mutableIntStateOf(7) }
    val connus = passages.filter { x.profil(it.profil) != null }
    // Le nom du téléphone n'aide que si la personne en a plusieurs.
    val plusieurs = connus.groupBy { it.profil }.filterValues { l -> l.map { it.appareil }.distinct().size > 1 }.keys
    val choisis = connus.filter { qui == null || it.profil == qui }.sortedByDescending { it.debut }
    val (ici, finis) = choisis.partition { it.fin == null }
    Deroulant("Personne", listOf(null) + x.profils.map { it.id }, qui, { it?.let(x::nom) ?: "Tout le monde" }, { p -> if (p == null) "Toutes les connexions" else if (connus.any { it.profil == p && it.fin == null }) "Sur le Wi-Fi en ce moment" else "Pas sur le Wi-Fi" }) { qui = it }
    if (choisis.isEmpty()) Vide("Rien pour l’instant. Chaque arrivée et chaque départ sera noté ici.")
    if (ici.isNotEmpty()) {
        Titre("Sur le Wi-Fi en ce moment")
        ici.forEach { p -> Passe(x, p, "Depuis ${if (jour(p.debut) == x.aujourdhui) heureDe(p.debut) else "${date(jour(p.debut), "EEEE d MMMM")} à ${heureDe(p.debut)}"}", x.maintenant, p.profil in plusieurs) }
    }
    val parJour = finis.groupBy { jour(it.debut) }
    parJour.entries.take(jours).forEach { (j, liste) ->
        Titre(if (j == x.aujourdhui) "Aujourd’hui" else if (j == x.aujourdhui.minusDays(1)) "Hier" else date(j, "EEEE d MMMM").replaceFirstChar { it.uppercase() })
        liste.forEach { p ->
            val fin = p.fin ?: return@forEach
            Passe(x, p, "De ${heureDe(p.debut)} à ${heureDe(fin)}${if (jour(fin) == j) "" else " le ${date(jour(fin), "EEEE d")}"}", fin, p.profil in plusieurs)
        }
    }
    if (parJour.size > jours) Bouton("Voir les jours d’avant", Modifier.fillMaxWidth()) { jours += 7 }
    Note("Heures à quelques minutes près, gardées 90 jours. Seuls les téléphones reliés à l’application sont suivis ; une absence de moins de cinq minutes n’est pas comptée.")
    Espace(20, 12)
}

@Composable
private fun Passe(x: Contexte, p: Passage, heures: String, fin: Long, telephone: Boolean) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(d(20, 12)), Alignment.CenterVertically) {
    Visage(x, p.profil, d(76, 44))
    Column(Modifier.weight(1f)) {
        Corps(x.nom(p.profil), graisse = 700)
        Note(listOfNotNull(heures, tempsPasse(fin - p.debut), p.telephone.takeIf { telephone && it.isNotEmpty() }).joinToString(" · "))
    }
}

private fun jour(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
private fun date(j: LocalDate, forme: String): String = DateTimeFormatter.ofPattern(forme, Locale.FRENCH).format(j)
private fun tempsPasse(ms: Long): String = (ms.coerceAtLeast(0) / 60_000).let { m -> if (m < 60) "$m min" else "${m / 60} h ${"%02d".format(m % 60)}" }

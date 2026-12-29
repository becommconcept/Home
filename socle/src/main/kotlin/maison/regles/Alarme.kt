package maison.regles

import java.security.MessageDigest
import kotlin.math.abs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import maison.services.Irobot
import maison.services.Service
import maison.socle.Arbitre
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.ENTRE
import maison.socle.Modif
import maison.socle.Noeud
import maison.socle.ORDRE_ARBITRE
import maison.socle.Secret
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.json
import maison.socle.nouvelId
import maison.socle.supprimer

/** `nuit` : la famille est là, donc ni caméra ni détection de mouvement. */
enum class ModeAlarme(val nom: String) { ABSENCE("Absence"), NUIT("Nuit") }

/** `SORTIE` laisse le temps de partir ; `ALERTE` : un seul indice ; `SIRENE` : deux indices différents, ou déclenchée à la main. */
enum class PhaseAlarme { COUPEE, SORTIE, ACTIVE, ALERTE, SIRENE }

enum class Indice(val nom: String) {
    MOUVEMENT("Mouvement devant la caméra"),
    BRIS("Bruit de verre brisé"),
    DEBRANCHE("Écran central débranché, ou coupure de courant"),
    DEPLACE("Écran central déplacé"),
}

@Serializable
data class ReglageAlarme(
    /** Mode silencieux : tout est détecté et noté, mais la sirène ne sonne jamais seule. */
    val essai: Boolean = true,
    /** 1 : peu sensible, 3 : très sensible. */
    val sensibilite: Int = 2,
    val camera: Boolean = true,
    val micro: Boolean = true,
)

/** État partagé. `fin` : fin de la phase en cours. `manque` : surveillances demandées mais impossibles en ce moment. */
data class EtatAlarme(
    val phase: PhaseAlarme = PhaseAlarme.COUPEE,
    val mode: ModeAlarme = ModeAlarme.ABSENCE,
    val qui: String = "",
    val depuis: Long = 0,
    val fin: Long = 0,
    val incident: String? = null,
    val premier: Long = 0,
    val vus: List<Indice> = emptyList(),
    val proposee: Long = 0,
    val manque: List<String> = emptyList(),
    val code: Boolean = false,
) {
    /** La maison semble vide : proposer d'activer l'alarme. */
    val aProposer get() = !active && proposee > DEJA
    val active get() = phase != PhaseAlarme.COUPEE
    /** La surveillance elle-même, après le délai de départ. */
    val veille get() = active && phase != PhaseAlarme.SORTIE
    /** Prochain moment où l'état change seul. */
    val echeance: Long? get() = when {
        !active || phase == PhaseAlarme.ACTIVE -> null
        phase == PhaseAlarme.ALERTE && vus.size > 1 -> minOf(fin, premier + Alarme.RETOUR)
        else -> fin
    }

    internal companion object { /** Valeur de `proposee` quand il n'y a plus lieu de proposer avant le prochain retour. */ const val DEJA = 1L }
}

/** Demande d'un appareil. Elle ne dit pas qui la fait : l'écran central le sait par la liaison. */
@Serializable
sealed interface OrdreAlarme {
    @Serializable @SerialName("activer") data class Activer(val mode: ModeAlarme) : OrdreAlarme
    /** `code` : seulement sur l'écran central, que n'importe qui peut toucher. */
    @Serializable @SerialName("couper") data class Couper(val code: String? = null) : OrdreAlarme
    @Serializable @SerialName("sirene") data object Sirene : OrdreAlarme
    /** Fait taire la sirène sans couper l'alarme. */
    @Serializable @SerialName("taire") data object Taire : OrdreAlarme
    @Serializable @SerialName("regler") data class Regler(val reglage: ReglageAlarme) : OrdreAlarme
    /** Nul pour retirer le code. */
    @Serializable @SerialName("code") data class Code(val code: String?) : OrdreAlarme
    /** Supprime un enregistrement en composant le code de l'alarme. */
    @Serializable @SerialName("effacer") data class Effacer(val incident: String, val code: String) : OrdreAlarme

    /** Administrateurs qui peuvent voir la caméra, et le téléphone de chacun. Accepté seulement de l'écran central. */
    @Serializable @SerialName("habiliter") data class Habiliter(val voyants: Map<String, String>) : OrdreAlarme
    /** Voir la caméra en direct sur ce téléphone, `appareil`. À renouveler avant la fin pour continuer. */
    @Serializable @SerialName("regarder") data class Regarder(val appareil: String) : OrdreAlarme
    @Serializable @SerialName("quitter") data class NePlusRegarder(val appareil: String) : OrdreAlarme

    /** Demandes de l'écran central à lui-même. Elles passent par le même chemin que les autres : un indice ne peut pas croiser un arrêt et relancer l'alarme. */
    sealed interface Interne : OrdreAlarme
    @Serializable @SerialName("relever") data class Relever(val indice: Indice) : Interne
    /** À envoyer à `EtatAlarme.echeance`. */
    @Serializable @SerialName("tic") data object Tic : Interne
    /** Le premier morceau de film part sans attendre la suite, au cas où l'écran central serait emporté. */
    @Serializable @SerialName("joindre") data class Joindre(val incident: String, val image: String? = null, val film: String? = null) : Interne
    /** Surveillances impossibles en ce moment, comme une caméra non autorisée. */
    @Serializable @SerialName("manque") data class Manque(val quoi: List<String>) : Interne
    /** Vrai si aucun téléphone n'est sur le réseau de la maison et qu'un au moins est relié de l'extérieur. */
    @Serializable @SerialName("dehors") data class Dehors(val oui: Boolean) : Interne
}

/** Lecture de l'alarme et demandes, depuis n'importe quel appareil. */
object Alarme {
    const val TYPE = "alarme"
    const val REGLAGE = "alarme_reglage"
    const val INCIDENT = "alarme_incident"
    const val JOURNAL = "alarme_journal"
    /** Empreinte du code. Ne quitte jamais l'écran central : quelques chiffres se retrouvent vite à partir de leur empreinte. */
    const val SECRET = "alarme_secret"
    const val ORDRE = "alarme$ORDRE_ARBITRE"
    /** Administrateurs habilités à voir la caméra. */
    const val VOYANTS = "alarme_voyants"
    /** Téléphone qui regarde la caméra en direct. */
    const val REGARD = "alarme_regard"
    val TYPES = setOf(TYPE, REGLAGE, INCIDENT, JOURNAL, SECRET, VOYANTS, REGARD, ORDRE)
    internal const val ID = "maison"

    /** Temps pour sortir après l'activation. */
    const val DEPART = 60_000L
    /** Temps laissé à qui rentre pour couper l'alarme avant la sirène. Les téléphones, eux, sont prévenus tout de suite. */
    const val RETOUR = 30_000L
    /** Sans nouvel indice, une alerte se referme. */
    const val CALME = 5 * 60_000L
    const val DUREE_SIRENE = 3 * 60_000L
    /** Une demande restée bloquée hors ligne ne doit ni couper ni activer l'alarme plus tard. */
    const val VALABLE = 2 * 60_000L
    /** Une caméra oubliée ouverte se ferme seule. */
    const val DUREE_REGARD = 5 * 60_000L
    const val GARDE_FILMS = 7 * 86_400_000L
    const val GARDE_JOURNAL = 90 * 86_400_000L
    /** Morceaux de film d'un incident, envoyés un par un. */
    const val MORCEAUX = 12

    fun etat(docs: Map<Cle, Doc>): EtatAlarme {
        val d = docs[Cle(TYPE, ID)]?.takeIf { !it.supprime } ?: return EtatAlarme()
        return EtatAlarme(
            enumValues<PhaseAlarme>().find { it.name == d.texte("phase") } ?: PhaseAlarme.COUPEE,
            enumValues<ModeAlarme>().find { it.name == d.texte("mode") } ?: ModeAlarme.ABSENCE,
            d.texte("qui"), d.nombre("depuis"), d.nombre("fin"), d.texte("incident").ifEmpty { null }, d.nombre("premier"),
            indices(d, "vus"), d.nombre("proposee"), d.liste("manque"), d.oui("code"),
        )
    }

    internal fun indices(d: Doc, champ: String) = d.liste(champ).mapNotNull { n -> Indice.entries.find { it.name == n } }

    fun reglage(docs: Map<Cle, Doc>): ReglageAlarme = docs[Cle(REGLAGE, ID)]?.champs?.get(CONTENU)?.let { runCatching { json.decodeFromJsonElement<ReglageAlarme>(it) }.getOrNull() } ?: ReglageAlarme()

    fun regards(docs: Map<Cle, Doc>, maintenant: Long): List<Doc> = docs.deType(REGARD).filter { it.nombre("fin") > maintenant }.sortedBy { it.id }
    /** Téléphone habilité de chaque administrateur habilité. */
    fun voyants(docs: Map<Cle, Doc>): Map<String, String> = docs[Cle(VOYANTS, ID)]?.champs?.get(CONTENU)?.let { runCatching { json.decodeFromJsonElement<Map<String, String>>(it) }.getOrNull() }.orEmpty()
    /** Le téléphone compte autant que la personne : un profil se choisit librement sur un téléphone, et ne prouve donc rien seul. */
    fun peutRegarder(docs: Map<Cle, Doc>, profil: String?, appareil: String) = profil != null && voyants(docs)[profil] == appareil && Profils.admins(docs).any { it.id == profil }

    /** Le plus récent d'abord. */
    fun incidents(docs: Map<Cle, Doc>): List<Doc> = docs.deType(INCIDENT).sortedByDescending { it.nombre("quand") }
    fun indicesDe(incident: Doc) = indices(incident, "indices")
    fun films(incident: Doc): List<String> = (0 until MORCEAUX).map { incident.texte("film$it") }.takeWhile { it.isNotEmpty() }
    fun journal(docs: Map<Cle, Doc>): List<Doc> = docs.deType(JOURNAL).sortedByDescending { it.nombre("quand") }

    fun demander(n: Noeud, o: OrdreAlarme, maintenant: Long) =
        n.ecrire(ORDRE, champs = arrayOf("quand" to maintenant, CONTENU to json.encodeToJsonElement(o)))

    /** À appeler de temps en temps : films effacés après une semaine, journal après trois mois. */
    fun purger(n: Noeud, maintenant: Long) {
        val docs = n.docs.value
        docs.deType(INCIDENT).filter { it.nombre("quand") < maintenant - GARDE_FILMS && it.id != etat(docs).incident }.forEach { n.supprimer(INCIDENT, it.id) }
        docs.deType(JOURNAL).filter { it.nombre("quand") < maintenant - GARDE_JOURNAL }.forEach { n.supprimer(JOURNAL, it.id) }
    }

    fun codeValable(code: String) = code.length in 4..8 && code.all { it in '0'..'9' }

    internal const val CONTENU = "contenu"
}

/** Autorité de l'alarme, sur l'écran central seulement : elle applique les demandes, reçoit les indices et décide de la sirène. */
class ArbitreAlarme(private val horloge: () -> Long = System::currentTimeMillis) : Arbitre {
    override val ordres = setOf(Alarme.ORDRE)
    override val proteges = setOf(Alarme.TYPE, Alarme.REGLAGE, Alarme.INCIDENT, Alarme.JOURNAL, Alarme.SECRET, Alarme.VOYANTS, Alarme.REGARD)
    private var faux = 0
    private var bloque = 0L

    override fun trancher(n: Noeud, central: Boolean, profil: String?, modif: Modif) {
        val maintenant = horloge()
        val qui = if (central) "" else profil ?: return
        val o = json.decodeFromJsonElement<OrdreAlarme>(modif.champs[Alarme.CONTENU] ?: return)
        val e = Alarme.etat(n.docs.value)
        val quand = Doc(modif.type, modif.id, modif.champs).nombre("quand")
        if (o is OrdreAlarme.Interne) { if (central) interne(n, o, e, maintenant); return }
        if (abs(maintenant - quand) > Alarme.VALABLE) return noter(n, "Demande arrivée trop tard, ignorée", qui)
        when (o) {
            is OrdreAlarme.Activer -> if (!e.active) {
                publier(n, EtatAlarme(PhaseAlarme.SORTIE, o.mode, qui, maintenant, maintenant + if (o.mode == ModeAlarme.ABSENCE) Alarme.DEPART else SECONDES_NUIT, code = e.code))
                noter(n, "Alarme activée, mode ${o.mode.nom.lowercase()}", qui)
            }
            is OrdreAlarme.Couper -> if (e.active) {
                if (central && e.veille && !codeBon(n, o.code, maintenant)) return
                faux = 0
                clore(n, e)
                publier(n, EtatAlarme(depuis = maintenant, qui = qui, proposee = EtatAlarme.DEJA, code = e.code))
                noter(n, "Alarme coupée", qui)
            }
            OrdreAlarme.Sirene -> if (!central && e.veille && e.phase != PhaseAlarme.SIRENE) {
                val incident = e.incident ?: ouvrir(n, emptyList(), maintenant)
                sonner(n, e.copy(incident = incident), maintenant)
                noter(n, "Sirène déclenchée à la main", qui)
            }
            OrdreAlarme.Taire -> if (!central && e.phase == PhaseAlarme.SIRENE) { clore(n, e); publier(n, reprendre(e)); noter(n, "Sirène arrêtée, l’alarme reste active", qui) }
            // Un réglage ne change pas pendant la surveillance : il suffirait sinon de tout décocher pour l'éteindre.
            is OrdreAlarme.Regler -> if (permis(n, central, profil, e) && o.reglage.sensibilite in 1..3 && o.reglage != Alarme.reglage(n.docs.value)) {
                n.ecrire(Alarme.REGLAGE, Alarme.ID, Alarme.CONTENU to json.encodeToJsonElement(o.reglage))
                noter(n, "Réglages de l’alarme changés", qui)
            }
            is OrdreAlarme.Code -> if (permis(n, central, profil, e) && (o.code == null || Alarme.codeValable(o.code))) {
                val sel = Secret.octets(16)
                n.ecrire(Alarme.SECRET, Alarme.ID, ENTRE to emptyList<String>(), "sel" to Secret.texte(sel), "empreinte" to o.code?.let { Secret.texte(empreinte(it, sel)) })
                publier(n, e.copy(code = o.code != null))
                noter(n, if (o.code == null) "Code de l’alarme retiré" else "Code de l’alarme changé", qui)
            }
            is OrdreAlarme.Habiliter -> if (central && !e.active && o.voyants != Alarme.voyants(n.docs.value)) {
                n.ecrire(Alarme.VOYANTS, Alarme.ID, Alarme.CONTENU to json.encodeToJsonElement(o.voyants))
                // Une habilitation retirée ferme aussitôt la caméra.
                Alarme.regards(n.docs.value, maintenant).filter { !Alarme.peutRegarder(n.docs.value, it.texte("qui"), it.id) }.forEach { n.ecrire(Alarme.REGARD, it.id, "fin" to 0) }
                noter(n, "Accès à la caméra en direct changé", qui)
            }
            // Une consultation de la caméra en direct n'est pas inscrite au journal.
            is OrdreAlarme.Regarder -> if (!central && Alarme.peutRegarder(n.docs.value, profil, o.appareil)) {
                n.ecrire(Alarme.REGARD, o.appareil, "qui" to qui, "fin" to maintenant + Alarme.DUREE_REGARD)
            }
            is OrdreAlarme.NePlusRegarder -> if ((n.docs.value[Cle(Alarme.REGARD, o.appareil)]?.nombre("fin") ?: 0) > 0) n.ecrire(Alarme.REGARD, o.appareil, "fin" to 0)
            // Suppression d'un enregistrement : réservée à qui compose le code de l'alarme, depuis n'importe quel appareil.
            is OrdreAlarme.Effacer -> {
                val doc = n.docs.value[Cle(Alarme.INCIDENT, o.incident)]
                if (doc != null && !doc.supprime && codeBon(n, o.code, maintenant)) {
                    faux = 0
                    n.supprimer(Alarme.INCIDENT, o.incident)
                    noter(n, "Enregistrement supprimé", qui)
                }
            }
            is OrdreAlarme.Interne -> Unit
        }
    }

    private fun permis(n: Noeud, central: Boolean, profil: String?, e: EtatAlarme) = !e.active && (central || Profils.peutConfigurer(n.docs.value, profil))

    private fun codeBon(n: Noeud, code: String?, maintenant: Long): Boolean {
        val s = n.docs.value[Cle(Alarme.SECRET, Alarme.ID)]?.takeIf { it.a("empreinte") }
        if (s == null || code == null || maintenant < bloque) return false
        if (MessageDigest.isEqual(empreinte(code, Secret.lire(s.texte("sel"))), Secret.lire(s.texte("empreinte")))) return true
        noter(n, "Code faux saisi", "")
        if (++faux >= ESSAIS) { faux = 0; bloque = maintenant + BLOCAGE; noter(n, "Cinq codes faux : saisie bloquée cinq minutes", "") }
        return false
    }

    private fun interne(n: Noeud, o: OrdreAlarme.Interne, e: EtatAlarme, maintenant: Long) = when (o) {
        is OrdreAlarme.Relever -> relever(n, o.indice, e, maintenant)
        OrdreAlarme.Tic -> tic(n, e, maintenant)
        is OrdreAlarme.Joindre -> joindre(n, o)
        is OrdreAlarme.Manque -> if (e.manque != o.quoi) {
            publier(n, e.copy(manque = o.quoi))
            if (e.active && o.quoi.isNotEmpty()) noter(n, "Surveillance incomplète : ${o.quoi.joinToString(", ")}", "")
            Unit
        } else Unit
        // La proposition n'est faite qu'une fois par absence.
        is OrdreAlarme.Dehors -> if (o.oui && !e.active && e.proposee == 0L) publier(n, e.copy(proposee = maintenant)) else if (!o.oui && e.proposee != 0L) publier(n, e.copy(proposee = 0)) else Unit
    }

    private fun relever(n: Noeud, i: Indice, e: EtatAlarme, maintenant: Long) {
        if (!e.veille || e.phase == PhaseAlarme.SIRENE || i == Indice.MOUVEMENT && (e.mode == ModeAlarme.NUIT || robotEnRoute(n.docs.value))) return
        if (e.phase == PhaseAlarme.ACTIVE) {
            publier(n, e.copy(phase = PhaseAlarme.ALERTE, incident = ouvrir(n, listOf(i), maintenant), premier = maintenant, fin = maintenant + Alarme.CALME, vus = listOf(i)))
            return noter(n, i.nom, "")
        }
        val neuf = i !in e.vus
        // Un mouvement continu ne réécrit pas l'état à chaque image.
        if (!neuf && e.fin - maintenant > Alarme.CALME - 30_000) return
        val suite = e.copy(vus = if (neuf) e.vus + i else e.vus, fin = maintenant + Alarme.CALME)
        publier(n, suite)
        if (neuf) { e.incident?.let { n.ecrire(Alarme.INCIDENT, it, "indices" to suite.vus.map { v -> v.name }) }; noter(n, i.nom, "") }
        tic(n, suite, maintenant)
    }

    /** Fin du départ, sirène à l'issue du délai de retour, retour au calme. */
    private fun tic(n: Noeud, e: EtatAlarme, maintenant: Long) {
        when {
            e.phase == PhaseAlarme.SORTIE && maintenant >= e.fin -> publier(n, reprendre(e))
            e.phase == PhaseAlarme.ALERTE && e.vus.size > 1 && maintenant >= e.premier + Alarme.RETOUR -> {
                if (!Alarme.reglage(n.docs.value).essai) { sonner(n, e, maintenant); noter(n, "Sirène déclenchée", "") }
                else {
                    e.incident?.let { n.ecrire(Alarme.INCIDENT, it, "aurait" to true) }
                    noter(n, "Mode silencieux : la sirène aurait sonné", "")
                    clore(n, e); publier(n, reprendre(e))
                }
            }
            (e.phase == PhaseAlarme.ALERTE || e.phase == PhaseAlarme.SIRENE) && maintenant >= e.fin -> { clore(n, e); publier(n, reprendre(e)) }
        }
    }

    private fun joindre(n: Noeud, o: OrdreAlarme.Joindre) {
        val d = n.docs.value[Cle(Alarme.INCIDENT, o.incident)]?.takeIf { !it.supprime } ?: return
        val rang = Alarme.films(d).size
        if (o.image != null) n.ecrire(Alarme.INCIDENT, o.incident, "image" to o.image)
        if (o.film != null && rang < Alarme.MORCEAUX) n.ecrire(Alarme.INCIDENT, o.incident, "film$rang" to o.film)
    }

    private fun robotEnRoute(docs: Map<Cle, Doc>) = docs.deType(Service.TYPE).any { it.id.startsWith("robot-") && !it.oui("retire") && it.texte("etat") in EN_ROUTE }

    private fun ouvrir(n: Noeud, indices: List<Indice>, maintenant: Long) =
        n.ecrire(Alarme.INCIDENT, nouvelId(), "quand" to maintenant, "indices" to indices.map { it.name }, "essai" to Alarme.reglage(n.docs.value).essai)

    private fun clore(n: Noeud, e: EtatAlarme) { e.incident?.let { n.ecrire(Alarme.INCIDENT, it, "fini" to true) } }

    private fun sonner(n: Noeud, e: EtatAlarme, maintenant: Long) {
        e.incident?.let { n.ecrire(Alarme.INCIDENT, it, "sirene" to true) }
        publier(n, e.copy(phase = PhaseAlarme.SIRENE, fin = maintenant + Alarme.DUREE_SIRENE))
    }

    private fun reprendre(e: EtatAlarme) = e.copy(phase = PhaseAlarme.ACTIVE, fin = 0, incident = null, premier = 0, vus = emptyList())

    private fun noter(n: Noeud, texte: String, qui: String) { n.ecrire(Alarme.JOURNAL, champs = arrayOf("quand" to horloge(), "texte" to texte, "qui" to qui)) }

    private fun publier(n: Noeud, e: EtatAlarme) {
        n.ecrire(
            Alarme.TYPE, Alarme.ID, "phase" to e.phase.name, "mode" to e.mode.name, "qui" to e.qui, "depuis" to e.depuis, "fin" to e.fin, "incident" to e.incident,
            "premier" to e.premier, "vus" to e.vus.map { it.name }, "proposee" to e.proposee, "manque" to e.manque, "code" to e.code,
        )
    }

    private companion object {
        const val SECONDES_NUIT = 10_000L
        const val ESSAIS = 5
        const val BLOCAGE = 5 * 60_000L
        val EN_ROUTE = setOf(Irobot.TRAVAIL, Irobot.RETOUR)
    }
}

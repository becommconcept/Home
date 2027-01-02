package maison.regles

import kotlin.math.abs
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import maison.socle.Arbitre
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Modif
import maison.socle.Noeud
import maison.socle.ORDRE_ARBITRE
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.json
import maison.socle.supprimer

/** `DEMANDEE` : acceptée, pas encore prise en charge. `ENVOYEE` : en cours avec la serrure. `INCERTAINE` : ordre parti, serrure muette. */
enum class PhaseSerrure { REPOS, DEMANDEE, ENVOYEE, OUVERTE, INCERTAINE, ECHEC }

data class EtatSerrure(val phase: PhaseSerrure = PhaseSerrure.REPOS, val quand: Long = 0, val qui: String = "", val motif: String = "")

/**
 * Serrure de la porte. Aucune ouverture ne part d'une donnée ordinaire, que tout téléphone peut écrire :
 * elle passe par l'arbitre, qui vérifie la personne, son téléphone et l'heure de la demande.
 */
object Serrure {
    const val TYPE = "serrure"
    const val ACCES = "serrure_acces"
    const val JOURNAL = "serrure_journal"
    const val ORDRE = "serrure$ORDRE_ARBITRE"
    /** Une demande restée bloquée hors ligne ne doit jamais ouvrir la porte plus tard. */
    const val VALABLE = 30_000L
    /** Après ce temps, l'ordre n'est plus envoyé à la serrure, même si la liaison Bluetooth finit par aboutir. */
    const val LIMITE = 45_000L
    /** La serrure reste ouverte une dizaine de secondes et n'écoute rien pendant ce temps. */
    const val REPOS = 12_000L
    /** Temps au bout duquel une ouverture n'est plus « en cours ». */
    const val REPONSE = 60_000L
    const val GARDE_JOURNAL = 90 * 86_400_000L
    internal const val ID = "maison"
    internal const val CONTENU = "contenu"

    fun etat(docs: Map<Cle, Doc>): EtatSerrure = docs[Cle(TYPE, ID)]?.takeIf { !it.supprime }?.let { d ->
        EtatSerrure(PhaseSerrure.entries.find { it.name == d.texte("phase") } ?: PhaseSerrure.REPOS, d.nombre("quand"), d.texte("qui"), d.texte("motif"))
    } ?: EtatSerrure()

    fun enCours(e: EtatSerrure, maintenant: Long) = (e.phase == PhaseSerrure.DEMANDEE || e.phase == PhaseSerrure.ENVOYEE) && maintenant - e.quand < REPONSE
    fun occupee(e: EtatSerrure, maintenant: Long) = enCours(e, maintenant) || (e.phase == PhaseSerrure.OUVERTE || e.phase == PhaseSerrure.INCERTAINE) && maintenant - e.quand < REPOS

    /** Téléphone habilité de chaque personne habilitée. */
    fun acces(docs: Map<Cle, Doc>): Map<String, String> = docs[Cle(ACCES, ID)]?.champs?.get(CONTENU)?.let { runCatching { json.decodeFromJsonElement<Map<String, String>>(it) }.getOrNull() }.orEmpty()
    fun peutOuvrir(docs: Map<Cle, Doc>, profil: String?, appareil: String) = profil != null && acces(docs)[profil] == appareil && docs.deType("profil").any { it.id == profil }

    fun ouvrir(n: Noeud, maintenant: Long) = n.ecrire(ORDRE, champs = arrayOf("faire" to "ouvrir", "quand" to maintenant))
    /** Accepté seulement de l'écran central, derrière le mot de passe de ses préférences. */
    fun habiliter(n: Noeud, acces: Map<String, String>) = n.ecrire(ORDRE, champs = arrayOf("faire" to "habiliter", CONTENU to json.encodeToJsonElement(acces)))

    fun journal(docs: Map<Cle, Doc>): List<Doc> = docs.deType(JOURNAL).sortedByDescending { it.nombre("quand") }
    fun purger(n: Noeud, maintenant: Long) = journal(n.docs.value).filter { it.nombre("quand") < maintenant - GARDE_JOURNAL }.forEach { n.supprimer(JOURNAL, it.id) }

    internal fun publier(n: Noeud, phase: PhaseSerrure, quand: Long, qui: String, motif: String? = null) { n.ecrire(TYPE, ID, "phase" to phase.name, "quand" to quand, "qui" to qui, "motif" to motif) }
    internal fun noter(n: Noeud, texte: String, qui: String, quand: Long) { n.ecrire(JOURNAL, champs = arrayOf("texte" to texte, "qui" to qui, "quand" to quand)) }
}

/** Sur l'écran central seulement. Ce qu'il accepte est exécuté une seule fois par `ServiceSerrure`. */
class ArbitreSerrure(private val horloge: () -> Long = System::currentTimeMillis) : Arbitre {
    override val ordres = setOf(Serrure.ORDRE)
    override val proteges = setOf(Serrure.TYPE, Serrure.ACCES, Serrure.JOURNAL)
    /** Un téléphone renvoie sa demande après une coupure : la porte ne s'ouvre pas deux fois. */
    private val vues = ArrayDeque<String>()

    /** Sans l'identité du téléphone, rien n'est accepté. */
    override fun trancher(n: Noeud, central: Boolean, profil: String?, modif: Modif) = Unit

    override fun trancher(n: Noeud, central: Boolean, profil: String?, appareil: String, modif: Modif) {
        if (modif.op in vues) return
        vues.addLast(modif.op); if (vues.size > 200) vues.removeFirst()
        val o = Doc(modif.type, modif.id, modif.champs)
        val maintenant = horloge()
        when (o.texte("faire")) {
            "habiliter" -> if (central) {
                val acces = json.decodeFromJsonElement<Map<String, String>>(modif.champs[Serrure.CONTENU] ?: return)
                if (acces == Serrure.acces(n.docs.value)) return
                n.ecrire(Serrure.ACCES, Serrure.ID, Serrure.CONTENU to json.encodeToJsonElement(acces))
                Serrure.noter(n, "Téléphones habilités changés", "", maintenant)
            }
            // L'écran central est à la portée de tous : il n'ouvre pas la porte.
            "ouvrir" -> if (!central) {
                val qui = profil.orEmpty()
                when {
                    !Serrure.peutOuvrir(n.docs.value, profil, appareil) -> Serrure.noter(n, "Ouverture refusée : téléphone non habilité", qui, maintenant)
                    abs(maintenant - o.nombre("quand")) > Serrure.VALABLE -> {
                        Serrure.noter(n, "Ouverture refusée : demande arrivée trop tard", qui, maintenant)
                        if (!Serrure.enCours(Serrure.etat(n.docs.value), maintenant)) Serrure.publier(n, PhaseSerrure.ECHEC, maintenant, qui, "La demande est arrivée trop tard. Refaites-la si besoin.")
                    }
                    Serrure.occupee(Serrure.etat(n.docs.value), maintenant) -> Unit
                    else -> Serrure.publier(n, PhaseSerrure.DEMANDEE, maintenant, qui)
                }
            }
        }
    }
}

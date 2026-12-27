package maison.regles

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import maison.socle.Noeud
import maison.socle.json
import maison.socle.nouvelId as creerId

/** Ce que les appareils se disent pendant un appel. Le profil Maison s'écrit "". */
@Serializable
sealed interface Signal {
    val id: String

    /** Répété tant que l'appel sonne : un téléphone qui se réveille en retard sonne quand même. `tour` change si la même personne est rappelée. */
    @Serializable @SerialName("sonne") data class Sonne(override val id: String, val tour: String, val de: String, val invites: List<String>, val video: Boolean) : Signal
    @Serializable @SerialName("rejoint") data class Rejoint(override val id: String, val profil: String) : Signal
    /** Réponse d'un participant déjà là à un nouvel arrivé. */
    @Serializable @SerialName("present") data class Present(override val id: String, val profil: String) : Signal
    @Serializable @SerialName("refuse") data class Refuse(override val id: String, val profil: String) : Signal
    @Serializable @SerialName("quitte") data class Quitte(override val id: String) : Signal
    /** Celui qui appelle renonce, ou plus personne n'est attendu. */
    @Serializable @SerialName("fin") data class Fin(override val id: String, val tour: String) : Signal
    @Serializable @SerialName("offre") data class Offre(override val id: String, val sdp: String) : Signal
    @Serializable @SerialName("reponse") data class Accord(override val id: String, val sdp: String) : Signal
    @Serializable @SerialName("chemin") data class Chemin(override val id: String, val media: String, val ligne: Int, val texte: String) : Signal
    @Serializable @SerialName("media") data class Media(override val id: String, val micro: Boolean, val camera: Boolean) : Signal
}

/** Transport de la voix et de l'image. Toutes les fonctions sont appelées sur le même fil que `Appels`. */
interface Moteur {
    fun ouvrir(appel: String)
    /** Prépare l'échange avec un participant. Un seul des deux propose : `offrir`. */
    fun ajouter(appareil: String, offrir: Boolean)
    fun recevoir(appareil: String, s: Signal)
    fun retirer(appareil: String)
    fun regler(micro: Boolean, camera: Boolean)
    fun fermer()
}

enum class Phase { SONNE, APPELLE, EN_COURS, FINI }

data class Participant(val appareil: String, val profil: String, val micro: Boolean = true, val camera: Boolean = false)

/** `invites` : personnes que cet appareil fait sonner et qui n'ont pas encore répondu. */
data class Appel(
    val id: String, val phase: Phase, val de: String, val video: Boolean,
    val participants: List<Participant> = emptyList(), val invites: List<String> = emptyList(),
    val micro: Boolean = true, val camera: Boolean = false, val depuis: Long = 0, val motif: String? = null,
) {
    val actif get() = phase == Phase.APPELLE || phase == Phase.EN_COURS
}

/**
 * Déroulement d'un appel vu d'un appareil. Chaque participant échange directement avec tous les autres ;
 * l'écran central ne fait que passer les signaux. Toutes les fonctions s'appellent sur un même fil.
 */
class Appels(
    private val noeud: Noeud,
    private val moi: () -> String?,
    private val moteur: Moteur,
    private val horloge: () -> Long,
    private val nouvelId: () -> String = ::creerId,
    /** Appel resté sans réponse ici : celui qui appelait. */
    private val manque: (de: String, video: Boolean) -> Unit = { _, _ -> },
) {
    private val _etat = MutableStateFlow<Appel?>(null)
    val etat: StateFlow<Appel?> = _etat.asStateFlow()

    /** Vrai sur un téléphone sans profil ou si les appels y sont coupés. */
    var sourd = false

    private val profil get() = moi() ?: ""
    /** Sonneries déjà traitées ici : acceptées, refusées ou finies. */
    private val clos = ArrayDeque<String>()
    private var tour = ""
    private var debutSonnerie = 0L
    private var dernierSigne = 0L
    private var dernierEnvoi = 0L
    private var fini = 0L

    fun appeler(invites: List<String>, video: Boolean, camera: Boolean = video): Boolean {
        val attendus = invites.distinct() - profil
        if (_etat.value?.actif == true) { inviter(attendus); return true }
        if (attendus.isEmpty() || _etat.value?.phase == Phase.SONNE) return false
        val id = nouvelId()
        moteur.ouvrir(id)
        _etat.value = Appel(id, Phase.APPELLE, profil, video, invites = attendus, camera = camera)
        moteur.regler(true, camera)
        sonner()
        return true
    }

    /** Fait venir d'autres personnes dans l'appel en cours. */
    fun inviter(invites: List<String>) {
        val a = _etat.value?.takeIf { it.actif } ?: return
        val suite = (a.invites + invites).distinct() - profil - a.participants.map { it.profil }.toSet()
        if (suite.isEmpty()) return
        _etat.value = a.copy(invites = suite)
        sonner()
    }

    private fun sonner() { tour = nouvelId(); debutSonnerie = horloge(); envoyerSonnerie() }

    private fun envoyerSonnerie() {
        val a = _etat.value ?: return
        dernierEnvoi = horloge()
        dire(null, Signal.Sonne(a.id, tour, profil, a.invites, a.video))
    }

    fun repondre(camera: Boolean) {
        val a = _etat.value?.takeIf { it.phase == Phase.SONNE } ?: return
        clore(tour); tour = ""
        moteur.ouvrir(a.id)
        _etat.value = a.copy(phase = Phase.EN_COURS, camera = camera, depuis = horloge())
        moteur.regler(true, camera)
        dernierSigne = horloge()
        dire(null, Signal.Rejoint(a.id, profil))
    }

    fun refuser() {
        val a = _etat.value?.takeIf { it.phase == Phase.SONNE } ?: return
        clore(tour)
        dire(null, Signal.Refuse(a.id, profil))
        _etat.value = null
    }

    fun raccrocher() {
        val a = _etat.value ?: return
        when {
            a.phase == Phase.SONNE -> refuser()
            a.actif -> terminer(null)
            else -> _etat.value = null
        }
    }

    fun regler(micro: Boolean = _etat.value?.micro ?: true, camera: Boolean = _etat.value?.camera ?: false) {
        val a = _etat.value?.takeIf { it.actif } ?: return
        _etat.value = a.copy(micro = micro, camera = camera)
        moteur.regler(micro, camera)
        dire(null, Signal.Media(a.id, micro, camera))
    }

    /** Le moteur a perdu un participant pour de bon. */
    fun perdu(appareil: String) = partir(appareil)

    fun envoyer(vers: String, s: Signal) { if (s.id == _etat.value?.id) dire(vers, s) }

    fun recevoir(de: String, contenu: String) {
        val s = runCatching { json.decodeFromString<Signal>(contenu) }.getOrNull() ?: return
        val a = _etat.value
        if (s is Signal.Sonne) return entendre(s)
        if (s.id != a?.id) return
        when (s) {
            is Signal.Fin -> if (a.phase == Phase.SONNE && s.tour == tour) sansReponse(a)
            is Signal.Rejoint -> when {
                // Répondu sur un autre appareil de la même personne.
                a.phase == Phase.SONNE && s.profil == profil -> { clore(tour); _etat.value = null }
                a.actif -> { accueillir(de, s.profil); dire(de, Signal.Present(a.id, profil)); dire(de, Signal.Media(a.id, a.micro, a.camera)) }
                else -> Unit
            }
            is Signal.Present -> if (a.phase == Phase.EN_COURS) { accueillir(de, s.profil); dire(de, Signal.Media(a.id, a.micro, a.camera)) }
            is Signal.Refuse -> when {
                a.phase == Phase.SONNE && s.profil == profil -> { clore(tour); _etat.value = null }
                a.actif && s.profil in a.invites -> { _etat.value = a.copy(invites = a.invites - s.profil); verifier(if (a.invites.size > 1) "Personne ne peut répondre" else REFUSE) }
                else -> Unit
            }
            is Signal.Quitte -> if (a.actif) partir(de)
            is Signal.Media -> if (a.actif) _etat.value = a.copy(participants = a.participants.map { if (it.appareil == de) it.copy(micro = s.micro, camera = s.camera) else it })
            is Signal.Offre, is Signal.Accord, is Signal.Chemin -> if (a.actif) moteur.recevoir(de, s)
            is Signal.Sonne -> Unit
        }
    }

    private fun entendre(s: Signal.Sonne) {
        val a = _etat.value
        if (sourd || profil !in s.invites || s.tour in clos) return
        when {
            a == null || a.phase == Phase.FINI -> {
                tour = s.tour; debutSonnerie = horloge(); dernierSigne = debutSonnerie
                _etat.value = Appel(s.id, Phase.SONNE, s.de, s.video)
            }
            a.phase == Phase.SONNE && s.tour == tour -> dernierSigne = horloge()
            a.id == s.id && a.actif -> dire(null, Signal.Rejoint(s.id, profil))
            // Déjà pris par un autre appel : la personne le saura par l'appel manqué.
            else -> { clore(s.tour); dire(null, Signal.Refuse(s.id, profil)); manque(s.de, s.video) }
        }
    }

    private fun accueillir(appareil: String, qui: String) {
        val a = _etat.value ?: return
        val nouveau = a.participants.none { it.appareil == appareil }
        _etat.value = a.copy(
            phase = Phase.EN_COURS, depuis = if (a.depuis == 0L) horloge() else a.depuis, invites = a.invites - qui,
            participants = if (nouveau) a.participants + Participant(appareil, qui) else a.participants,
        )
        // Deux arrivées simultanées se croisent : l'ordre des noms décide qui propose, sans discussion.
        if (nouveau) moteur.ajouter(appareil, offrir = noeud.appareil < appareil)
    }

    private fun partir(appareil: String) {
        val a = _etat.value?.takeIf { it.actif } ?: return
        if (a.participants.none { it.appareil == appareil }) return
        moteur.retirer(appareil)
        _etat.value = a.copy(participants = a.participants.filter { it.appareil != appareil })
        verifier("Appel terminé")
    }

    /** Seul et sans personne à attendre, l'appel s'arrête. */
    private fun verifier(motif: String) {
        val a = _etat.value ?: return
        if (a.actif && a.participants.isEmpty() && a.invites.isEmpty()) terminer(motif)
    }

    private fun terminer(motif: String?) {
        val a = _etat.value ?: return
        if (a.invites.isNotEmpty() || a.participants.isEmpty()) dire(null, Signal.Fin(a.id, tour))
        dire(null, Signal.Quitte(a.id))
        moteur.fermer()
        fini = horloge()
        _etat.value = if (motif == null) null else a.copy(phase = Phase.FINI, participants = emptyList(), invites = emptyList(), motif = motif)
    }

    private fun sansReponse(a: Appel) { clore(tour); _etat.value = null; manque(a.de, a.video) }

    /** À appeler chaque seconde tant qu'un appel existe. */
    fun battre() {
        val a = _etat.value ?: return
        val t = horloge()
        when (a.phase) {
            Phase.SONNE -> if (t - debutSonnerie > SONNERIE + REPETITION || t - dernierSigne > SILENCE) sansReponse(a)
            Phase.APPELLE, Phase.EN_COURS -> when {
                a.invites.isNotEmpty() && t - debutSonnerie >= SONNERIE -> {
                    dire(null, Signal.Fin(a.id, tour))
                    _etat.value = a.copy(invites = emptyList())
                    verifier("Pas de réponse")
                }
                a.invites.isNotEmpty() && t - dernierEnvoi >= REPETITION -> envoyerSonnerie()
                // La personne qui appelait a raccroché pendant qu'on répondait.
                a.participants.isEmpty() && a.invites.isEmpty() && t - dernierSigne > SILENCE -> terminer("Appel terminé")
            }
            Phase.FINI -> if (t - fini > 3_000) _etat.value = null
        }
    }

    private fun clore(t: String) { clos.addLast(t); if (clos.size > 50) clos.removeFirst() }

    private fun dire(vers: String?, s: Signal) = noeud.direct(vers, json.encodeToString<Signal>(s))

    companion object {
        const val MAISON = ""
        const val SONNERIE = 45_000L
        private const val REPETITION = 3_000L
        private const val SILENCE = 12_000L
        const val REFUSE = "Ne peut pas répondre"
    }
}

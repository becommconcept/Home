package maison.regles

import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable
import maison.socle.Cle
import maison.socle.Doc

/** Réglages de notification d'un téléphone. Heures en minutes depuis minuit ; `rappel` à 0 coupe les rappels. */
@Serializable
data class ReglageAvis(
    val messages: Boolean = true,
    val alertes: Boolean = true,
    val rappel: Int = 60,
    val silence: Boolean = true,
    val silenceDe: Int = 22 * 60,
    val silenceA: Int = 7 * 60,
) {
    fun enSilence(instant: Long, zone: ZoneId): Boolean {
        val m = Instant.ofEpochMilli(instant).atZone(zone).let { it.hour * 60 + it.minute }
        return silence && if (silenceDe <= silenceA) m in silenceDe until silenceA else m >= silenceDe || m < silenceA
    }

    fun rappelDu(dernier: Long, maintenant: Long, zone: ZoneId) =
        rappel > 0 && maintenant >= dernier + rappel * 60_000L && !enSilence(maintenant, zone)
}

/**
 * Messages ou alertes déjà signalés et déjà lus sur ce téléphone. On compare des identités et non des heures :
 * un message écrit hors ligne peut arriver après un message plus récent.
 */
@Serializable
data class SuiviMessages(val signales: Set<String>? = null, val lus: Set<String> = emptySet()) {
    /** Au premier passage, l'historique est considéré comme lu. */
    val vierge get() = signales == null

    fun toutLu(messages: List<Doc>) = messages.map(::identite).toSet().let { SuiviMessages(it, it) }

    /** Seule la conversation affichée est lue. */
    fun lire(messages: List<Doc>, vus: List<Doc>) = signaler(messages).let { it.copy(lus = it.lus + vus.map(::identite)) }

    fun signaler(messages: List<Doc>) = messages.map(::identite).toSet().let { SuiviMessages(it, lus intersect it) }

    fun nouveaux(messages: List<Doc>) = messages.filter { identite(it) !in signales.orEmpty() }

    fun nonLus(messages: List<Doc>) = messages.filter { identite(it) !in lus }

    companion object {
        /** Un message automatique remplacé garde son identifiant mais change d'heure : il compte comme nouveau. */
        private fun identite(m: Doc) = "${m.id}@${m.nombre("quand")}"

        /** Messages des autres, groupe et privés : ni ceux écrits par cette personne, ni l'annonce de sa propre arrivée. */
        fun recus(docs: Map<Cle, Doc>, moi: String): List<Doc> = Conversation.toutes(docs, moi)
            .filter { it.texte("auteur") != moi && !(it.oui("auto") && it.id.startsWith("arrivee-$moi-")) }
    }
}

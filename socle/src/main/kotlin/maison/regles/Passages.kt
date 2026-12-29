package maison.regles

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import maison.socle.Voisin
import maison.socle.ecrireSansRisque
import maison.socle.json

/** Temps passé par un téléphone sur le Wi-Fi de la maison. `fin` est nul tant qu'il y est. `adresse` ne quitte pas l'écran central. */
@Serializable
data class Passage(val appareil: String, val telephone: String, val profil: String, val debut: Long, val fin: Long? = null, val adresse: String? = null)

/**
 * Historique des connexions au Wi-Fi, tenu par l'écran central dans un fichier à part : il n'est pas diffusé aux téléphones avec le reste,
 * et n'est remis qu'à un administrateur qui le demande.
 * `sonder` : vrai si un appareil répond encore à cette adresse. Un téléphone endormi perd sa liaison sans avoir quitté la maison.
 */
class CarnetPassages(dossier: File, private val horloge: () -> Long = System::currentTimeMillis, private val sonder: (String) -> Boolean) {
    private val fichier = File(dossier, "passages.json")
    private val pouls = File(dossier, "passages-pouls.txt")
    private val _passages = MutableStateFlow(lire())
    val passages: StateFlow<List<Passage>> = _passages.asStateFlow()

    private val demarrage = horloge()
    /** Dernier instant où chaque téléphone a donné signe de vie, et dernier instant où il était vraiment relié. */
    private val vus = HashMap<String, Long>()
    private val relies = HashMap<String, Long>()

    init {
        // L'écran central s'est arrêté : ce qui s'est passé depuis est inconnu. Après une courte coupure, le passage continue si le téléphone revient.
        val dernier = runCatching { pouls.readText().trim().toLong() }.getOrNull()
        val suite = _passages.value.map { p ->
            if (p.fin != null) return@map p
            val vu = (dernier ?: p.debut).coerceIn(p.debut, maxOf(p.debut, demarrage))
            if (demarrage - vu > ABSENCE) p.copy(fin = vu, adresse = null) else p.also { vus[it.appareil] = vu; relies[it.appareil] = vu }
        }
        garder(suite)
    }

    /** Une panne de lecture ne doit pas empêcher l'écran central de démarrer. */
    private fun lire(): List<Passage> = if (fichier.exists()) runCatching { json.decodeFromString<List<Passage>>(fichier.readText()) }.getOrDefault(emptyList()) else emptyList()

    private fun garder(suite: List<Passage>) {
        if (suite == _passages.value) return
        fichier.ecrireSansRisque(json.encodeToString(suite))
        _passages.value = suite
    }

    /** À appeler régulièrement, hors du fil principal. `profils` : personnes de la maison ; l'historique d'une personne retirée est effacé. */
    @Synchronized
    fun relever(ici: List<Voisin>, profils: Set<String>) {
        val maintenant = horloge()
        val presents = ici.filter { it.profil in profils }.groupBy { it.appareil }.mapValues { (_, l) -> l.maxBy { it.vu } }
        val suite = _passages.value.filter { it.profil in profils && (it.fin ?: maintenant) > maintenant - GARDE }.toMutableList()
        for (i in suite.indices) {
            val p = suite[i]
            if (p.fin != null) continue
            val v = presents[p.appareil]
            if (v != null && v.profil == p.profil) {
                vus[p.appareil] = v.vu; relies[p.appareil] = v.vu
                if (v.adresse != p.adresse || v.nom != p.telephone) suite[i] = p.copy(adresse = v.adresse, telephone = v.nom)
                continue
            }
            // Le téléphone a changé de main : le passage de la première personne s'arrête là.
            if (v != null) { suite[i] = p.copy(fin = maxOf(p.debut, v.vu), adresse = null); continue }
            // Sans vraie liaison depuis longtemps, l'adresse a pu être donnée à un autre appareil.
            if (p.adresse != null && maintenant - (relies[p.appareil] ?: p.debut) < SOMMEIL && sonder(p.adresse)) { vus[p.appareil] = maintenant; continue }
            val vu = vus[p.appareil] ?: p.debut
            if (maintenant - maxOf(vu, demarrage) > ABSENCE) suite[i] = p.copy(fin = maxOf(p.debut, vu), adresse = null)
        }
        presents.values.filter { v -> suite.none { it.fin == null && it.appareil == v.appareil } }.forEach { v ->
            suite += Passage(v.appareil, v.nom, v.profil.orEmpty(), maintenant, adresse = v.adresse); vus[v.appareil] = v.vu; relies[v.appareil] = v.vu
        }
        garder(suite)
        pouls.ecrireSansRisque("$maintenant")
    }

    /** Ce qu'un administrateur reçoit sur son téléphone. */
    fun pourAdministrateur(): List<Passage> = _passages.value.map { it.copy(adresse = null) }

    companion object {
        /** Une absence plus courte, comme une box qui redémarre, ne coupe pas le passage. */
        const val ABSENCE = 5 * 60_000L
        const val GARDE = 90 * 86_400_000L
        private const val SOMMEIL = 12 * 3_600_000L
    }
}

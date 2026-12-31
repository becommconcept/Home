package maison.app.jeux.territoires

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import maison.app.Contexte
import maison.app.Note
import maison.app.R
import maison.app.d
import maison.app.jeux.commun.Choix
import maison.app.jeux.commun.JeuApp
import maison.jeux.territoires.Bataille
import maison.jeux.territoires.ConfigTerritoires
import maison.jeux.territoires.FinTerritoires
import maison.jeux.territoires.PartieTerritoires
import maison.jeux.territoires.PhaseTerritoires
import maison.jeux.territoires.RapportTerritoires
import maison.jeux.territoires.Territoires
import maison.socle.Role

/** Guerre de Territoires : la carte et les combats sur l'écran central, les ordres secrets sur les téléphones. */
object TerritoiresApp : JeuApp<PartieTerritoires>(Territoires, "Guerre de Territoires", "Ordres secrets, combats simultanés", R.drawable.ic_territoires, R.drawable.logo_territoires) {
    override val nomCourt = "Territoires"
    override val invitation = "Jouer à la Guerre de Territoires"
    override val perte = "La carte et les troupes seront effacées. Les joueurs restent inscrits."

    override fun etat(x: Contexte, p: PartieTerritoires): String {
        val moi = if (x.role == Role.CENTRAL) null else x.moi
        return when (p.phase) {
            PhaseTerritoires.SALON -> if (moi != null && moi !in p.inscrits) "Une partie vous attend" else "En attente de joueurs"
            PhaseTerritoires.ORDRES -> if (moi in p.attendus) "À vous de donner vos ordres" else "On attend ${enumerer(p.attendus.map(x::nom))}"
            PhaseTerritoires.RESOLUTION -> "Les combats du tour ${p.tour}"
            PhaseTerritoires.FINIE -> when {
                p.gagnants.isEmpty() -> "Partie nulle"
                moi != null && p.gagnants == listOf(moi) -> "Victoire, l’île est à vous"
                p.gagnants.size == 1 -> "Victoire de ${x.nom(p.gagnants[0])}"
                else -> "Égalité : ${enumerer(p.gagnants.map(x::nom))}"
            }
        }
    }

    override fun enBref(p: PartieTerritoires) = when (p.config.fin) {
        FinTerritoires.MAJORITE -> "majorité, ${p.config.tours} tours au plus"
        FinTerritoires.ELIMINATION -> "dernier en vie"
        FinTerritoires.CHRONO -> "plus grand territoire en ${p.config.minutes} min"
    }

    override fun appel(x: Contexte, p: PartieTerritoires, moi: String) = if (moi in p.attendus) "${p.version} ${p.tour}" to "Tour ${p.tour} : donnez vos ordres." else null
    override fun passer(x: Contexte, p: PartieTerritoires) = if (p.phase == PhaseTerritoires.ORDRES) "Jouer le tour sans attendre" else "Tour suivant"
    override fun depart(p: PartieTerritoires, soi: Boolean) = if (p.phase == PhaseTerritoires.SALON) super.depart(p, soi) else if (soi) "Vos secteurs deviendront neutres." else "Ses secteurs deviendront neutres."

    @Composable override fun ColumnScope.EcranCentral(x: Contexte, p: PartieTerritoires) = CarteCentrale(x, p)
    @Composable override fun ColumnScope.EcranTelephone(x: Contexte, p: PartieTerritoires) = PosteDeCommandement(x, p)

    @Composable
    internal fun Reglages(x: Contexte, p: PartieTerritoires) {
        val c = p.config
        fun regler(n: ConfigTerritoires) = Territoires.regler(x.noeud, p, n)
        Column(verticalArrangement = Arrangement.spacedBy(d(22, 14))) {
            if (p.dirige(if (x.role == Role.CENTRAL) null else x.moi)) {
                Choix("Fin de la partie", listOf("Majorité" to FinTerritoires.MAJORITE, "Dernier en vie" to FinTerritoires.ELIMINATION, "Chrono" to FinTerritoires.CHRONO), c.fin) { regler(c.copy(fin = it)) }
                if (c.fin == FinTerritoires.MAJORITE) Choix("Nombre de tours au plus", listOf(8, 12, 20).map { "$it" to it }, c.tours) { regler(c.copy(tours = it)) }
                if (c.fin == FinTerritoires.CHRONO) Choix("Durée en minutes", listOf(10, 20, 30).map { "$it" to it }, c.minutes) { regler(c.copy(minutes = it)) }
                Choix("Temps laissé aux autres après la première validation", listOf("1 min" to 60, "1 min 30" to 90, "3 min" to 180, "Sans limite" to 0), c.secondes) { regler(c.copy(secondes = it)) }
            }
            Note(when (c.fin) {
                FinTerritoires.MAJORITE -> "Gagne qui tient plus de la moitié des secteurs, ou le plus grand territoire après ${c.tours} tours."
                FinTerritoires.ELIMINATION -> "Gagne le dernier qui tient encore un secteur."
                FinTerritoires.CHRONO -> "Gagne le plus grand territoire après ${c.minutes} minutes."
            })
            Note("Chaque tour, chacun place ses renforts et donne jusqu’à ${Territoires.ORDRES} ordres en secret. Tout se joue ensuite en même temps. Pour prendre un secteur, il faut arriver plus nombreux que sa garnison ; plusieurs assaillants se battent d’abord entre eux.")
        }
    }
}

internal fun enumerer(noms: List<String>, lien: String = "et") = if (noms.size < 2) noms.joinToString() else noms.dropLast(1).joinToString() + " $lien " + noms.last()

/** Ce qui s'est passé pendant le tour, une phrase par événement. `qui` : seulement ce qui concerne ce joueur. */
internal fun recit(x: Contexte, p: PartieTerritoires, r: RapportTerritoires, qui: String? = null): List<Pair<String, String?>> = buildList {
    fun nom(j: String?) = j?.let(x::nom) ?: "garnison neutre"
    fun lieu(s: Int) = p.secteurs[s].nom
    r.elimines.forEach { add("${nom(it)} n’a plus de secteur" to it) }
    r.chocs.filter { qui == null || qui == it.joueurA || qui == it.joueurB }.forEach { c -> add("Choc entre ${lieu(c.a)} et ${lieu(c.b)} : ${nom(c.joueurA)} ${c.troupesA} contre ${nom(c.joueurB)} ${c.troupesB}" to null) }
    r.batailles.filter { qui == null || qui == it.defenseur || qui in it.assaillants }.forEach { b -> add("${lieu(b.secteur)} : ${issue(b, ::nom)}" to if (b.prise) b.maitre else b.defenseur) }
    r.soutiens.forEach { (j, s) -> if (qui == null || p.secteurs[s].maitre == qui || j == qui) add("${nom(j)} envoie ${Territoires.SOUTIEN} troupes à ${lieu(s)}" to j) }
}

private fun issue(b: Bataille, nom: (String?) -> String): String {
    val forces = b.assaillants.entries.joinToString(", ") { "${nom(it.key)} ${it.value}" }
    val melee = if (b.melee) "mêlée ($forces), " else ""
    return if (b.prise) "$melee${nom(b.maitre)} prend le secteur" + (if (b.melee) "" else ", ${b.assaillants.values.first()} contre ${b.garnison}")
    else if (b.melee) "${melee}le secteur tient" else "${nom(b.assaillants.keys.first())} échoue, ${b.assaillants.values.first()} contre ${b.garnison}"
}

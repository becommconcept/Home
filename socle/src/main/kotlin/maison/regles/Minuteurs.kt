package maison.regles

import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.supprimer

/** Minuteurs partagés. On enregistre l'heure de fin ; en pause, le temps restant. */
object Minuteurs {
    const val TYPE = "minuteur"

    /** Durées de départ courantes, à ajuster d'un geste. */
    val PLATS = listOf(
        "Œufs à la coque" to 3, "Œufs mollets" to 6, "Œufs durs" to 10, "Pâtes" to 9, "Riz" to 12,
        "Pommes de terre" to 20, "Légumes vapeur" to 15, "Quiche" to 35, "Pizza" to 12, "Gâteau" to 30, "Thé" to 4,
    )

    fun tous(docs: Map<Cle, Doc>): List<Doc> = docs.deType(TYPE).sortedWith(compareBy({ it.a("reste") }, { it.nombre("fin") }))

    fun lancer(n: Noeud, nom: String, minutes: Int, auteur: String?, maintenant: Long) =
        n.ecrire(TYPE, champs = arrayOf("nom" to nom, "duree" to minutes * 60_000L, "fin" to maintenant + minutes * 60_000L, "auteur" to auteur))

    fun reste(m: Doc, maintenant: Long): Long = if (m.a("reste")) m.nombre("reste") else m.nombre("fin") - maintenant

    fun sonne(m: Doc, maintenant: Long) = !m.a("reste") && m.nombre("fin") <= maintenant

    fun pause(n: Noeud, m: Doc, maintenant: Long) { if (!sonne(m, maintenant)) n.ecrire(TYPE, m.id, "reste" to reste(m, maintenant)) }

    fun reprendre(n: Noeud, m: Doc, maintenant: Long) { n.ecrire(TYPE, m.id, "fin" to maintenant + m.nombre("reste"), "reste" to null) }

    /** Une minute de plus, aussi quand il sonne déjà. */
    fun prolonger(n: Noeud, m: Doc, maintenant: Long) {
        if (m.a("reste")) n.ecrire(TYPE, m.id, "reste" to m.nombre("reste") + 60_000)
        else n.ecrire(TYPE, m.id, "fin" to maxOf(m.nombre("fin"), maintenant) + 60_000)
    }

    fun arreter(n: Noeud, id: String) = n.supprimer(TYPE, id)

    /** L'écran central sonne toujours ; un téléphone, seulement pour les minuteurs lancés par sa personne. */
    fun concerne(m: Doc, moi: String?) = moi == null || m.texte("auteur") == moi

    fun texte(ms: Long): String {
        val s = (ms.coerceAtLeast(0) + 999) / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }
}

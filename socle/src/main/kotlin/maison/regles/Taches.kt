package maison.regles

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire

/**
 * Une tâche revient chaque jour, chaque semaine ou tous les quinze jours. `heure` (minutes depuis minuit) la cache jusque-là.
 * `fait` retient la date où elle a été cochée. Un report déplace une seule fois : `reporteDe` est la date laissée, `reporteA` la nouvelle.
 */
object Taches {
    const val TYPE = "tache"
    const val JOUR = "jour"
    const val SEMAINE = "semaine"
    const val QUINZAINE = "quinzaine"
    private const val MINUIT = 24 * 60

    /** Les tâches d'avant la version 0.112 n'ont pas de rythme : elles sont de chaque semaine. */
    fun rythme(t: Doc) = t.texte("rythme").ifEmpty { SEMAINE }

    /** Heure d'affichage de la tâche ce jour-là, ou nul si elle n'est pas prévue. 0 : toute la journée. */
    fun le(t: Doc, date: LocalDate): Int? = when {
        t.texte("reporteA") == "$date" -> t.nombre("reporteHeure").toInt()
        prevue(t, date) && t.texte("reporteDe") != "$date" -> t.nombre("heure").toInt()
        else -> null
    }

    private fun prevue(t: Doc, date: LocalDate) = when (rythme(t)) {
        JOUR -> true
        QUINZAINE -> depart(t)?.let { Math.floorMod(ChronoUnit.DAYS.between(it, date), 14) == 0 } == true
        else -> t.nombre("jour").toInt() == date.dayOfWeek.value
    }

    private fun date(texte: String) = runCatching { LocalDate.parse(texte) }.getOrNull()
    private fun depart(t: Doc) = date(t.texte("depart"))

    fun du(docs: Map<Cle, Doc>, date: LocalDate): List<Doc> =
        docs.deType(TYPE).filter { le(it, date) != null }.sortedWith(compareBy({ le(it, date) }, { it.texte("nom").lowercase() }))

    fun faite(tache: Doc, date: LocalDate) = tache.texte("fait") == date.toString()

    /** Reste à faire aujourd'hui, heure d'affichage passée ou non. Sans `moi`, pour toute la maison ; une personne absente n'est pas attendue. */
    fun restent(docs: Map<Cle, Doc>, date: LocalDate, moi: String?): List<Doc> {
        fun la(id: String) = docs[Cle("profil", id)]?.takeIf { !it.supprime }?.let { Presences.present(docs, it, date) } != false
        if (moi != null && !la(moi)) return emptyList()
        return du(docs, date).filter { t -> !faite(t, date) && t.texte("qui").let { it.isEmpty() || if (moi != null) it == moi else la(it) } }
    }

    /** À montrer à cette minute de la journée. */
    fun aFaire(docs: Map<Cle, Doc>, date: LocalDate, minutes: Int, moi: String?) = restent(docs, date, moi).filter { le(it, date)!! <= minutes }

    /** Prochaine date où la tâche est à faire, aujourd'hui compris si elle n'est pas encore cochée. */
    fun prochaine(t: Doc, aujourdhui: LocalDate): LocalDate? {
        val reguliere = (0L..28L).map(aujourdhui::plusDays).firstOrNull { le(t, it) != null && !faite(t, it) }
        val report = report(t, aujourdhui)?.takeIf { !faite(t, it) }
        return listOfNotNull(reguliere, report).minOrNull()
    }

    /** Date où la tâche a été reportée, tant qu'elle n'est pas passée. */
    fun report(t: Doc, aujourdhui: LocalDate) = date(t.texte("reporteA"))?.takeIf { it >= aujourdhui }

    fun faire(n: Noeud, id: String, date: LocalDate, oui: Boolean) = n.ecrire(TYPE, id, "fait" to if (oui) date else null)

    /** Déplace la fois prévue le `de` ; les suivantes ne changent pas. Sans `heure`, elle garde son heure d'affichage. */
    fun reporter(n: Noeud, t: Doc, de: LocalDate, a: LocalDate, heure: Int? = null) {
        // Reportée deux fois : la date d'origine reste laissée, sinon la tâche y reviendrait.
        val laissee = if (t.texte("reporteA") == "$de" && !prevue(t, de)) t.texte("reporteDe") else "$de"
        n.ecrire(TYPE, t.id, "reporteDe" to laissee, "reporteA" to a, "reporteHeure" to (heure ?: t.nombre("heure").toInt()))
    }

    /** Dans une heure, ou nul quand la journée est trop avancée. */
    fun dansUneHeure(t: Doc, date: LocalDate, minutes: Int): Int? = le(t, date)?.let { maxOf(it, minutes) + 60 }?.takeIf { it < MINUIT }

    /** `depart` : une des dates prévues, pour une tâche tous les quinze jours. Changer le rythme ou l'heure annule un report. */
    fun garder(n: Noeud, t: Doc?, nom: String, rythme: String, jour: Int, depart: LocalDate?, heure: Int, qui: String) {
        val champs = mutableListOf<Pair<String, Any?>>(
            "nom" to nom.trim(), "rythme" to rythme, "jour" to jour, "depart" to depart?.takeIf { rythme == QUINZAINE }, "heure" to heure.takeIf { it > 0 }, "qui" to qui,
        )
        if (t == null) { n.ecrire(TYPE, champs = champs.filter { it.second != null }.toTypedArray()); return }
        val pareil = rythme(t) == rythme && t.nombre("heure").toInt() == heure && when (rythme) {
            JOUR -> true
            QUINZAINE -> depart != null && prevue(t, depart)
            else -> t.nombre("jour").toInt() == jour
        }
        if (!pareil) champs += listOf("reporteDe" to null, "reporteA" to null, "reporteHeure" to null)
        n.ecrire(TYPE, t.id, *champs.toTypedArray())
    }
}

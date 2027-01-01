package maison.regles

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.nouvelId
import maison.socle.supprimer

/**
 * Une tâche se fait une seule fois, ou revient chaque jour, chaque semaine ou tous les quinze jours. `heure` (minutes depuis minuit)
 * la cache jusque-là ; ensuite elle reste à faire, les jours suivants aussi, tant qu'elle n'est pas cochée.
 * `fait` retient la dernière date prévue qui a été faite, `faitLe` le jour où elle a été cochée, `depuis` le jour où ces dates ont été choisies.
 * Un administrateur peut lui donner un effet sur les héros de Chessy Zombies : `bonus` liste les stats qui montent pendant `bonusJours`
 * à partir de `bonusDe`, `malus` les baisse le lendemain d'une fois oubliée. Avec `valider`, `aValider` est la date cochée qui attend un administrateur.
 * `avantDepart` : à faire le jour où la personne quitte la maison, et donc due ce jour-là même si le calendrier la dit déjà absente.
 * Un report déplace une seule fois : `reporteDe` est la date laissée, `reporteA` la nouvelle.
 */
object Taches {
    const val TYPE = "tache"
    const val UNIQUE = "unique"
    const val JOUR = "jour"
    const val SEMAINE = "semaine"
    const val QUINZAINE = "quinzaine"
    const val TOUTES = "TOUTES"
    private const val JOURNEE = 86_400_000L
    private const val MINUIT = 24 * 60
    /** Une tâche ponctuelle faite est effacée après ce délai. */
    private const val GARDEE = 30L

    /** Une fois où la tâche est à faire. */
    data class Fois(val tache: Doc, val date: LocalDate, val heure: Int)

    /** Les tâches d'avant la version 0.112 n'ont pas de rythme : elles sont de chaque semaine. */
    fun rythme(t: Doc) = t.texte("rythme").ifEmpty { SEMAINE }

    /** Heure d'affichage de la tâche prévue ce jour-là, ou nul si elle ne l'est pas. 0 : toute la journée. */
    fun le(t: Doc, date: LocalDate): Int? = when {
        t.texte("reporteA") == "$date" -> t.nombre("reporteHeure").toInt()
        prevue(t, date) && t.texte("reporteDe") != "$date" -> t.nombre("heure").toInt()
        else -> null
    }

    private fun prevue(t: Doc, date: LocalDate) = when (rythme(t)) {
        UNIQUE -> depart(t) == date
        JOUR -> true
        QUINZAINE -> depart(t)?.let { Math.floorMod(ChronoUnit.DAYS.between(it, date), 14) == 0 } == true
        else -> t.nombre("jour").toInt() == date.dayOfWeek.value
    }

    private fun Doc.date(champ: String) = runCatching { LocalDate.parse(texte(champ)) }.getOrNull()
    private fun depart(t: Doc) = t.date("depart")

    /** Date d'une tâche ponctuelle, report compris. */
    fun jourUnique(t: Doc) = t.date("reporteA") ?: depart(t)

    /** Prévues ce jour-là, faites ou non. */
    fun du(docs: Map<Cle, Doc>, date: LocalDate): List<Doc> =
        docs.deType(TYPE).filter { le(it, date) != null }.sortedWith(compareBy({ le(it, date) }, { it.texte("nom").lowercase() }))

    fun faite(t: Doc, date: LocalDate) = t.date("fait")?.let { it >= date } == true

    /** Tâche ponctuelle faite : elle n'a plus de prochaine fois. */
    fun terminee(t: Doc) = rythme(t) == UNIQUE && t.date("fait") != null

    /** `t` : la tâche dont il s'agit, pour celles du jour du départ. */
    private fun la(docs: Map<Cle, Doc>, id: String, date: LocalDate, t: Doc? = null) =
        docs[Cle("profil", id)]?.takeIf { !it.supprime }?.let { Presences.present(docs, it, date) || t?.oui("avantDepart") == true && Presences.present(docs, it, date.minusDays(1)) } != false

    /** La fois à faire à cette minute : la dernière commencée, même un jour passé, si elle n'est pas faite. Plusieurs fois manquées n'en font qu'une. */
    fun ouverte(docs: Map<Cle, Doc>, t: Doc, date: LocalDate, minutes: Int): Fois? {
        if (terminee(t)) return null
        val depuis = t.date("depuis") ?: date
        val laissee = t.date("reporteDe")
        val qui = t.texte("qui")
        // Une fois tombée pendant l'absence de la personne n'est pas un retard. Une date choisie exprès, elle, reste due.
        // Une tâche d'avant le départ ne se rattrape pas : la personne n'est plus là.
        val regulieres = (1L..14L).map(date::minusDays).filter { rythme(t) != UNIQUE && !t.oui("avantDepart") && it >= depuis && (laissee == null || it > laissee) && prevue(t, it) && la(docs, qui, it, t) }
        val choisies = listOfNotNull(t.date("reporteA"), depart(t)?.takeIf { rythme(t) == UNIQUE && it != laissee }, date).filter { it <= date }
        return (regulieres + choisies).mapNotNull { d -> le(t, d)?.let { Fois(t, d, it) } }
            .filter { it.date < date || it.heure <= minutes }.maxByOrNull { it.date }?.takeIf { !faite(t, it.date) }
    }

    /** À montrer à cette minute, les plus anciennes d'abord. Sans `moi`, pour toute la maison ; une personne absente n'est pas attendue. */
    fun aFaire(docs: Map<Cle, Doc>, date: LocalDate, minutes: Int, moi: String?): List<Fois> =
        attendues(docs, date, moi).mapNotNull { ouverte(docs, it, date, minutes) }.sortedWith(compareBy({ it.date }, { it.heure }, { it.tache.texte("nom").lowercase() }))

    /** Heures d'affichage encore à venir aujourd'hui. */
    fun plusTard(docs: Map<Cle, Doc>, date: LocalDate, minutes: Int, moi: String?): List<Int> =
        attendues(docs, date, moi).filter { !faite(it, date) }.mapNotNull { le(it, date) }.filter { it > minutes }

    private fun attendues(docs: Map<Cle, Doc>, date: LocalDate, moi: String?): List<Doc> {
        return docs.deType(TYPE).filter { t -> t.texte("qui").let { q -> if (moi == null) q.isEmpty() || la(docs, q, date, t) else (q.isEmpty() || q == moi) && la(docs, moi, date, t) } }
    }

    /** Page du jour : en retard, prévues aujourd'hui, ou cochées aujourd'hui. */
    fun duJour(docs: Map<Cle, Doc>, date: LocalDate, minutes: Int): List<Doc> =
        docs.deType(TYPE).filter { !terminee(it) && le(it, date) != null || it.texte("faitLe") == "$date" || faite(it, date) && le(it, date) != null || ouverte(docs, it, date, minutes) != null }
            .sortedWith(compareBy({ ouverte(docs, it, date, minutes)?.date ?: date }, { le(it, date) ?: 0 }, { it.texte("nom").lowercase() }))

    /** Plus rien à faire aujourd'hui pour cette tâche. */
    fun cochee(docs: Map<Cle, Doc>, t: Doc, date: LocalDate, minutes: Int) = ouverte(docs, t, date, minutes) == null && (le(t, date) == null || faite(t, date))

    /** La fois à faire maintenant, sinon la suivante. */
    fun prochaine(docs: Map<Cle, Doc>, t: Doc, date: LocalDate, minutes: Int): LocalDate? {
        if (terminee(t)) return null
        ouverte(docs, t, date, minutes)?.let { return it.date }
        val choisies = listOfNotNull(t.date("reporteA"), depart(t).takeIf { rythme(t) == UNIQUE }).filter { it >= date }
        return ((0L..28L).map(date::plusDays) + choisies).filter { le(t, it) != null && !faite(t, it) }.minOrNull()
    }

    /** Date où la tâche a été reportée, tant qu'elle n'est pas passée. */
    fun report(t: Doc, aujourdhui: LocalDate) = t.date("reporteA")?.takeIf { it >= aujourdhui }

    /** Coche la fois à faire maintenant, ou celle d'aujourd'hui en avance. Décocher revient à l'état d'avant. */
    fun faire(n: Noeud, t: Doc, date: LocalDate, minutes: Int, oui: Boolean, maintenant: Long = System.currentTimeMillis()) {
        if (!oui) { n.ecrire(TYPE, t.id, "fait" to t.date("faitAvant"), "faitAvant" to null, "faitLe" to null, *effet(t, "aValider" to null, "bonusDe" to t.champs["bonusAvant"], "bonusAvant" to null)); return }
        val fois = ouverte(n.docs.value, t, date, minutes)?.date ?: date
        if (!faite(t, fois)) n.ecrire(TYPE, t.id, "fait" to fois, "faitAvant" to t.date("fait"), "faitLe" to date,
            *if (t.oui("valider")) effet(t, "aValider" to fois, "bonusAvant" to t.champs["bonusDe"]) else effet(t, "bonusDe" to maintenant, "bonusAvant" to t.champs["bonusDe"]))
    }

    /** Une tâche sans effet garde ses champs d'avant. */
    private fun effet(t: Doc, vararg champs: Pair<String, Any?>) = if (reglee(t)) arrayOf(*champs) else emptyArray()

    /** Un administrateur lui a donné un bonus, un malus ou une validation : lui seul peut alors la changer. */
    fun reglee(t: Doc) = stats(t).isNotEmpty() || t.oui("malus") || t.oui("valider")
    fun stats(t: Doc) = t.texte("bonus").split(',').filter { it.isNotBlank() }
    fun bonusJours(t: Doc) = t.nombre("bonusJours").toInt().coerceAtLeast(1)
    /** Heure où le bonus s'arrête, ou 0. */
    fun finBonus(t: Doc) = t.nombre("bonusDe").let { if (it > 0) it.toLong() + bonusJours(t) * JOURNEE else 0L }
    /** Prévue hier pour cette personne, présente, et toujours pas faite. */
    fun oubliee(docs: Map<Cle, Doc>, t: Doc, qui: String, date: LocalDate): Boolean {
        val hier = date.minusDays(1)
        return t.oui("malus") && !terminee(t) && (t.date("depuis")?.let { it <= hier } == true) && le(t, hier) != null && !faite(t, hier) && la(docs, qui, hier, t)
    }

    /** Cochées, en attente d'un administrateur. */
    fun aValider(docs: Map<Cle, Doc>) = docs.deType(TYPE).filter { it.date("aValider") != null }.sortedBy { it.texte("aValider") }
    /** Refusée, la tâche est de nouveau à faire. */
    fun valider(n: Noeud, t: Doc, oui: Boolean, maintenant: Long = System.currentTimeMillis()) {
        if (t.date("aValider") == null) return
        if (oui) n.ecrire(TYPE, t.id, "aValider" to null, "bonusDe" to maintenant, "bonusAvant" to null)
        else n.ecrire(TYPE, t.id, "aValider" to null, "fait" to t.date("faitAvant"), "faitAvant" to null, "faitLe" to null)
    }
    /** Par un administrateur. Sans stat, pas de bonus. */
    fun regler(n: Noeud, id: String, stats: List<String>, jours: Int, malus: Boolean, valider: Boolean) =
        n.ecrire(TYPE, id, "bonus" to stats.joinToString(","), "bonusJours" to jours, "malus" to malus, "valider" to valider)

    /** Déplace la fois prévue le `de` ; les suivantes ne changent pas. Sans `heure`, elle garde son heure d'affichage. */
    fun reporter(n: Noeud, t: Doc, de: LocalDate, a: LocalDate, heure: Int? = null) {
        // Reportée deux fois : la date d'origine reste laissée, sinon la tâche y reviendrait.
        val laissee = if (t.texte("reporteA") == "$de" && !prevue(t, de)) t.texte("reporteDe") else "$de"
        n.ecrire(TYPE, t.id, "reporteDe" to laissee, "reporteA" to a, "reporteHeure" to (heure ?: t.nombre("heure").toInt()))
    }

    /** Dans une heure, pour la fois prévue le `de`. Nul quand la journée est trop avancée, ou si la tâche revient déjà plus tard dans la journée. */
    fun dansUneHeure(t: Doc, de: LocalDate, date: LocalDate, minutes: Int): Int? {
        val prevue = le(t, date)
        if (de < date && prevue != null) return null
        return (maxOf(prevue ?: 0, minutes) + 60).takeIf { it < MINUIT }
    }

    /** `depart` : la date d'une tâche ponctuelle, ou une des dates prévues d'une tâche tous les quinze jours. Changer la date ou l'heure annule un report. */
    fun garder(n: Noeud, t: Doc?, nom: String, rythme: String, jour: Int, depart: LocalDate?, heure: Int, qui: String, aujourdhui: LocalDate): String {
        val champs = mutableListOf<Pair<String, Any?>>(
            "nom" to nom.trim(), "rythme" to rythme, "jour" to jour, "depart" to depart?.takeIf { rythme == QUINZAINE || rythme == UNIQUE }, "heure" to heure.takeIf { it > 0 }, "qui" to qui,
        )
        if (t == null) { val id = nouvelId(); n.ecrire(TYPE, id, *(champs + ("depuis" to aujourdhui)).filter { it.second != null }.toTypedArray()); return id }
        val memesDates = rythme(t) == rythme && when (rythme) {
            UNIQUE -> depart == jourUnique(t)
            JOUR -> true
            QUINZAINE -> depart != null && prevue(t, depart)
            else -> t.nombre("jour").toInt() == jour
        }
        if (!memesDates) champs += "depuis" to aujourdhui
        if (!memesDates && rythme == UNIQUE) champs += listOf("fait" to null, "faitAvant" to null, "faitLe" to null)
        if (!memesDates || t.nombre("heure").toInt() != heure) champs += listOf("reporteDe" to null, "reporteA" to null, "reporteHeure" to null)
        n.ecrire(TYPE, t.id, *champs.toTypedArray()); return t.id
    }

    /** Par l'écran central : une tâche d'avant ne compte ses retards qu'à partir de maintenant, et les ponctuelles faites finissent par s'effacer. */
    fun entretenir(n: Noeud, aujourdhui: LocalDate) = n.docs.value.deType(TYPE).forEach { t ->
        if (terminee(t) && (t.date("faitLe") ?: t.date("fait"))!! < aujourdhui.minusDays(GARDEE)) n.supprimer(TYPE, t.id)
        else if (t.date("depuis") == null) n.ecrire(TYPE, t.id, "depuis" to aujourdhui)
        // Les semaines de garde ont changé : la tâche suit le nouveau jour de départ.
        else if (t.oui("avantDepart") && rythme(t) == QUINZAINE) depart(n.docs.value, aujourdhui)?.takeIf { !prevue(t, it) }?.let { n.ecrire(TYPE, t.id, "depart" to it, "jour" to it.dayOfWeek.value) }
    }

    /** Prochain jour où les enfants quittent la maison, selon le calendrier de présence. */
    private fun depart(docs: Map<Cle, Doc>, date: LocalDate): LocalDate? = if (!Presences.reglee(docs)) null else
        Presences.suivantes(docs, date.minusDays(1), 6).zipWithNext().firstOrNull { (a, b) -> a.la && !b.la && b.debut >= date }?.second?.debut

    /** Par l'écran central, une seule fois par enfant : une tâche retirée ou changée ensuite ne revient pas. */
    fun desEnfants(n: Noeud, aujourdhui: LocalDate) = n.docs.value.deType("profil").filter { it.oui("enfant") }.forEach { p ->
        fun creer(quoi: String, vararg champs: Pair<String, Any?>) {
            val id = "$quoi-${p.id}"
            if (Cle(TYPE, id) !in n.docs.value) n.ecrire(TYPE, id, "qui" to p.id, "depuis" to aujourdhui, "bonus" to TOUTES, *champs)
        }
        creer("table", "nom" to "Débarrasser la table", "rythme" to JOUR, "heure" to 19 * 60, "bonusJours" to 1, "malus" to true)
        val vendredi = depart(n.docs.value, aujourdhui) ?: aujourdhui.plusDays(Math.floorMod(5 - aujourdhui.dayOfWeek.value, 7).toLong())
        creer("chambre", "nom" to "Ranger sa chambre", "rythme" to QUINZAINE, "depart" to vendredi, "jour" to vendredi.dayOfWeek.value, "bonusJours" to 14, "valider" to true, "avantDepart" to true)
    }
}

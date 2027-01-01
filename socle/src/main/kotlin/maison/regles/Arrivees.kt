package maison.regles

import java.time.LocalDate
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.supprimer

/** `motif` : pourquoi personne n'est attendu à une heure précise ce jour-là. Une heure choisie exprès pour ce jour passe avant. */
data class Arrivee(val prevue: Int?, val heure: Int?, val motif: String? = null) {
    val decalee get() = heure != null && heure != prevue
}

/**
 * Heures en minutes depuis minuit. L'heure du jour l'emporte sur l'heure habituelle du même jour de semaine.
 * Un jour neutralisé (férié, télétravail, congés) n'a pas d'heure habituelle ; celles de la semaine restent enregistrées.
 */
object Arrivees {
    const val HORAIRE = "horaire"
    const val JOUR = "arrivee"
    /** Jours neutralisés d'une personne, de `du` à `au` inclus. */
    const val NEUTRE = "neutre"
    const val TELETRAVAIL = "teletravail"
    const val CONGES = "conges"

    fun texte(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)

    fun habituelle(docs: Map<Cle, Doc>, profil: String, jour: Int): Int? = docs.minutes(HORAIRE, "$profil-$jour")

    fun du(docs: Map<Cle, Doc>, profil: String, date: LocalDate): Arrivee {
        val motif = motif(docs, profil, date)
        val prevue = if (motif == null) habituelle(docs, profil, date.dayOfWeek.value) else null
        return Arrivee(prevue, docs.minutes(JOUR, "$profil-$date") ?: prevue, motif)
    }

    /** Raison pour laquelle ce jour est neutralisé, ou nul. */
    fun motif(docs: Map<Cle, Doc>, profil: String, date: LocalDate): String? {
        periodes(docs, profil, date).firstOrNull { it.texte("du") <= "$date" }?.let { return nom(it) }
        if (feries(docs, profil)) Feries.nom(date)?.let { return it }
        if (scolaires(docs, profil)) Conges.periodes(docs).find { date in it }?.let { return it.nom }
        return "Télétravail".takeIf { date.dayOfWeek.value in teletravail(docs, profil) }
    }

    fun nom(periode: Doc) = if (periode.texte("motif") == TELETRAVAIL) "Télétravail" else "Congés"

    /** Périodes neutralisées pas encore finies, la plus proche d'abord. */
    fun periodes(docs: Map<Cle, Doc>, profil: String, depuis: LocalDate): List<Doc> =
        docs.deType(NEUTRE).filter { it.texte("qui") == profil && it.texte("au") >= "$depuis" }.sortedBy { it.texte("du") }

    private fun choix(docs: Map<Cle, Doc>, profil: String) = docs[Cle(HORAIRE, "$profil-$NEUTRE")]?.takeIf { !it.supprime }

    /** Sans réponse, les jours fériés sont neutralisés pour tous. */
    fun feries(docs: Map<Cle, Doc>, profil: String) = choix(docs, profil)?.takeIf { it.a("feries") }?.oui("feries") ?: true

    /** Sans réponse, les congés scolaires ne comptent que pour les enfants. */
    fun scolaires(docs: Map<Cle, Doc>, profil: String) =
        choix(docs, profil)?.takeIf { it.a("scolaires") }?.oui("scolaires") ?: (docs[Cle("profil", profil)]?.oui("enfant") == true)

    /** Jours de télétravail de chaque semaine, de 1 (lundi) à 7. */
    fun teletravail(docs: Map<Cle, Doc>, profil: String): Set<Int> = choix(docs, profil)?.texte("teletravail").orEmpty().mapNotNull { it.digitToIntOrNull() }.toSet()

    fun reglerFeries(n: Noeud, profil: String, oui: Boolean, aujourdhui: LocalDate) = choisir(n, profil, "feries", oui, aujourdhui)
    fun reglerScolaires(n: Noeud, profil: String, oui: Boolean, aujourdhui: LocalDate) = choisir(n, profil, "scolaires", oui, aujourdhui)
    fun reglerTeletravail(n: Noeud, profil: String, jour: Int, oui: Boolean, aujourdhui: LocalDate) =
        choisir(n, profil, "teletravail", teletravail(n.docs.value, profil).let { if (oui) it + jour else it - jour }.sorted().joinToString(""), aujourdhui)

    private fun choisir(n: Noeud, profil: String, champ: String, valeur: Any, aujourdhui: LocalDate) {
        val avant = motif(n.docs.value, profil, aujourdhui)
        n.ecrire(HORAIRE, "$profil-$NEUTRE", champ to valeur)
        if (avant == null && motif(n.docs.value, profil, aujourdhui) != null) oublierDecalages(n, profil, aujourdhui, aujourdhui)
    }

    fun neutraliser(n: Noeud, profil: String, motif: String, du: LocalDate, au: LocalDate) {
        val debut = minOf(du, au); val fin = maxOf(du, au)
        n.ecrire(NEUTRE, champs = arrayOf("qui" to profil, "motif" to motif, "du" to debut, "au" to fin))
        oublierDecalages(n, profil, debut, fin)
    }

    fun retablir(n: Noeud, periode: String) = n.supprimer(NEUTRE, periode)

    /** Un jour neutralisé après coup perd l'heure choisie avant, et le message qui l'annonçait est corrigé sans prévenir de nouveau. */
    private fun oublierDecalages(n: Noeud, profil: String, du: LocalDate, au: LocalDate) =
        n.docs.value.deType(JOUR).filter { it.id.startsWith("$profil-") && it.a("minutes") }.forEach { d ->
            val jour = d.id.removePrefix("$profil-")
            if (jour in "$du".."$au") { n.ecrire(JOUR, d.id, "minutes" to null); corriger(n, profil, jour) }
        }

    private fun corriger(n: Noeud, profil: String, jour: String) {
        val docs = n.docs.value
        val nom = docs[Cle("profil", profil)]?.texte("nom") ?: return
        val message = docs[Cle("message", "arrivee-$profil-$jour")]?.takeIf { !it.supprime } ?: return
        n.ecrire("message", message.id, "texte" to "$nom n’a plus d’heure d’arrivée prévue ce jour-là")
    }

    fun regler(n: Noeud, profil: String, jour: Int, minutes: Int?) {
        n.ecrire(HORAIRE, "$profil-$jour", "minutes" to minutes)
    }

    /** Un seul message par personne et par jour dans la conversation : il est remplacé si l'heure change encore. */
    fun decaler(n: Noeud, profil: String, nom: String, date: LocalDate, minutes: Int?, maintenant: Long) {
        val prevue = du(n.docs.value, profil, date).prevue
        n.ecrire(JOUR, "$profil-$date", "minutes" to minutes)
        val heure = minutes ?: prevue ?: return corriger(n, profil, "$date")
        val texte = when (prevue) {
            null -> "$nom arrivera à ${texte(heure)}"
            heure -> "$nom arrivera à ${texte(heure)}, comme prévu"
            else -> "$nom arrivera à ${texte(heure)} au lieu de ${texte(prevue)}"
        }
        n.ecrire("message", "arrivee-$profil-$date", "texte" to texte, "auto" to true, "quand" to maintenant)
    }

    private fun Map<Cle, Doc>.minutes(type: String, id: String): Int? =
        this[Cle(type, id)]?.takeIf { !it.supprime && "minutes" in it.champs }?.nombre("minutes")?.toInt()
}

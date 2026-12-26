package maison.regles

import java.time.LocalDate
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.ecrire

data class Arrivee(val prevue: Int?, val heure: Int?) {
    val decalee get() = heure != null && heure != prevue
}

/** Heures en minutes depuis minuit. L'heure du jour l'emporte sur l'heure habituelle du même jour de semaine. */
object Arrivees {
    const val HORAIRE = "horaire"
    const val JOUR = "arrivee"

    fun texte(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)

    fun habituelle(docs: Map<Cle, Doc>, profil: String, jour: Int): Int? = docs.minutes(HORAIRE, "$profil-$jour")

    fun du(docs: Map<Cle, Doc>, profil: String, date: LocalDate): Arrivee {
        val prevue = habituelle(docs, profil, date.dayOfWeek.value)
        return Arrivee(prevue, docs.minutes(JOUR, "$profil-$date") ?: prevue)
    }

    fun regler(n: Noeud, profil: String, jour: Int, minutes: Int?) {
        n.ecrire(HORAIRE, "$profil-$jour", "minutes" to minutes)
    }

    /** Un seul message par personne et par jour dans la conversation : il est remplacé si l'heure change encore. */
    fun decaler(n: Noeud, profil: String, nom: String, date: LocalDate, minutes: Int?, maintenant: Long) {
        val prevue = habituelle(n.docs.value, profil, date.dayOfWeek.value)
        n.ecrire(JOUR, "$profil-$date", "minutes" to minutes)
        val heure = minutes ?: prevue ?: return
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

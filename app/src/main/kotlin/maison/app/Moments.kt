package maison.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import java.time.ZoneId
import maison.app.modules.MeteoApp
import maison.app.modules.degres
import maison.regles.Agendas
import maison.regles.Arrivees
import maison.regles.Meteos
import maison.regles.Presences
import maison.regles.Repas
import maison.socle.Role

/** Moment de la journée : il change ce que l'accueil met en avant. */
enum class Moment(private val priorites: List<String>) {
    MATIN(listOf("minuteurs", "agenda", "activites", "taches", "messages", "courses")),
    JOURNEE(listOf("minuteurs", "messages", "meteo", "agenda", "courses", "taches")),
    SOIR(listOf("minuteurs", "messages", "films", "taches", "agenda")),
    NUIT(listOf("minuteurs", "messages", "recharge", "agenda"));

    fun ordonner(modules: List<ModuleApp>) = modules.sortedBy { m -> priorites.indexOf(m.module.id).let { if (it < 0) priorites.size else it } }

    companion object { fun de(heure: Int) = when (heure) { in 5..10 -> MATIN; in 11..16 -> JOURNEE; in 17..21 -> SOIR; else -> NUIT } }
}

/** Une personne et son premier rendez-vous de la journée. */
private data class Depart(val qui: String, val heure: String, val quoi: String)

private fun departs(x: Contexte): List<Depart> {
    val zone = ZoneId.systemDefault()
    val jour = Agendas.journee(x.docs, Agendas.tous(x.docs), x.aujourdhui, zone).filter { !it.entier && it.debut > x.maintenant - 15 * 60_000L }
    return x.profils.filter { Presences.present(x.docs, it, x.aujourdhui) }.mapNotNull { p -> jour.firstOrNull { p.id in it.qui }?.let { it.debut to Depart(p.id, Agendas.horaire(it, x.aujourdhui, zone).substringBefore(" –"), it.titre) } }.sortedBy { it.first }.map { it.second }
}

/** Carte du moment. `modules` : ceux qu'elle remplace. `nouveautes` : ce qu'elle montre, comme pour une tuile. */
class CarteDuMoment(val nom: String, val modules: Set<String>, val nouveautes: Set<String>, val dessin: @Composable (modifier: Modifier, ouvrir: (String) -> Unit) -> Unit) { val id get() = "moment $nom" }

/** Nulle s'il n'y a rien à en dire. */
fun duMoment(x: Contexte, modules: List<ModuleApp>, moment: Moment): CarteDuMoment? {
    val ids = modules.map { it.module.id }.toSet()
    val meteo = if ("meteo" in ids) Meteos.etat(x.docs, x.maintenant) else null
    return when (moment) {
        // L'écran central n'annonce ni la météo ni les rendez-vous ; la température y est déjà dans l'en-tête.
        Moment.MATIN -> if (x.role == Role.CENTRAL) null else {
            val d = if ("agenda" in ids) departs(x) else emptyList()
            if (d.isEmpty() && meteo == null) null
            else CarteDuMoment("Ce matin", setOfNotNull("meteo".takeIf { meteo != null }), d.map { "${x.aujourdhui} $it" }.toSet() + if (meteo != null) MeteoApp.nouveautes(x) else emptySet()) { modifier, ouvrir -> CarteMoment("Ce matin", modifier) { if (meteo != null) TempsDuJour(x, meteo, ouvrir); d.forEach { Ligne(x, it.qui, "${x.nom(it.qui)} : ${it.quoi}", it.heure) } } }
        }
        Moment.SOIR -> {
            val menu = if ("menu" in ids) Repas.du(x.docs, x.aujourdhui, "soir") else ""
            val maintenant = LocalHeures.minutes(x)
            val arrivees = if ("arrivees" !in ids) emptyList() else x.profils.filter { Presences.present(x.docs, it, x.aujourdhui) }
                .mapNotNull { p -> Arrivees.du(x.docs, p.id, x.aujourdhui).heure?.takeIf { it >= maintenant - 5 }?.let { p.id to it } }.sortedBy { it.second }
            if (menu.isEmpty() && arrivees.isEmpty()) null
            else CarteDuMoment("Ce soir", setOfNotNull("menu".takeIf { menu.isNotEmpty() }, "arrivees".takeIf { arrivees.isNotEmpty() }), arrivees.map { (qui, h) -> "${x.aujourdhui} $qui $h" }.toSet() + setOfNotNull("${x.aujourdhui} $menu".takeIf { menu.isNotEmpty() })) { modifier, ouvrir ->
                CarteMoment("Ce soir", modifier) {
                    if (menu.isNotEmpty()) Column(Modifier.toucher("Voir le menu") { ouvrir("menu") }.fillMaxWidth()) { Note("Au menu"); Texte(menu, t(46, 22), graisse = 800) }
                    arrivees.forEach { (qui, h) -> Ligne(x, qui, x.nom(qui), Arrivees.texte(h), Modifier.toucher("Voir les arrivées") { ouvrir("arrivees") }) }
                }
            }
        }
        else -> null
    }
}

private object LocalHeures { fun minutes(x: Contexte) = java.time.Instant.ofEpochMilli(x.maintenant).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute } }

@Composable
private fun CarteMoment(titre: String, modifier: Modifier, contenu: @Composable () -> Unit) = Carte(modifier.fillMaxWidth()) {
    Titre(titre)
    Column(Modifier.padding(top = d(18, 10)), Arrangement.spacedBy(d(20, 12))) { contenu() }
}

@Composable
private fun TempsDuJour(x: Contexte, e: Meteos.Etat, ouvrir: (String) -> Unit) = Row(
    Modifier.toucher("Voir la météo") { ouvrir("meteo") }.fillMaxWidth(), Arrangement.spacedBy(d(22, 12)), Alignment.CenterVertically,
) {
    IconeTemps(e.ciel, d(110, 54), LocalNuit.current)
    Column(Modifier.weight(1f)) {
        Texte("${degres(e.temperature)}, ${e.ciel.nom.lowercase()}", t(46, 22), graisse = 800)
        Note(listOfNotNull(e.jours.find { it.date == x.aujourdhui }?.let { "De ${degres(it.min)} à ${degres(it.max)}" }, MeteoApp.annonce(e)).joinToString(", "))
    }
}

@Composable
private fun Ligne(x: Contexte, qui: String, texte: String, heure: String, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth(), Arrangement.spacedBy(d(20, 12)), Alignment.CenterVertically) {
    Visage(x, qui, d(72, 40)); Corps(texte, Modifier.weight(1f), graisse = 700); Texte(heure, t(44, 21), graisse = 700)
}

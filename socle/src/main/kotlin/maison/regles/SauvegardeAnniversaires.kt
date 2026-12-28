package maison.regles

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire

/** Copie mensuelle des anniversaires dans un fichier à part, avec les copies des mois précédents. */
object SauvegardeAnniversaires {
    /** Suivi partagé : quel appareil sauvegarde, et quand il l'a fait pour la dernière fois. */
    const val TYPE = "sauvegarde"
    private const val ID = "anniversaires"
    private const val CONTENU = "anniversaires"
    const val GARDEES = 12

    @Serializable data class Ligne(val id: String, val nom: String, val jour: Int, val mois: Int, val annee: Int? = null)
    @Serializable data class Copie(val quand: Long, val anniversaires: List<Ligne>)
    /** `contenu` n'a pas de valeur par défaut : un autre fichier JSON choisi par erreur est refusé. */
    @Serializable private data class Fichier(val contenu: String, val copies: List<Copie>)

    private val format = Json { ignoreUnknownKeys = true; prettyPrint = true }

    /** La plus récente d'abord. */
    fun ecrire(copies: List<Copie>): String = format.encodeToString(Fichier(CONTENU, copies))

    /** Nul si ce n'est pas une sauvegarde de Maison, ou si elle est abîmée. */
    fun lire(texte: String): List<Copie>? = runCatching { format.decodeFromString<Fichier>(texte.removePrefix("\uFEFF")) }.getOrNull()
        ?.takeIf { it.contenu == CONTENU }?.copies
        ?.map { c -> c.copy(anniversaires = c.anniversaires.filter { it.nom.isNotBlank() && Anniversaires.valide(it.jour, it.mois, null) }) }
        ?.sortedByDescending { it.quand }

    fun lignes(docs: Map<Cle, Doc>): List<Ligne> = docs.deType(Anniversaires.TYPE).map { d ->
        Ligne(d.id, d.texte("nom"), d.nombre("jour").toInt(), d.nombre("mois").toInt(), d.nombre("annee").toInt().takeIf { it > 0 })
    }.sortedWith(compareBy({ it.mois }, { it.jour }, { it.nom.lowercase() }))

    /** Ajoute une copie. Deux copies du même mois n'en font qu'une, sauf si des anniversaires ont disparu entre-temps. */
    fun ajouter(copies: List<Copie>, nouvelle: Copie, zone: ZoneId): List<Copie> {
        fun mois(c: Copie) = Instant.ofEpochMilli(c.quand).atZone(zone).run { year to monthValue }
        val ids = nouvelle.anniversaires.map { it.id }.toSet()
        val gardees = copies.filterNot { c -> mois(c) == mois(nouvelle) && c.anniversaires.all { it.id in ids } }
        return (gardees + nouvelle).sortedByDescending { it.quand }.take(GARDEES)
    }

    fun prochaine(derniere: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(derniere).atZone(zone).toLocalDate().plusMonths(1)
    fun due(derniere: Long, maintenant: Long, zone: ZoneId) = derniere <= 0 || Instant.ofEpochMilli(maintenant).atZone(zone).toLocalDate() >= prochaine(derniere, zone)

    /** Ce qu'une importation changerait. `differents` : l'anniversaire actuel, puis ce que dit la sauvegarde. */
    data class Ecart(val absents: List<Ligne>, val differents: List<Pair<Ligne, Ligne>>, val identiques: Int)

    fun comparer(docs: Map<Cle, Doc>, copie: Copie): Ecart {
        val restants = lignes(docs).toMutableList()
        val absents = mutableListOf<Ligne>(); val differents = mutableListOf<Pair<Ligne, Ligne>>(); var identiques = 0
        fun meme(a: Ligne, b: Ligne) = Recherche.simplifier(a.nom) == Recherche.simplifier(b.nom) && a.jour == b.jour && a.mois == b.mois
        // Les identifiants d'abord : un anniversaire renommé ne doit pas être pris pour un autre.
        val (connus, autres) = copie.anniversaires.partition { l -> restants.any { it.id == l.id } }
        fun classer(actuel: Ligne, l: Ligne) { restants -= actuel; if (actuel.copy(id = l.id) == l) identiques++ else differents += actuel to l }
        connus.forEach { l -> restants.find { it.id == l.id }?.let { classer(it, l) } }
        // Un anniversaire retiré puis noté de nouveau a changé d'identifiant.
        autres.forEach { l -> restants.find { meme(it, l) }?.let { classer(it, l) } ?: absents.add(l) }
        return Ecart(absents, differents, identiques)
    }

    /** N'efface jamais rien. Un anniversaire retiré revient sous un nouvel identifiant, car une donnée supprimée le reste. */
    fun importer(n: Noeud, copie: Copie, remplacer: Boolean): Ecart = comparer(n.docs.value, copie).also { e ->
        e.absents.forEach { Anniversaires.noter(n, null, it.nom, it.jour, it.mois, it.annee) }
        if (remplacer) e.differents.forEach { (actuel, l) -> Anniversaires.noter(n, actuel.id, l.nom, l.jour, l.mois, l.annee) }
    }

    /** `appareil` : nul si aucun appareil ne sauvegarde. `quand` : nul tant que rien n'a été sauvegardé. */
    data class Suivi(val appareil: String?, val nom: String, val quand: Long?)

    fun suivi(docs: Map<Cle, Doc>): Suivi = docs[Cle(TYPE, ID)].let { d ->
        Suivi(d?.texte("appareil")?.ifEmpty { null }, d?.texte("nom").orEmpty(), d?.nombre("quand")?.takeIf { it > 0 })
    }

    fun relier(n: Noeud, nom: String) { n.ecrire(TYPE, ID, "appareil" to n.appareil, "nom" to nom) }
    fun arreter(n: Noeud) { if (suivi(n.docs.value).appareil == n.appareil) n.ecrire(TYPE, ID, "appareil" to null, "nom" to null) }
    fun fait(n: Noeud, quand: Long) { n.ecrire(TYPE, ID, "quand" to quand) }
}

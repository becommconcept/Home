package maison.regles

import maison.socle.Appareil
import maison.socle.Arbitre
import maison.socle.Central
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Fichiers
import maison.socle.Modif
import maison.socle.Noeud
import maison.socle.ORDRE_ARBITRE
import maison.socle.Paquets
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.nouvelId
import maison.socle.supprimer

/** Version proposée à la maison. `source` : appareil qui a le fichier. `prete` : l'écran central l'a reçu et vérifié. */
data class Proposition(
    val id: String, val fichier: String, val taille: Long, val code: Long, val version: String, val note: String,
    val par: String, val quand: Long, val source: String, val prete: Boolean, val refus: String?,
)

/** Version présente sur un appareil. `code` est nul pour un appareil trop ancien pour l'annoncer. */
data class Installee(val appareil: String, val nom: String, val profil: String?, val code: Long?, val version: String)

/**
 * Mises à jour de l'application. Un administrateur propose un fichier, l'écran central le garde et s'installe en premier,
 * puis la version est proposée aux téléphones : un téléphone n'est ainsi jamais en avance sur l'écran central.
 */
object MisesAJour {
    const val TYPE = "maj"
    const val ORDRE = "maj$ORDRE_ARBITRE"
    const val INSTALLEE = "installee"
    /** « Plus tard » : la fenêtre revient à la première ouverture après ce délai. */
    const val REPORT = 12 * 3_600_000L

    fun courante(docs: Map<Cle, Doc>): Proposition? = docs.deType(TYPE).maxByOrNull { it.rev }?.let {
        Proposition(
            it.id, it.texte("fichier"), it.nombre("taille"), it.nombre("code"), it.texte("version"), it.texte("note"),
            it.texte("par"), it.nombre("quand"), it.texte("source"), it.oui("prete"), it.texte("refus").ifEmpty { null },
        )
    }

    fun codeCentral(docs: Map<Cle, Doc>): Long = docs[Cle(INSTALLEE, Central.ID)]?.nombre("code") ?: 0

    /** Ce que cet appareil peut installer maintenant. */
    fun offre(docs: Map<Cle, Doc>, central: Boolean, code: Long): Proposition? =
        courante(docs)?.takeIf { it.prete && it.code > code && (central || codeCentral(docs) >= it.code) }

    fun proposer(n: Noeud, fichier: String, taille: Long, code: Long, version: String, note: String, maintenant: Long) =
        n.ecrire(ORDRE, champs = arrayOf("faire" to "proposer", "fichier" to fichier, "taille" to taille, "code" to code, "version" to version, "note" to note.trim(), "source" to n.appareil, "quand" to maintenant))

    fun retirer(n: Noeud) = n.ecrire(ORDRE, champs = arrayOf("faire" to "retirer"))

    /** L'écran central a contrôlé le fichier. `refus` : raison, si personne ne doit l'installer. */
    fun controler(n: Central, p: Proposition, refus: String?) =
        n.ecrire(TYPE, p.id, *(if (refus == null) arrayOf("prete" to true, "refus" to null) else arrayOf("prete" to false, "refus" to refus)))

    /** Chaque appareil annonce sa version, seulement quand elle change. */
    fun declarer(n: Noeud, code: Long, version: String, profil: String?) {
        val d = n.docs.value[Cle(INSTALLEE, n.appareil)]
        if (d == null || d.nombre("code") != code || d.texte("version") != version || d.texte("profil") != profil.orEmpty())
            n.ecrire(INSTALLEE, n.appareil, "code" to code, "version" to version, "profil" to profil)
    }

    /** Écran central : la liste suit les téléphones reliés, même ceux qui n'annoncent pas encore leur version. */
    fun tenirListe(n: Central, appareils: List<Appareil>) {
        val connus = n.docs.value.deType(INSTALLEE)
        appareils.forEach { a -> if (connus.none { it.id == a.id && it.texte("nom") == a.nom }) n.ecrire(INSTALLEE, a.id, "nom" to a.nom) }
        connus.filter { d -> d.id != Central.ID && appareils.none { it.id == d.id } }.forEach { n.supprimer(INSTALLEE, it.id) }
    }

    fun installees(docs: Map<Cle, Doc>): List<Installee> = docs.deType(INSTALLEE)
        .map { Installee(it.id, if (it.id == Central.ID) "Écran central" else it.texte("nom").ifEmpty { "Téléphone" }, it.texte("profil").ifEmpty { null }, it.nombre("code").takeIf { c -> c > 0 }, it.texte("version")) }
        .sortedWith(compareBy({ it.appareil != Central.ID }, { it.nom.lowercase() }, { it.appareil }))
}

/** Seul un administrateur, ou l'écran central derrière son mot de passe, propose ou retire une version. */
class ArbitreMisesAJour : Arbitre {
    override val ordres = setOf(MisesAJour.ORDRE)
    override val proteges = setOf(MisesAJour.TYPE)

    override fun trancher(n: Noeud, central: Boolean, profil: String?, modif: Modif) {
        if (!central && !Profils.peutConfigurer(n.docs.value, profil)) return
        val o = Doc(modif.type, modif.id, modif.champs)
        val anciennes = n.docs.value.deType(MisesAJour.TYPE)
        when (o.texte("faire")) {
            "proposer" -> {
                if (!Fichiers.valide(o.texte("fichier")) || o.nombre("taille") !in 1..Paquets.MAX || o.nombre("code") < MisesAJour.codeCentral(n.docs.value)) return
                n.ecrire(
                    MisesAJour.TYPE, nouvelId(), "fichier" to o.texte("fichier"), "taille" to o.nombre("taille"), "code" to o.nombre("code"), "version" to o.texte("version"),
                    "note" to o.texte("note"), "source" to o.texte("source"), "quand" to o.nombre("quand"), "par" to if (central) "" else profil.orEmpty(),
                )
            }
            "retirer" -> Unit
            else -> return
        }
        anciennes.forEach { n.supprimer(MisesAJour.TYPE, it.id) }
    }
}

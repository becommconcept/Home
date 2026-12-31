package maison.jeux.commun

import kotlin.random.Random
import maison.socle.Arbitre
import maison.socle.Cle
import maison.socle.ENTRE
import maison.socle.Modif
import maison.socle.Noeud
import maison.socle.deType
import maison.socle.ecrire
import maison.socle.json
import maison.socle.supprimer

/** Autorité d'un jeu, sur l'écran central seulement : ce qui est gardé, ce qui est montré à tous, ce qui est remis à un seul joueur. */
abstract class Arbitrage<P : Seance>(protected val jeu: Jeu<P>) : Arbitre {
    override val ordres = setOf(jeu.ordre)
    override val proteges = setOf(jeu.type, jeu.prive, jeu.secret)

    /** Remet à chaque joueur, présent ou qui vient de partir, ce qui a changé pour lui. */
    protected abstract fun distribuer(n: Noeud, avant: P?, p: P)

    /** Un identifiant déjà servi, même par une partie supprimée, est refusé : une demande tardive ne la fait pas renaître. */
    protected fun libre(n: Noeud, id: String) = id.length in 1..64 && Cle(jeu.type, id) !in n.docs.value
    protected fun codes(n: Noeud) = jeu.parties(n.docs.value).map { it.code }.toSet()

    protected fun publier(n: Noeud, avant: P?, p: P) {
        // Aucun destinataire : cette donnée reste sur l'écran central.
        n.ecrire(jeu.secret, p.id, ENTRE to emptyList<String>(), Jeu.CONTENU to jeu.enJson(p))
        // Le privé part avant le public : un téléphone ne montre jamais un résultat sans son effet.
        distribuer(n, avant, p)
        n.ecrire(jeu.type, p.id, Jeu.CONTENU to jeu.enJson(jeu.masquer(p)))
    }

    protected fun remettre(n: Noeud, partie: String, joueur: String, contenu: Any) {
        n.ecrire(jeu.prive, Jeu.clePrivee(partie, joueur), ENTRE to listOf(joueur), Jeu.CONTENU to contenu)
    }

    /** `qui` : personne qui supprime la partie, nul pour l'écran central, qui ne sait pas qui le touche. */
    protected fun effacer(n: Noeud, p: P, qui: String?, quand: Long) {
        if (qui != null && p.entamee) Scores.supprimee(n, jeu.type, p, qui, quand)
        val id = p.id
        n.docs.value.deType(jeu.prive).filter { it.id.startsWith("$id.") }.forEach { n.supprimer(jeu.prive, it.id) }
        n.supprimer(jeu.secret, id)
        n.supprimer(jeu.type, id)
    }
}

/** Arbitre des jeux bâtis sur `Salle` : vérifie qui demande, pour quelle version et quel tour, puis applique les règles du jeu. */
class ArbitreSalle<P : SeanceEnSalle, C, A, V>(
    private val regles: JeuEnSalle<P, C, A, V>, private val hasard: Random = Random.Default, private val horloge: () -> Long = System::currentTimeMillis,
) : Arbitrage<P>(regles) {
    override fun trancher(n: Noeud, central: Boolean, profil: String?, modif: Modif) {
        val d = json.decodeFromJsonElement(Demande.serializer(), modif.champs[Jeu.CONTENU] ?: return)
        // Un téléphone sans profil n'est personne.
        if (!central && profil == null) return
        val qui = if (central) null else profil
        if (d is Demande.Creer) {
            val config = regles.lireConfig(d.config)
            if (!libre(n, d.partie) || jeu.enAttente(n.docs.value, qui) != null || !regles.reglagesValables(config)) return
            val salle = Salle(d.partie, Seance.nouveauCode(codes(n), hasard), qui, horloge(), joueurs = listOfNotNull(qui))
            return publier(n, null, regles.nouvelle(salle, config))
        }
        val p = regles.complete(n.docs.value, d.partie) ?: return
        // Une seule partie à la fois entre les mêmes joueurs.
        if ((d is Demande.Lancer || d is Demande.Recommencer) && jeu.jumelle(n.docs.value, p) != null) return
        // Une action impossible est sans effet : les écrans ne la proposent pas.
        val suite = try { appliquer(p, d, qui) } catch (_: RegleJeu) { return }
        if (suite == null) effacer(n, p, qui, horloge()) else if (suite != p) {
            if (d is Demande.Recommencer) Votes.ouvrir(n, jeu.type, p, qui, horloge())
            publier(n, p, suite)
        }
    }

    /** Rend la partie inchangée pour une demande tardive ou non permise, nul pour la supprimer. */
    private fun appliquer(p: P, d: Demande, qui: String?): P? {
        val dirige = p.dirige(qui); val salon = p.etape == Etape.SALON
        val quand = horloge()
        return when (d) {
            is Demande.Creer -> p
            is Demande.Regler -> if (dirige && salon) regles.lireConfig(d.config).let { if (regles.reglagesValables(it)) regles.nouvelle(p.salle, it) else p } else p
            is Demande.Rejoindre -> if (qui != null && salon) regles.nouvelle(p.salle.rejoindre(qui), regles.reglages(p)) else p
            is Demande.Lancer -> if (p.peutLancer(qui) && salon && d.version == p.version && p.inscrits.size >= Seance.MIN) relancer(p, quand) else p
            is Demande.Recommencer -> if (d.version == p.version && p.peutRecommencer(qui)) relancer(p, quand) else p
            is Demande.Supprimer -> if (p.peutSupprimer(qui)) null else p
            is Demande.Quitter -> {
                val partant = d.qui ?: qui
                if (d.version != p.version || !p.joue(partant) || partant != qui && !dirige) p else quitter(p, partant!!, quand)
            }
            is Demande.Jouer -> if (d.version == p.version && d.coup == p.coup && p.etape == Etape.EN_COURS && p.joue(qui)) regles.jouer(p, qui!!, regles.lireAction(d.action), quand, hasard) else p
            is Demande.Passer -> if (dirige && d.version == p.version && d.coup == p.coup && p.etape == Etape.EN_COURS) regles.avancer(p, quand, hasard) else p
            is Demande.Echeance -> if (qui == null && p.etape == Etape.EN_COURS && p.echeance.let { it != null && quand >= it }) regles.sonner(p, quand, hasard) else p
        }
    }

    /** Tout est reconstruit à partir de la salle et des réglages : rien de la manche passée ne peut rester. */
    private fun relancer(p: P, quand: Long): P {
        val neuve = regles.nouvelle(p.salle.recommencer(), regles.reglages(p))
        return if (neuve.inscrits.size < Seance.MIN) neuve else regles.commencer(neuve, quand, hasard)
    }

    /** Nul quand plus personne ne reste dans le salon d'une partie créée par un téléphone. */
    private fun quitter(p: P, qui: String, quand: Long): P? = when (p.etape) {
        Etape.FINIE -> p
        Etape.SALON -> p.salle.quitter(qui, false).let { s -> if (s.joueurs.isEmpty() && s.createur != null) null else regles.nouvelle(s, regles.reglages(p)) }
        Etape.EN_COURS -> regles.partir(p, p.salle.quitter(qui, true), qui, quand, hasard)
    }

    override fun distribuer(n: Noeud, avant: P?, p: P) {
        val connus = n.docs.value
        (avant?.inscrits.orEmpty() + p.inscrits).distinct().forEach { j ->
            val vue = regles.vueEnJson(p, j)
            if (connus[Cle(jeu.prive, Jeu.clePrivee(p.id, j))]?.champs?.get(Jeu.CONTENU) != vue) remettre(n, p.id, j, vue)
        }
    }
}

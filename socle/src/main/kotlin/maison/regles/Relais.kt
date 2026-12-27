package maison.regles

import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.ecrire

/** Accès au relais des appels de l'écran central, pour un téléphone hors de la maison. */
data class Relais(val port: Int, val mot: String) {
    companion object {
        private const val TYPE = "reseau"
        private const val ID = "relais"

        fun lire(docs: Map<Cle, Doc>): Relais? = docs[Cle(TYPE, ID)]?.let { Relais(it.nombre("port").toInt(), it.texte("mot")) }?.takeIf { it.port > 0 && it.mot.length >= 16 }

        fun publier(n: Noeud, r: Relais) { if (lire(n.docs.value) != r) n.ecrire(TYPE, ID, "port" to r.port, "mot" to r.mot) }
    }
}

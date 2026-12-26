package maison.regles

import maison.socle.Adresse
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.ecrire

/**
 * Accès hors du Wi-Fi par un réseau privé qui relie l'écran central aux téléphones.
 * L'écran central partage son adresse privée comme une donnée ordinaire : le téléphone la connaît avant de partir.
 */
object Distance {
    private const val TYPE = "reseau"
    private val CLE = Cle(TYPE, "central")

    /** 100.64.0.0/10, plage des réseaux privés de Tailscale. */
    fun privee(ip: String): Boolean {
        val o = ip.split('.').mapNotNull(String::toIntOrNull)
        return o.size == 4 && o[0] == 100 && o[1] in 64..127
    }

    fun publier(n: Noeud, ip: String, port: Int) {
        if (adresse(n.docs.value) != Adresse(ip, port)) n.ecrire(TYPE, CLE.id, "ip" to ip, "port" to port)
    }

    fun adresse(docs: Map<Cle, Doc>): Adresse? =
        docs[CLE]?.takeIf { privee(it.texte("ip")) }?.let { Adresse(it.texte("ip"), it.nombre("port").toInt()) }

    /**
     * Le réseau local d'abord, puis l'accès intégré, puis un VPN s'il est actif sur le téléphone.
     * Chaque chemin n'est préparé que si le précédent a échoué.
     */
    fun chemins(locale: Adresse?, distante: Adresse?, wifi: Boolean, vpn: Boolean, integre: (Adresse) -> Adresse?): Iterable<Adresse> = sequence {
        if (locale != null && wifi && !privee(locale.hote)) yield(locale)
        if (distante != null) integre(distante)?.let { yield(it) }
        if (vpn) listOfNotNull(locale?.takeIf { privee(it.hote) }, distante).distinct().forEach { yield(it) }
    }.asIterable()
}

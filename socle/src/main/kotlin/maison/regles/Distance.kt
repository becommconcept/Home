package maison.regles

import maison.socle.Adresse
import maison.socle.Cle
import maison.socle.Doc
import maison.socle.Noeud
import maison.socle.ecrire

/**
 * Accès hors du Wi-Fi par un réseau privé (VPN) installé sur l'écran central et le téléphone.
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

    /** Le réseau local d'abord ; rien n'est tenté sur un réseau qui ne peut pas mener à l'écran central. */
    fun chemins(locale: Adresse?, distante: Adresse?, wifi: Boolean, vpn: Boolean): List<Adresse> =
        listOfNotNull(locale?.takeIf { wifi && !privee(it.hote) || vpn && privee(it.hote) }, distante?.takeIf { vpn }).distinct()
}

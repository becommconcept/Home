package maison.regles

import java.time.LocalDate

/** Saint ou fête du jour, d'après le calendrier français courant. Les fêtes mobiles, comme Pâques, n'y sont pas. */
object Saints {
    /** Un mois par ligne. Devant un nom : `*` pour une sainte, `+` pour plusieurs saints, `=` pour un texte à garder tel quel. */
    private val MOIS = listOf(
        "=Jour de l’An,Basile,*Geneviève,Odilon,Édouard,Mélaine,Raymond,Lucien,*Alix,Guillaume,Paulin,*Tatiana,*Yvette,*Nina,Rémi,Marcel,*Roseline,*Prisca,Marius,Sébastien,*Agnès,Vincent,Barnard,François de Sales,=Conversion de saint Paul,*Paule,*Angèle,Thomas d’Aquin,Gildas,*Martine,*Marcelle",
        "*Ella,=Présentation du Seigneur,Blaise,*Véronique,*Agathe,Gaston,*Eugénie,*Jacqueline,*Apolline,Arnaud,=Notre-Dame de Lourdes,Félix,*Béatrice,Valentin,Claude,*Julienne,Alexis,*Bernadette,Gabin,*Aimée,Pierre Damien,*Isabelle,Lazare,Modeste,Roméo,Nestor,*Honorine,Romain,Auguste",
        "Aubin,Charles le Bon,Guénolé,Casimir,*Olive,*Colette,*Félicité,Jean de Dieu,*Françoise,Vivien,*Rosine,*Justine,Rodrigue,*Mathilde,*Louise,*Bénédicte,Patrice,Cyrille,Joseph,Herbert,*Clémence,*Léa,Victorien,*Catherine de Suède,=Annonciation,*Larissa,Habib,Gontran,*Gwladys,Amédée,Benjamin",
        "Hugues,*Sandrine,Richard,Isidore,*Irène,Marcellin,Jean-Baptiste de La Salle,*Julie,Gautier,Fulbert,Stanislas,Jules,*Ida,Maxime,Paterne,Benoît-Joseph,Anicet,Parfait,*Emma,*Odette,Anselme,Alexandre,Georges,Fidèle,Marc,*Alida,*Zita,*Valérie,*Catherine de Sienne,Robert",
        "Joseph artisan,Boris,+Philippe et Jacques,Sylvain,*Judith,*Prudence,*Gisèle,Désiré,Pacôme,*Solange,*Estelle,Achille,*Rolande,Matthias,*Denise,Honoré,Pascal,Éric,Yves,Bernardin,Constantin,Émile,Didier,Donatien,*Sophie,Bérenger,Augustin,Germain,Aymar,Ferdinand,=Visitation",
        "Justin,*Blandine,Kévin,*Clotilde,Igor,Norbert,Gilbert,Médard,*Diane,Landry,Barnabé,Guy,Antoine de Padoue,Élisée,*Germaine,Jean-François Régis,Hervé,Léonce,Romuald,Silvère,Rodolphe,Alban,*Audrey,Jean-Baptiste,Prosper,Anthelme,Fernand,Irénée,+Pierre et Paul,Martial",
        "Thierry,Martinien,Thomas,Florent,Antoine,*Mariette,Raoul,Thibault,*Amandine,Ulrich,Benoît,Olivier,+Henri et Joël,Camille,Donald,=Notre-Dame du Mont-Carmel,*Charlotte,Frédéric,Arsène,*Marina,Victor,*Marie-Madeleine,*Brigitte,*Christine,Jacques,+Anne et Joachim,*Nathalie,Samson,*Marthe,*Juliette,Ignace de Loyola",
        "Alphonse,Julien Eymard,*Lydie,Jean-Marie Vianney,Abel,=Transfiguration,Gaétan,Dominique,Amour,Laurent,*Claire,*Clarisse,Hippolyte,Évrard,=Assomption,Armel,Hyacinthe,*Hélène,Jean Eudes,Bernard,Christophe,Fabrice,*Rose de Lima,Barthélemy,Louis,*Natacha,*Monique,Augustin,*Sabine,Fiacre,Aristide",
        "Gilles,*Ingrid,Grégoire,*Rosalie,*Raïssa,Bertrand,*Reine,=Nativité de Marie,Alain,*Inès,Adelphe,Apollinaire,Aimé,=Croix glorieuse,Roland,*Édith,Renaud,*Nadège,*Émilie,Davy,Matthieu,Maurice,Constant,*Thècle,Hermann,+Côme et Damien,Vincent de Paul,Venceslas,Michel,Jérôme",
        "*Thérèse de l’Enfant-Jésus,Léger,Gérard,François d’Assise,*Fleur,Bruno,Serge,*Pélagie,Denis,Ghislain,Firmin,Wilfried,Géraud,Juste,*Thérèse d’Avila,*Edwige,Baudouin,Luc,René,*Adeline,*Céline,*Élodie,Jean de Capistran,Florentin,Crépin,Dimitri,*Émeline,+Simon et Jude,Narcisse,*Bienvenue,Quentin",
        "=Toussaint,=Jour des défunts,Hubert,Charles,*Sylvie,*Bertille,*Carine,Geoffroy,Théodore,Léon,Martin,Christian,Brice,Sidoine,Albert,*Marguerite,*Élisabeth,*Aude,Tanguy,Edmond,=Présentation de Marie,*Cécile,Clément,*Flora,*Catherine,*Delphine,Séverin,Jacques de la Marche,Saturnin,André",
        "*Florence,*Viviane,François Xavier,*Barbara,Gérald,Nicolas,Ambroise,=Immaculée Conception,Pierre Fourier,Romaric,Daniel,*Jeanne-Françoise de Chantal,*Lucie,*Odile,*Ninon,*Alice,Gaël,Gatien,Urbain,Théophile,Pierre Canisius,*Françoise-Xavière,Armand,*Adèle,=Noël,Étienne,Jean,+Innocents,David,Roger,Sylvestre",
    ).map { it.split(',') }

    fun du(jour: LocalDate): String = MOIS[jour.monthValue - 1][jour.dayOfMonth - 1].let {
        when (it[0]) { '*' -> "Sainte ${it.drop(1)}"; '+' -> "Saints ${it.drop(1)}"; '=' -> it.drop(1); else -> "Saint $it" }
    }
}

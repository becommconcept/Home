package maison.app

import androidx.compose.foundation.layout.widthIn
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import maison.socle.Cle
import maison.socle.Doc

@Composable
fun Texte(texte: String, taille: TextUnit, modifier: Modifier = Modifier, graisse: Int = 500, couleur: Color = c.encre, lignes: Int = Int.MAX_VALUE) =
    Text(texte, modifier, couleur, fontSize = taille, fontWeight = FontWeight(graisse), fontFamily = Manrope, lineHeight = taille * 1.28f, maxLines = lignes, overflow = TextOverflow.Ellipsis)

@Composable fun Titre(texte: String, modifier: Modifier = Modifier) =
    Texte(texte, t(40, 19), modifier.semantics { heading() }, 800)
@Composable fun Corps(texte: String, modifier: Modifier = Modifier, graisse: Int = 600, couleur: Color = c.encre) =
    Texte(texte, t(34, 17), modifier, graisse, couleur)
@Composable fun Note(texte: String, modifier: Modifier = Modifier, couleur: Color = c.discret) =
    Texte(texte, t(28, 14), modifier, 500, couleur)

@Composable fun Icone(@DrawableRes id: Int, taille: Dp, description: String? = null, couleur: Color = c.encre) =
    Icon(painterResource(id), description, Modifier.size(taille), couleur)

@Composable
fun Carte(modifier: Modifier = Modifier, clic: (() -> Unit)? = null, marge: Dp = d(30, 16), contenu: @Composable ColumnScope.() -> Unit) {
    val forme = RoundedCornerShape(d(36, 20))
    Column(
        modifier.shadow(if (LocalNuit.current) 0.dp else 5.dp, forme, ambientColor = Color(0x44122A44), spotColor = Color(0x44122A44))
            .clip(forme).background(Brush.verticalGradient(listOf(c.carte, c.carteBas)))
            .then(if (clic != null) Modifier.clickable(role = Role.Button, onClick = clic) else Modifier)
            .padding(marge),
    ) { CompositionLocalProvider(LocalCarte provides true) { contenu() } }
}

/** Sur une carte, les boutons prennent une teinte pour rester visibles. */
private val LocalCarte = compositionLocalOf { false }
private val repos @Composable get() = if (LocalCarte.current) c.doux else c.carte

@Composable
fun Bouton(texte: String, modifier: Modifier = Modifier, fort: Boolean = false, actif: Boolean = true, @DrawableRes icone: Int? = null, petit: Boolean = false, clic: () -> Unit) {
    val fond = if (fort) c.fort else repos
    val encre = if (fort) c.surFort else c.encre
    Row(
        modifier.alpha(if (actif) 1f else .45f).heightIn(min = if (petit) d(66, 48) else d(84, 48)).clip(CircleShape).background(fond)
            .clickable(actif, role = Role.Button, onClick = clic).padding(horizontal = d(34, 18), vertical = d(10, 6)),
        Arrangement.spacedBy(d(14, 8), Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (icone != null) Icone(icone, d(36, 21), couleur = encre)
        Texte(texte, if (petit) t(26, 14) else t(30, 16), graisse = 700, couleur = encre, lignes = 1)
    }
}

@Composable
fun BoutonRond(@DrawableRes icone: Int, description: String, modifier: Modifier = Modifier, fort: Boolean = false, fond: Color? = null, clic: () -> Unit) = Box(
    modifier.size(d(88, 48)).clip(CircleShape).background(fond ?: if (fort) c.fort else repos).clickable(role = Role.Button, onClick = clic),
    Alignment.Center,
) { Icone(icone, d(40, 23), description, if (fort) c.surFort else c.encre) }

/** Ligne à cocher : toute la ligne se touche, pas seulement la case. `appuiLong` ouvre ses options. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Coche(cochee: Boolean, change: (Boolean) -> Unit, modifier: Modifier = Modifier, petite: Boolean = false, appuiLong: (() -> Unit)? = null, contenu: @Composable ColumnScope.() -> Unit) = Row(
    modifier.heightIn(min = if (petite) d(72, 48) else d(100, 56)).then(
        if (appuiLong == null) Modifier.toggleable(cochee, role = Role.Checkbox, onValueChange = change)
        else Modifier.semantics { toggleableState = ToggleableState(cochee) }.combinedClickable(role = Role.Checkbox, onLongClickLabel = "Modifier ou reporter", onLongClick = appuiLong) { change(!cochee) },
    ),
    Arrangement.spacedBy(if (petite) d(14, 9) else d(24, 13)), Alignment.CenterVertically,
) {
    val forme = RoundedCornerShape(if (petite) d(11, 7) else d(16, 9))
    Box(Modifier.size(if (petite) d(40, 23) else d(56, 30)).clip(forme).background(if (cochee) c.fort else Color.Transparent).border(BorderStroke(d(4, 2), c.fort), forme), Alignment.Center) {
        if (cochee) Icone(R.drawable.ic_coche, if (petite) d(27, 16) else d(36, 20), couleur = c.surFort)
    }
    Column(Modifier.weight(1f), content = contenu)
}

@Composable
fun Champ(
    valeur: String, change: (String) -> Unit, indication: String, modifier: Modifier = Modifier,
    majuscules: KeyboardCapitalization = KeyboardCapitalization.Sentences, action: ImeAction = ImeAction.Done, secret: Boolean = false, chiffres: Boolean = false, valider: () -> Unit = {},
) {
    val forme = RoundedCornerShape(d(44, 25))
    BasicTextField(
        valeur, change, modifier.semantics { contentDescription = indication },
        textStyle = TextStyle(color = c.encre, fontSize = t(34, 17), fontFamily = Manrope, fontWeight = FontWeight(600)),
        singleLine = true, cursorBrush = SolidColor(c.info),
        keyboardOptions = KeyboardOptions(capitalization = majuscules, imeAction = action, keyboardType = if (secret) KeyboardType.Password else if (chiffres) KeyboardType.Number else KeyboardType.Text),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardActions = KeyboardActions { valider() },
    ) { champ ->
        Box(
            Modifier.heightIn(min = d(92, 50)).clip(forme).background(c.carte).border(BorderStroke(d(2, 1), c.discret), forme).padding(horizontal = d(32, 18)),
            Alignment.CenterStart,
        ) {
            if (valeur.isEmpty()) Corps(indication, graisse = 500, couleur = c.discret)
            champ()
        }
    }
}

/** Menu déroulant : le choix en cours, puis toute la liste quand on le touche. Chaque choix a un nom et une précision. */
@Composable
fun <T> Deroulant(description: String, choix: List<T>, choisi: T, nom: (T) -> String, precision: (T) -> String, choisir: (T) -> Unit) {
    var ouvert by remember { mutableStateOf(false) }
    val forme = RoundedCornerShape(d(30, 16))
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = d(92, 50)).clip(forme).background(c.carte).border(BorderStroke(d(2, 1), c.discret), forme)
                .clickable(onClickLabel = description, role = Role.DropdownList) { ouvert = true }.padding(horizontal = d(32, 18), vertical = d(12, 7)),
            Arrangement.spacedBy(d(16, 10)), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) { Corps(nom(choisi)); Note(precision(choisi)) }
            Icone(R.drawable.ic_derouler, d(40, 23), description)
        }
        DropdownMenu(ouvert, { ouvert = false }, Modifier.widthIn(min = d(620, 300)), containerColor = c.carte) {
            choix.forEach { v ->
                DropdownMenuItem({ Column(Modifier.padding(vertical = d(8, 4))) { Corps(nom(v), graisse = if (v == choisi) 800 else 600); Note(precision(v)) } }, { ouvert = false; choisir(v) })
            }
        }
    }
}

/** Texte de plusieurs lignes, sans cadre. */
@Composable
fun ChampLong(valeur: String, change: (String) -> Unit, indication: String, modifier: Modifier = Modifier) = BasicTextField(
    valeur, change, modifier.semantics { contentDescription = indication },
    textStyle = TextStyle(color = c.encre, fontSize = t(34, 17), lineHeight = t(48, 24), fontFamily = Manrope, fontWeight = FontWeight(500)),
    cursorBrush = SolidColor(c.info), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
) { champ -> Box { if (valeur.isEmpty()) Corps(indication, graisse = 500, couleur = c.discret); champ() } }

@Composable
fun Confirmer(titre: String, texte: String, action: String, fermer: () -> Unit, faire: () -> Unit) = AlertDialog(
    fermer, title = { Titre(titre) }, text = { Corps(texte, graisse = 500) },
    confirmButton = { Bouton(action, fort = true) { faire(); fermer() } }, dismissButton = { Bouton("Annuler", clic = fermer) },
)

/** Jours choisis en UTC par le calendrier d'Android. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Calendrier(depart: LocalDate, fermer: () -> Unit, choisir: (LocalDate) -> Unit) {
    val etat = rememberDatePickerState(depart.toEpochDay() * 86_400_000L)
    DatePickerDialog(
        fermer, dismissButton = { Bouton("Annuler", clic = fermer) },
        confirmButton = { Bouton("Valider", fort = true) { etat.selectedDateMillis?.let { choisir(LocalDate.ofEpochDay(it / 86_400_000L)) } } },
    ) { DatePicker(etat, showModeToggle = false) }
}

@Composable fun Trait() = Box(Modifier.fillMaxWidth().height(d(2, 1)).background(c.trait))

fun initiales(nom: String): String =
    nom.trim().split(Regex("[\\s-]+")).filter { it.isNotEmpty() }.let { m -> if (m.size > 1) "${m[0][0]}${m[1][0]}" else m.firstOrNull()?.take(2).orEmpty() }.uppercase()

@Composable
fun Pastille(nom: String, taille: Dp, choisi: Boolean = false) = Box(
    Modifier.size(taille).clip(CircleShape).background(if (choisi) c.fort else c.doux), Alignment.Center,
) { Texte(initiales(nom), if (taille > d(110, 60)) (taille.value * .34f).sp else t(28, 14), graisse = 700, couleur = if (choisi) c.surFort else c.encre, lignes = 1) }

/** Paysage de vignes en tête d'écran. Le texte posé dessus prend la couleur adaptée au jour ou à la nuit. */
@Composable
fun Entete(titre: String, sousTitre: String? = null, retour: (() -> Unit)? = null, maison: Boolean = false, coin: String? = null, reperes: List<Repere> = emptyList(), pieces: Map<Cle, Doc> = emptyMap(), dessous: @Composable () -> Unit = {}, droite: @Composable RowScope.() -> Unit = {}) {
    val temps = LocalTemps.current
    val image = Decor.paysage(temps, LocalNuit.current, maison)
    val encre = if (LocalNuit.current) Color.White else Color(0xFF122033)
    Box(Modifier.fillMaxWidth()) {
        Image(
            painterResource(image), null,
            if (maison) Modifier.fillMaxWidth().aspectRatio(1080f / 780f) else Modifier.matchParentSize(),
            contentScale = ContentScale.Crop, alignment = if (maison) Alignment.BottomCenter else BiasAlignment(0f, -.35f),
        )
        // Le haut de l'image est coupé de 60 points : la maison remonte d'autant.
        if (maison) MaisonQuiTourne(temps, LocalNuit.current, 58f, Modifier.matchParentSize(), reperes, pieces)
        else Box(Modifier.matchParentSize().temps(temps, LocalNuit.current))
        if (!maison) Box(Modifier.matchParentSize().background(Brush.verticalGradient(.6f to Color.Transparent, 1f to c.fond)))
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)
                .padding(start = d(48, 20), end = d(48, 20), top = d(36, 14), bottom = if (maison) 0.dp else d(104, 58)),
            Arrangement.spacedBy(d(22, 12)), Alignment.CenterVertically,
        ) {
            if (retour != null) BoutonRond(R.drawable.ic_retour, "Retour", clic = retour)
            Column(Modifier.weight(1f)) {
                Texte(titre, t(62, 27), Modifier.semantics { heading() }, 700, encre, 1)
                // Le coin partage la ligne du sous-titre : il ne raccourcit pas le titre.
                if (sousTitre != null) Row(horizontalArrangement = Arrangement.spacedBy(d(22, 12)), verticalAlignment = Alignment.CenterVertically) {
                    Texte(sousTitre, t(34, 16), Modifier.weight(1f), 600, encre, 1)
                    if (coin != null) Texte(coin, t(28, 13), Modifier.widthIn(max = d(460, 150)), 500, encre.copy(alpha = .82f), 2)
                }
                dessous()
            }
            droite()
        }
    }
}

/** Partie d'une carte qui se touche, sans cadre propre. */
fun Modifier.toucher(description: String, clic: () -> Unit) = clickable(onClickLabel = description, role = Role.Button, onClick = clic)

@Composable fun Vide(texte: String) = Note(texte, Modifier.padding(vertical = d(20, 12)))
@Composable fun Espace(central: Int, tel: Int) = Spacer(Modifier.size(d(central, tel)))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Horloge(depart: Int, fermer: () -> Unit, choisir: (Int) -> Unit) {
    val etat = rememberTimePickerState(depart / 60, depart % 60, is24Hour = true)
    AlertDialog(
        fermer,
        confirmButton = { Bouton("Valider", fort = true) { choisir(etat.hour * 60 + etat.minute) } },
        dismissButton = { Bouton("Annuler", clic = fermer) },
        text = { TimePicker(etat) },
    )
}

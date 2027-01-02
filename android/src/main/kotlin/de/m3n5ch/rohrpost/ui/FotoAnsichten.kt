package de.m3n5ch.rohrpost.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.foto.Foto
import de.m3n5ch.rohrpost.kern.Anhangsstand
import java.util.concurrent.Executors

/** Längste Kante eines Fotos in der Blase, in Pixeln (die Blase ist etwa 240 dp breit). */
const val BLASE_KANTE = 720

/** Längste Kante im Vollbild, in Pixeln. */
const val VOLLBILD_KANTE = 2400

/** Zeichengröße in der flachen Knopfreihe unter dem Schreibfeld (Paket „Chat-Ansicht neu“). */
val FLACH_ZEICHEN: Dp = 22.dp

/**
 * Großer Knopf mit Zeichen und Wort darunter, wie „Foto“ und „Sprechen“ im Klickentwurf. [flach] (seit dem Paket
 * „Chat-Ansicht neu“): niedrig und rund, Zeichen und Wort nebeneinander, für die Reihe unter dem Schreibfeld.
 */
@Composable
fun GrosserKnopf(
    text: String,
    modifier: Modifier = Modifier,
    schrift: TextUnit = 17.sp,
    flach: Boolean = false,
    onClick: () -> Unit,
    zeichen: @Composable (Color) -> Unit,
) {
    val f = LocalFarben.current
    Knopfrahmen(modifier, flach, f.linie, innen = Modifier.clickable(role = Role.Button, onClick = onClick)) {
        zeichen(VERLAUF)
        Knopfwort(text, f.tinte, schrift)
    }
}

/**
 * Rahmen und Anordnung von [GrosserKnopf] und `SprechKnopf`: hoch mit Wort unter dem Zeichen oder [flach] daneben.
 * [modifier] kommt vor den Rahmen (Gewicht, Durchsichtigkeit gelten für den ganzen Knopf), [vorher] vor den Zuschnitt,
 * [innen] (Tipp, Gesten) in den Rahmen.
 */
@Composable
fun Knopfrahmen(
    modifier: Modifier,
    flach: Boolean,
    rand: Color,
    vorher: Modifier = Modifier,
    innen: Modifier = Modifier,
    inhalt: @Composable () -> Unit,
) {
    val f = LocalFarben.current
    val form = RoundedCornerShape(if (flach) 26.dp else 20.dp)
    val rahmen = modifier
        .heightIn(min = if (flach) 52.dp else 76.dp)
        .then(vorher)
        .clip(form)
        .background(f.grund)
        .border(1.5.dp, rand, form)
        .then(innen)
    if (flach) {
        Row(
            rahmen.padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        ) { inhalt() }
    } else {
        Column(
            rahmen.padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) { inhalt() }
    }
}

/** Das Wort auf einem großen Knopf: eine Zeile, notfalls kleiner (große Systemschrift, schmales Handy, vier Knöpfe). */
@Composable
fun Knopfwort(text: String, farbe: Color, schrift: TextUnit) {
    BasicText(
        text,
        style = TextStyle(color = farbe, fontWeight = FontWeight.Bold, fontSize = schrift, textAlign = TextAlign.Center),
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = schrift, stepSize = 0.5.sp),
    )
}

/** Kamera aus dem Symbol-Set, im Verlauf, wenn nichts anderes gesagt ist. */
@Composable
fun Kamerazeichen(farbe: Color = VERLAUF, groesse: Dp = 28.dp) = Zeichen(Symbolform.KAMERA, farbe, groesse)

/** Das Foto in einer Blase, je nach Stand: Bild, Platzhalter oder ein Satz, was los ist. */
@Composable
fun FotoInhalt(b: Blase, fotos: Fotowege) {
    val f = LocalFarben.current
    val stand = b.anhang ?: Anhangsstand.WARTET
    var bild by remember(b.schluessel, stand) { mutableStateOf(if (stand == Anhangsstand.DA) fotos.sofort(b.schluessel) else null) }
    var fehlt by remember(b.schluessel, stand) { mutableStateOf(false) }
    if (stand == Anhangsstand.DA) {
        LaunchedEffect(b.schluessel, stand) {
            if (bild != null) return@LaunchedEffect
            bild = fotos.bild(b.schluessel, BLASE_KANTE)
            fehlt = bild == null
        }
    }
    val form = RoundedCornerShape(Rundung.mittel)
    val geladen = bild
    if (geladen != null) {
        val verhaeltnis = (geladen.width.toFloat() / geladen.height).coerceIn(0.6f, 1.8f)
        val beschreibung = stringResource(R.string.foto_vergroessern)
        Image(
            geladen,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(240.dp).aspectRatio(verhaeltnis).clip(form)
                .clickable(role = Role.Image, onClickLabel = beschreibung) { fotos.zeigen(b.schluessel) }
                .semantics { contentDescription = beschreibung },
        )
        return
    }
    val (text, tippen) = when {
        stand == Anhangsstand.DA && !fehlt -> null to null
        stand == Anhangsstand.DA || stand == Anhangsstand.KAPUTT -> stringResource(R.string.foto_kaputt) to null
        stand == Anhangsstand.WARTET -> stringResource(R.string.foto_laedt) to null
        stand == Anhangsstand.ANTIPPEN -> stringResource(R.string.foto_antippen) to { fotos.laden(b.schluessel) }
        else -> stringResource(R.string.foto_abgelaufen) to null
    }
    Box(
        Modifier.width(240.dp).height(180.dp).clip(form).background(f.linie.copy(alpha = 0.6f))
            .then(if (tippen != null) Modifier.clickable(role = Role.Button, onClick = tippen) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Foto weg oder beschädigt: Bild „Foto fehlt“, beim Laden und Antippen bleibt das Kamerazeichen.
            if (text != null && stand != Anhangsstand.WARTET && stand != Anhangsstand.ANTIPPEN) Szene(R.drawable.bild_foto_fehlt, 72.dp)
            else Kamerazeichen(f.leise, 40.dp)
            if (text != null) {
                Text(
                    text,
                    color = f.leise,
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic,
                    modifier = Modifier.padding(horizontal = 14.dp),
                )
            }
        }
    }
}

/**
 * Nach „Foto“: neues Foto machen oder welche aussuchen. Liegt unten über dem Chat wie im Klickentwurf. Datei und
 * Abstimmung stehen seit dem Paket „Knopf Mehr“ (Variante C, Wahl des Eigentümers vom 13.12.2026) hinter „Mehr“.
 */
@Composable
fun Fotowahl(machen: () -> Unit, aussuchen: () -> Unit, schliessen: () -> Unit) = Blatt(schliessen) {
    Hauptknopf(stringResource(R.string.foto_machen), zeichen = Symbolform.KAMERA, onClick = machen)
    Hauptknopf(stringResource(R.string.foto_aussuchen), zeichen = Symbolform.GALERIE, onClick = aussuchen)
}

/** Nach „Mehr“ (Paket „Knopf Mehr“): eine Datei schicken oder eine Abstimmung stellen, später auch Weiteres. */
@Composable
fun Mehrwahl(datei: () -> Unit, abstimmung: (() -> Unit)?, schliessen: () -> Unit) = Blatt(schliessen) {
    Dateiknopf(stringResource(R.string.datei_schicken), onClick = datei)
    abstimmung?.let { Dateiknopf(stringResource(R.string.abstimmung_anlegen), Symbolform.ABSTIMMUNG, onClick = it) }
}

/** Blatt unten über dem Chat mit [knoepfe] und „Abbrechen“. Ein Tipp daneben schließt es. */
@Composable
internal fun Blatt(schliessen: () -> Unit, knoepfe: @Composable () -> Unit) {
    val f = LocalFarben.current
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(onClick = schliessen),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = Rundung.blatt, topEnd = Rundung.blatt)).background(f.karte)
                // Tipps auf das Blatt selbst schließen es nicht.
                .clickable(enabled = false) {}
                .padding(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            knoepfe()
            Nebenknopf(stringResource(R.string.abbrechen), onClick = schliessen)
        }
    }
}

/**
 * Die Kamera zum Fotografieren (CameraX). Das Bild bleibt im Arbeitsspeicher und geht an [aufgenommen], samt
 * Drehung in Grad. Braucht die Berechtigung CAMERA und fragt erst hier danach.
 */
@Composable
fun KameraAnsicht(aufgenommen: (Bitmap, Int) -> Unit, zurueck: () -> Unit) {
    val f = LocalFarben.current
    val kontext = LocalContext.current
    var erlaubt by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(kontext, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var gefragt by remember { mutableStateOf(false) }
    val fragen = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        erlaubt = it
        gefragt = true
    }
    LaunchedEffect(Unit) { if (!erlaubt) fragen.launch(Manifest.permission.CAMERA) }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        if (erlaubt) {
            Kamera(aufgenommen, Modifier.weight(1f).fillMaxWidth())
        } else {
            Column(Modifier.weight(1f).fillMaxWidth().background(f.grund).padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                if (gefragt) {
                    Text(stringResource(R.string.foto_kamera_fehlt), style = MaterialTheme.typography.bodyLarge, color = f.leise)
                    Hauptknopf(stringResource(R.string.scan_kamera_erlauben)) { fragen.launch(Manifest.permission.CAMERA) }
                }
            }
        }
        Box(Modifier.fillMaxWidth().background(Color.Black).padding(12.dp)) {
            Text(
                stringResource(R.string.zurueck),
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                modifier = Modifier.align(Alignment.CenterStart).clip(RoundedCornerShape(Rundung.mittel))
                    .clickable(role = Role.Button, onClick = zurueck).padding(horizontal = 16.dp, vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun Kamera(aufgenommen: (Bitmap, Int) -> Unit, modifier: Modifier) {
    val f = LocalFarben.current
    val kontext = LocalContext.current
    val besitzer = kontext as LifecycleOwner
    val melden = rememberUpdatedState(aufgenommen)
    var flaeche by remember { mutableStateOf<SurfaceRequest?>(null) }
    var ausloeser by remember { mutableStateOf<ImageCapture?>(null) }
    var laeuft by remember { mutableStateOf(false) }
    // Vorn oder hinten (Selfie). Nur im Arbeitsspeicher, jede neue Kamera beginnt hinten.
    var vorn by remember { mutableStateOf(false) }
    var beideDa by remember { mutableStateOf(false) }
    var vorneAktiv by remember { mutableStateOf(false) }
    val arbeiter = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) { onDispose { arbeiter.shutdown() } }
    DisposableEffect(vorn) {
        val zukunft = ProcessCameraProvider.getInstance(kontext)
        var anbieter: ProcessCameraProvider? = null
        var vorbei = false
        ausloeser = null
        flaeche = null
        vorneAktiv = false
        zukunft.addListener({
            if (vorbei) return@addListener
            val p = zukunft.get()
            anbieter = p
            val hinten = hat(p, CameraSelector.DEFAULT_BACK_CAMERA)
            val vorne = hat(p, CameraSelector.DEFAULT_FRONT_CAMERA)
            beideDa = hinten && vorne
            // Hat das Handy nur eine der beiden Kameras, nimmt es die, egal was gewählt ist.
            val waehle = if ((vorn && vorne) || !hinten) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            val bild = Preview.Builder().build().also { it.setSurfaceProvider { anfrage -> flaeche = anfrage } }
            // Etwa 2 Megapixel reichen: Gesendet wird ohnehin höchstens 1600 Pixel lang.
            val auswahl = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(ResolutionStrategy(Size(1920, 1440), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build()
            val aufnahme = ImageCapture.Builder()
                .setResolutionSelector(auswahl)
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
            try {
                p.unbindAll()
                p.bindToLifecycle(besitzer, waehle, bild, aufnahme)
                vorneAktiv = waehle == CameraSelector.DEFAULT_FRONT_CAMERA
                ausloeser = aufnahme
            } catch (_: Exception) {
                // Keine Kamera: Die Vorschau bleibt schwarz, „Zurück“ führt hinaus.
            }
        }, ContextCompat.getMainExecutor(kontext))
        onDispose {
            vorbei = true
            anbieter?.unbindAll()
        }
    }
    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            flaeche?.let { CameraXViewfinder(surfaceRequest = it, modifier = Modifier.fillMaxSize()) }
        }
        // Drei Plätze nebeneinander: Der Auslöser bleibt in der Mitte, „Umdrehen“ kann ihn auch mit großer Schrift nicht überdecken.
        Row(Modifier.fillMaxWidth().background(Color.Black).padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            val bereit = ausloeser != null && !laeuft
            val beschreibung = stringResource(R.string.foto_ausloesen)
            Box(
                Modifier.size(84.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape)
                    .background(if (bereit) f.blau else f.leise)
                    .clickable(enabled = bereit, role = Role.Button, onClickLabel = beschreibung) {
                        val a = ausloeser ?: return@clickable
                        laeuft = true
                        val spiegeln = vorneAktiv
                        a.takePicture(arbeiter, object : ImageCapture.OnImageCapturedCallback() {
                            override fun onCaptureSuccess(image: ImageProxy) {
                                val (roh, drehung) = image.use { it.toBitmap() to it.imageInfo.rotationDegrees }
                                val bitmap = if (spiegeln) gespiegelt(roh, drehung) else roh
                                ContextCompat.getMainExecutor(kontext).execute {
                                    laeuft = false
                                    melden.value(bitmap, drehung)
                                }
                            }

                            override fun onError(exception: ImageCaptureException) {
                                ContextCompat.getMainExecutor(kontext).execute { laeuft = false }
                            }
                        })
                    }
                    .semantics { contentDescription = beschreibung },
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (beideDa) {
                    // Mit Wort, damit niemand raten muss, was das Zeichen tut (wie im Videoanruf).
                    val umdrehenText = stringResource(R.string.umdrehen)
                    Row(
                        Modifier.padding(horizontal = 6.dp).clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.18f))
                            .clickable(enabled = !laeuft, role = Role.Button) { vorn = !vorn }
                            .semantics(mergeDescendants = true) { contentDescription = umdrehenText }
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Umdrehzeichen(Color.White, 20.dp)
                        Text(umdrehenText, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/**
 * Ein Bild der Frontkamera so, wie die Vorschau es gezeigt hat: gespiegelt. CameraX spiegelt nur die Vorschau, die
 * Aufnahme nicht. Gespiegelt wird hier vor dem Drehen, deshalb bei 90 und 270 Grad senkrecht, damit es nach dem
 * Drehen um [drehung] waagerecht gespiegelt ist.
 */
private fun gespiegelt(bild: Bitmap, drehung: Int): Bitmap {
    val quer = drehung % 180 != 0
    val matrix = android.graphics.Matrix().apply { if (quer) setScale(1f, -1f) else setScale(-1f, 1f) }
    val neu = Bitmap.createBitmap(bild, 0, 0, bild.width, bild.height, matrix, false)
    if (neu !== bild) bild.recycle()
    return neu
}

/** Ob das Handy diese Kamera hat. CameraX wirft, wenn es nicht suchen kann, dann gilt sie als fehlend. */
private fun hat(p: ProcessCameraProvider, wahl: CameraSelector): Boolean =
    try { p.hasCamera(wahl) } catch (_: Exception) { false }

/**
 * Vor dem Senden: die Fotos so, wie sie hinausgehen, „Anderes“ und „Senden“ (Klickentwurf). Ein Foto groß, mehrere
 * (seit dem Paket „Mehrere Fotos“) als Kacheln, der Knopf nennt dann die Zahl. Was sich nicht lesen ließ, fehlt und
 * steht als Hinweis darüber ([fehlen]).
 */
@Composable
fun FotoVorschauAnsicht(
    name: String,
    bilder: List<ImageBitmap>,
    fertig: Boolean,
    fehlen: Int,
    uebrig: Int = 0,
    text: String,
    onText: (String) -> Unit,
    senden: () -> Unit,
    anderes: () -> Unit,
) {
    val f = LocalFarben.current
    val anzeigename = name.ifBlank { stringResource(R.string.ohne_namen) }
    val titel = if (bilder.size > 1) {
        pluralStringResource(R.plurals.fotos_an, bilder.size, bilder.size, anzeigename)
    } else {
        stringResource(R.string.foto_an, anzeigename)
    }
    Column(Modifier.fillMaxSize().background(f.grund)) {
        Kopfzeile(titel)
        if (fertig && fehlen > 0 && bilder.isNotEmpty()) {
            Box(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                Hinweis(Hinweisart.FEHLER, pluralStringResource(R.plurals.fotos_fehlen, fehlen, fehlen))
            }
        }
        if (fertig && uebrig > 0 && bilder.isNotEmpty()) {
            Box(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                Hinweis(Hinweisart.ACHTUNG, stringResource(R.string.fotos_hoechstens, Foto.MAX_FOTOS))
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
            when {
                bilder.size == 1 -> Image(
                    bilder.first(),
                    contentDescription = stringResource(R.string.foto),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(Rundung.gross)),
                )
                bilder.size > 1 -> LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(bilder) { i, bild ->
                        Image(
                            bild,
                            contentDescription = stringResource(R.string.foto_nummer, i + 1, bilder.size),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(Rundung.mittel)),
                        )
                    }
                }
                fertig -> Hinweis(Hinweisart.FEHLER, stringResource(R.string.foto_nicht_lesbar))
                else -> Laeuft(stringResource(R.string.einen_moment))
            }
        }
        // Bildunterschrift: ein Feld für alle Fotos, bei mehreren steht der Text unter dem letzten.
        val textZuLang = text.encodeToByteArray().size > de.m3n5ch.rohrpost.kern.Inhalt.MAX_TEXT
        if (textZuLang) Box(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) { Hinweis(Hinweisart.ACHTUNG, stringResource(R.string.datei_text_zu_lang)) }
        OutlinedTextField(
            value = text,
            onValueChange = onText,
            placeholder = { Text(stringResource(R.string.foto_text)) },
            maxLines = 4,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = f.tinte),
            shape = RoundedCornerShape(Rundung.gross),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = f.blau, unfocusedBorderColor = f.linie,
                unfocusedContainerColor = f.karte, focusedContainerColor = f.karte, cursorColor = f.blau,
            ),
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp),
        )
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Nebenknopf(stringResource(R.string.foto_anderes), Modifier.weight(1f), onClick = anderes)
            val knopf = if (bilder.size > 1) pluralStringResource(R.plurals.fotos_senden, bilder.size, bilder.size) else stringResource(R.string.senden)
            Hauptknopf(knopf, Modifier.weight(1.4f), aktiv = bilder.isNotEmpty() && !textZuLang, onClick = senden)
        }
    }
}

/** Ein Foto groß, auf Schwarz, mit zwei Fingern zu vergrößern. */
@Composable
fun VollbildAnsicht(bild: suspend () -> ImageBitmap?, zurueck: () -> Unit) {
    var geladen by remember { mutableStateOf<ImageBitmap?>(null) }
    var fertig by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        geladen = bild()
        fertig = true
    }
    var faktor by remember { mutableFloatStateOf(1f) }
    var versatz by remember { mutableStateOf(Offset.Zero) }
    val zustand = rememberTransformableState { _, zoom, schub, _ ->
        faktor = (faktor * zoom).coerceIn(1f, 5f)
        versatz = if (faktor == 1f) Offset.Zero else versatz + schub
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val b = geladen
        if (b != null) {
            Image(
                b,
                contentDescription = stringResource(R.string.foto_gross),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().transformable(zustand).graphicsLayer {
                    scaleX = faktor
                    scaleY = faktor
                    translationX = versatz.x
                    translationY = versatz.y
                },
            )
        } else if (fertig) {
            Text(
                stringResource(R.string.foto_kaputt),
                color = Color.White,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        }
        Text(
            stringResource(R.string.zurueck),
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp,
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp).clip(RoundedCornerShape(Rundung.mittel))
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(role = Role.Button, onClick = zurueck).padding(horizontal = 16.dp, vertical = 14.dp),
        )
    }
}

/** Knopf mit Rahmen und Symbol davor, für „Datei schicken“ (seit M6d) und „Abstimmung“ im Blatt hinter „Mehr“. */
@Composable
fun Dateiknopf(text: String, zeichen: Symbolform = Symbolform.DATEI, onClick: () -> Unit) {
    val f = LocalFarben.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(Rundung.gross)).background(f.karte)
            .border(2.dp, f.linie, RoundedCornerShape(Rundung.gross))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Zeichen(zeichen, groesse = 28.dp)
        Text(text, color = f.tinte, style = MaterialTheme.typography.labelLarge, fontSize = 20.sp)
    }
}

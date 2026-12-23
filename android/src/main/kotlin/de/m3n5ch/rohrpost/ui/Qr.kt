package de.m3n5ch.rohrpost.ui

import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.SurfaceRequest
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as Groesse
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.util.concurrent.Executors

/** QR-Code aus [text] als Matrix. Schwarz auf Weiß mit Rand, damit jede Kamera ihn liest, auch im dunklen Modus. */
fun qrMatrix(text: String): BitMatrix = QRCodeWriter().encode(
    text,
    BarcodeFormat.QR_CODE,
    0,
    0,
    mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0, EncodeHintType.CHARACTER_SET to "UTF-8"),
)

/** Zeigt einen QR-Code, immer Schwarz auf Weiß. */
@Composable
fun QrBild(text: String, beschreibung: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { qrMatrix(text) }
    Box(
        modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(Rundung.gross)).background(Color.White).padding(18.dp)
            .semantics { contentDescription = beschreibung },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val zelle = size.minDimension / matrix.width
            for (y in 0 until matrix.height) {
                for (x in 0 until matrix.width) {
                    if (matrix[x, y]) {
                        drawRect(Color.Black, Offset(x * zelle, y * zelle), Groesse(zelle + 0.5f, zelle + 0.5f))
                    }
                }
            }
        }
    }
}

/**
 * Kamera mit Vorschau, die QR-Codes liest (ZXing, nur im Arbeitsspeicher, kein Bild wird gespeichert). Jeder
 * gelesene Text geht an [gefunden], bis die Ansicht verschwindet. Braucht die Berechtigung CAMERA.
 */
@Composable
fun QrLeser(gefunden: (String) -> Unit, modifier: Modifier = Modifier) {
    val kontext = LocalContext.current
    val besitzer = kontext as LifecycleOwner
    val melden = rememberUpdatedState(gefunden)
    var flaeche by remember { mutableStateOf<SurfaceRequest?>(null) }
    DisposableEffect(Unit) {
        val arbeiter = Executors.newSingleThreadExecutor()
        val zukunft = ProcessCameraProvider.getInstance(kontext)
        var anbieter: ProcessCameraProvider? = null
        zukunft.addListener({
            val p = zukunft.get()
            anbieter = p
            val bild = Preview.Builder().build().also { it.setSurfaceProvider { anfrage -> flaeche = anfrage } }
            val auswahl = ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build()
            val analyse = ImageAnalysis.Builder()
                .setResolutionSelector(auswahl)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            val leser = QrDekoder()
            analyse.setAnalyzer(arbeiter) { proxy ->
                val text = proxy.use { leser.lesen(it) }
                if (text != null) ContextCompat.getMainExecutor(kontext).execute { melden.value(text) }
            }
            try {
                p.unbindAll()
                p.bindToLifecycle(besitzer, CameraSelector.DEFAULT_BACK_CAMERA, bild, analyse)
            } catch (_: Exception) {
                // Keine Kamera auf der Rückseite: Die Vorschau bleibt schwarz, „Zurück“ führt hinaus.
            }
        }, ContextCompat.getMainExecutor(kontext))
        onDispose {
            anbieter?.unbindAll()
            arbeiter.shutdown()
        }
    }
    Box(modifier.clip(RoundedCornerShape(Rundung.blatt)).background(Color.Black)) {
        flaeche?.let { CameraXViewfinder(surfaceRequest = it, modifier = Modifier.fillMaxSize()) }
    }
}

/** Liest QR-Codes aus dem Helligkeitskanal eines Kamerabilds. */
private class QrDekoder {
    private val leser = MultiFormatReader().apply {
        setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.CHARACTER_SET to "UTF-8"))
    }
    private var puffer = ByteArray(0)

    fun lesen(bild: ImageProxy): String? {
        val ebene = bild.planes.firstOrNull() ?: return null
        val breite = bild.width
        val hoehe = bild.height
        if (puffer.size != breite * hoehe) puffer = ByteArray(breite * hoehe)
        val quelle = ebene.buffer
        val zeile = ebene.rowStride
        val schritt = ebene.pixelStride
        for (y in 0 until hoehe) {
            for (x in 0 until breite) {
                puffer[y * breite + x] = quelle.get(y * zeile + x * schritt)
            }
        }
        return try {
            val licht = PlanarYUVLuminanceSource(puffer, breite, hoehe, 0, 0, breite, hoehe, false)
            leser.decodeWithState(BinaryBitmap(HybridBinarizer(licht))).text
        } catch (_: NotFoundException) {
            null
        } catch (_: Exception) {
            null
        } finally {
            leser.reset()
        }
    }
}

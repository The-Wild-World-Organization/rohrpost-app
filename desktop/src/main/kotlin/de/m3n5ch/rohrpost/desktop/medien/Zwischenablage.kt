package de.m3n5ch.rohrpost.desktop.medien

import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/** Was Strg+V aus der Zwischenablage holt: kopierte Dateien aus dem Explorer oder ein kopiertes Bild. */
internal sealed interface Eingefuegt {
    class Dateien(val dateien: List<File>) : Eingefuegt {
        override fun toString(): String = "Dateien(${dateien.size})"
    }

    /** Bildpunkte als PNG, der Sendeplan macht daraus ein Foto. Nie auf der Platte. */
    class Bild(val png: ByteArray) : Eingefuegt {
        override fun toString(): String = "Bild(${png.size} Bytes)"
    }
}

internal object Zwischenablage {
    /** `null`, wenn weder Dateien noch ein Bild darin liegen (dann fügt das Textfeld Text ein). */
    fun lesen(): Eingefuegt? = runCatching {
        val t = Toolkit.getDefaultToolkit().systemClipboard.getContents(null) ?: return null
        // Liegt Text darin (Word, Excel, Browser), gilt der Text, auch wenn zusätzlich ein Bild davon bereitliegt.
        if (t.isDataFlavorSupported(DataFlavor.stringFlavor) && !t.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) return null
        if (t.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
            @Suppress("UNCHECKED_CAST")
            val l = (t.getTransferData(DataFlavor.javaFileListFlavor) as List<File>).filter { it.isFile }
            if (l.isNotEmpty()) return Eingefuegt.Dateien(l)
        }
        if (t.isDataFlavorSupported(DataFlavor.imageFlavor)) {
            val roh = t.getTransferData(DataFlavor.imageFlavor) as java.awt.Image
            return Eingefuegt.Bild(alsPng(roh))
        }
        null
    }.getOrNull()

    internal fun alsPng(bild: java.awt.Image): ByteArray {
        val b = BufferedImage(bild.getWidth(null), bild.getHeight(null), BufferedImage.TYPE_INT_RGB)
        val g = b.createGraphics()
        g.color = java.awt.Color.WHITE
        g.fillRect(0, 0, b.width, b.height)
        g.drawImage(bild, 0, 0, null)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(b, "png", it) }.toByteArray()
    }
}

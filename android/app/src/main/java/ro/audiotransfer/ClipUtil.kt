package ro.audiotransfer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.ByteArrayOutputStream

/** Clipboard: text și imagini, în ambele sensuri. */
object ClipUtil {
    private const val MAX_SIDE = 2560

    /**
     * Trimite clipboard-ul telefonului la PC (text sau imagine). Întoarce mesajul pentru utilizator.
     * Trebuie apelat dintr-un ecran care are focus (Android nu lasă altfel citirea clipboard-ului).
     */
    fun sendPhoneClipboard(ctx: Context, c: Control): String {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip?.takeIf { it.itemCount > 0 } ?: return "Clipboard-ul telefonului e gol"
        val item = clip.getItemAt(0)
        val uri = item.uri
        val isImage = uri != null && (clip.description.hasMimeType("image/*") ||
            ctx.contentResolver.getType(uri)?.startsWith("image/") == true)
        if (isImage) {
            val png = runCatching { toPng(ctx, uri!!) }.getOrNull() ?: return "Nu pot citi imaginea din clipboard"
            c.sendImage("image/png", png)
            return "🖼 Imagine trimisă la PC (${png.size / 1024} KB)"
        }
        val t = item.coerceToText(ctx)?.toString()
        if (t.isNullOrEmpty()) return "Clipboard-ul telefonului e gol"
        c.sendClipboard(t)
        return "📋 Trimis la PC"
    }

    /** Imaginea ca PNG (aplicațiile de pe Linux lipesc cel mai sigur PNG), micșorată dacă e uriașă. */
    private fun toPng(ctx: Context, uri: android.net.Uri): ByteArray {
        val cr = ctx.contentResolver
        val mime = cr.getType(uri)
        val raw = cr.openInputStream(uri)!!.use { it.readBytes() }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (mime == "image/png" && maxOf(bounds.outWidth, bounds.outHeight) <= MAX_SIDE) return raw
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IllegalStateException("imagine necunoscută")
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    /**
     * Imagine primită de la PC: o salvăm în Galerie (Pictures/AudioTransfer) și o punem în clipboard,
     * ca să o poți lipi direct în orice aplicație. Întoarce mesajul pentru utilizator.
     */
    fun receiveImage(ctx: Context, mime: String, data: ByteArray): String {
        val ext = when (mime) { "image/jpeg" -> "jpg"; "image/webp" -> "webp"; "image/gif" -> "gif"; "image/bmp" -> "bmp"; else -> "png" }
        val name = "PC_${System.currentTimeMillis()}.$ext"
        val cr = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/AudioTransfer")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = runCatching { cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull()
            ?: return "Nu pot salva imaginea (pe Android 8–9 trebuie permisiunea de stocare)"
        cr.openOutputStream(uri)!!.use { it.write(data) }
        if (Build.VERSION.SDK_INT >= 29) {
            cr.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        }
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newUri(cr, "Imagine de la PC", uri))
        return "🖼 Imagine de la PC în clipboard (salvată și în Galerie › AudioTransfer)"
    }
}

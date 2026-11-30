package com.example.tcc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream

/**
 * Reduz a foto ANTES de enviar: lado maior com no máximo 1280 px, JPEG qualidade 82.
 * Uma foto de câmera de 4–5 MB vira algo entre 150 e 400 KB: o envio fica bem mais
 * rápido no 4G e a foto cabe com folga no banco do site.
 */
object ImagemReduzida {

    private const val LADO_MAXIMO = 1280
    private const val QUALIDADE_JPEG = 82

    /** Bytes do JPEG reduzido, ou null se não conseguiu ler a imagem (aí o app envia a original). */
    fun preparar(context: Context, uri: Uri): ByteArray? = runCatching {
        val resolver = context.contentResolver

        // 1) só mede a imagem, sem carregar na memória
        val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, medidas) }
        if (medidas.outWidth <= 0 || medidas.outHeight <= 0) return null

        // 2) carrega já reduzida por potência de 2 (economiza memória em fotos de 12+ MP)
        var amostra = 1
        while (maxOf(medidas.outWidth, medidas.outHeight) / (amostra * 2) >= LADO_MAXIMO) amostra *= 2
        val opcoes = BitmapFactory.Options().apply { inSampleSize = amostra }
        var bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opcoes) }
            ?: return null

        // 3) ajuste fino para no máximo LADO_MAXIMO
        val maior = maxOf(bitmap.width, bitmap.height)
        if (maior > LADO_MAXIMO) {
            val escala = LADO_MAXIMO.toFloat() / maior
            bitmap = Bitmap.createScaledBitmap(
                bitmap, (bitmap.width * escala).toInt(), (bitmap.height * escala).toInt(), true
            )
        }

        // 4) gira conforme a câmera gravou (senão fotos em pé chegam deitadas)
        val graus = resolver.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        if (graus != 0f) {
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height,
                Matrix().apply { postRotate(graus) }, true)
        }

        ByteArrayOutputStream().use { saida ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, QUALIDADE_JPEG, saida)
            bitmap.recycle()
            saida.toByteArray()
        }
    }.getOrNull()
}

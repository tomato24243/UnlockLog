package com.example.unlocklog

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint

// Los ajustes de apariencia de UN fondo.
data class Efecto(
    val filtro: Int = 0,          // 0 ninguno, 1 blanco y negro, 2 sepia, 3 tinte
    val tinte: Int = 0xFF8B6CFF.toInt(),
    val tinteFuerza: Int = 40,    // 0..100
    val desenfoque: Int = 0,      // 0..100
    val oscurecer: Int = 0,       // 0..80 (%)
    val transicion: Int = 0       // 0 ninguna, 1 desvanecer, 2 deslizar
)

object Efectos {

    // Devuelve una imagen nueva con el filtro, el desenfoque y el oscurecimiento aplicados.
    fun procesar(origen: Bitmap, e: Efecto): Bitmap {
        if (e.filtro == 0 && e.desenfoque == 0 && e.oscurecer == 0) return origen

        val base = if (e.desenfoque > 0) desenfocar(origen, e.desenfoque) else origen
        val salida = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
        val lienzo = Canvas(salida)
        val lapiz = Paint(Paint.FILTER_BITMAP_FLAG)

        when (e.filtro) {
            1 -> lapiz.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            2 -> lapiz.colorFilter = ColorMatrixColorFilter(
                ColorMatrix(
                    floatArrayOf(
                        0.393f, 0.769f, 0.189f, 0f, 0f,
                        0.349f, 0.686f, 0.168f, 0f, 0f,
                        0.272f, 0.534f, 0.131f, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
        lienzo.drawBitmap(base, 0f, 0f, lapiz)

        if (e.filtro == 3 && e.tinteFuerza > 0) {
            val alfa = (e.tinteFuerza * 1.65f).toInt().coerceIn(0, 255)
            lienzo.drawColor((e.tinte and 0x00FFFFFF) or (alfa shl 24))
        }
        if (e.oscurecer > 0) {
            val alfa = (e.oscurecer * 2.55f).toInt().coerceIn(0, 255)
            lienzo.drawColor(alfa shl 24)
        }
        return salida
    }

    // ---------- Desenfoque ----------
    // Se reduce la imagen, se suaviza y se vuelve a agrandar. La fuerza es relativa al
    // ancho de la imagen, así que se ve igual en la miniatura y en la foto completa.
    private fun desenfocar(origen: Bitmap, nivel: Int): Bitmap {
        val escala = origen.width / 1080f
        val factor = maxOf(1f, 1f + (nivel / 5f) * escala)
        val w = maxOf(1, (origen.width / factor).toInt())
        val h = maxOf(1, (origen.height / factor).toInt())

        // Reducir en pasos de la mitad, para que no queden bordes dentados
        var b = origen
        while (b.width / 2 >= w && b.height / 2 >= h) {
            b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
        }
        b = Bitmap.createScaledBitmap(b, w, h, true)

        b = cajaBlur(b, 2)
        b = cajaBlur(b, 2)
        return Bitmap.createScaledBitmap(b, origen.width, origen.height, true)
    }

    private fun cajaBlur(origen: Bitmap, radio: Int): Bitmap {
        val w = origen.width
        val h = origen.height
        val a = IntArray(w * h)
        val b = IntArray(w * h)
        origen.getPixels(a, 0, w, 0, 0, w, h)
        pasada(a, b, w, h, radio, true)    // horizontal
        pasada(b, a, w, h, radio, false)   // vertical
        val salida = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        salida.setPixels(a, 0, w, 0, 0, w, h)
        return salida
    }

    private fun indice(i: Int, linea: Int, largo: Int, w: Int, horizontal: Boolean): Int {
        val k = i.coerceIn(0, largo - 1)
        return if (horizontal) linea * w + k else k * w + linea
    }

    private fun pasada(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val largo = if (horizontal) w else h
        val lineas = if (horizontal) h else w
        val ventana = 2 * r + 1

        for (l in 0 until lineas) {
            var sr = 0
            var sg = 0
            var sb = 0
            for (i in -r..r) {
                val p = src[indice(i, l, largo, w, horizontal)]
                sr += (p shr 16) and 0xFF
                sg += (p shr 8) and 0xFF
                sb += p and 0xFF
            }
            for (i in 0 until largo) {
                dst[indice(i, l, largo, w, horizontal)] =
                    (0xFF shl 24) or ((sr / ventana) shl 16) or ((sg / ventana) shl 8) or (sb / ventana)
                val sale = src[indice(i - r, l, largo, w, horizontal)]
                val entra = src[indice(i + r + 1, l, largo, w, horizontal)]
                sr += ((entra shr 16) and 0xFF) - ((sale shr 16) and 0xFF)
                sg += ((entra shr 8) and 0xFF) - ((sale shr 8) and 0xFF)
                sb += (entra and 0xFF) - (sale and 0xFF)
            }
        }
    }
}
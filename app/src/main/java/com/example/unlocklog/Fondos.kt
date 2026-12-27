package com.example.unlocklog

import android.annotation.TargetApi
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer

enum class Metodo(val archivo: String, val nombre: String) {
    PIN("fondo_pin.jpg", "PIN"),
    BIOMETRIA("fondo_biometria.jpg", "Huella o rostro")
}

object Fondos {

    // La foto original (ya recortada al tamaño de la pantalla)
    fun archivo(c: Context, m: Metodo) = File(c.applicationContext.filesDir, m.archivo)

    // La foto con los efectos ya aplicados: es la que se dibuja en el fondo
    fun archivoFinal(c: Context, m: Metodo) =
        File(c.applicationContext.filesDir, m.archivo.replace(".jpg", "_final.jpg"))

    // El GIF o WebP animado, tal como lo elegiste
    fun archivoAnim(c: Context, m: Metodo) =
        File(c.applicationContext.filesDir, m.archivo.replace(".jpg", ".anim"))

    fun esAnimado(c: Context, m: Metodo) =
        Ajustes.tipo(c, m) == "animado" && archivoAnim(c, m).exists()

    // El video (sin audio) y su primer cuadro (para la vista previa)
    fun archivoVideo(c: Context, m: Metodo) =
        File(c.applicationContext.filesDir, m.archivo.replace(".jpg", ".vid"))

    fun archivoPrev(c: Context, m: Metodo) =
        File(c.applicationContext.filesDir, m.archivo.replace(".jpg", "_prev.jpg"))

    fun esVideo(c: Context, m: Metodo) =
        Ajustes.tipo(c, m) == "video" && archivoVideo(c, m).exists()

    fun cargarPrevia(c: Context, m: Metodo): Bitmap? {
        val f = archivoPrev(c, m)
        return if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    }

    // ¿Ya hay algo elegido para este fondo (imagen, animación o video)?
    fun existe(c: Context, m: Metodo) =
        archivo(c, m).exists() || esAnimado(c, m) || esVideo(c, m)

    // Borra lo que hubiera de los otros tipos, para que cada fondo sea de un solo tipo.
    private fun limpiarOtros(c: Context, m: Metodo, conservar: String) {
        if (conservar != "imagen") {
            archivo(c, m).delete()
            archivoFinal(c, m).delete()
        }
        if (conservar != "animado") archivoAnim(c, m).delete()
        if (conservar != "video") {
            archivoVideo(c, m).delete()
            archivoPrev(c, m).delete()
        }
        Ajustes.setTipo(c, m, conservar)
    }

    fun cargar(c: Context, m: Metodo, reducir: Int = 1): Bitmap? {
        val f = archivo(c, m)
        if (!f.exists()) return null
        val opciones = BitmapFactory.Options().apply { inSampleSize = reducir }
        return BitmapFactory.decodeFile(f.path, opciones)
    }

    fun cargarFinal(c: Context, m: Metodo, reducir: Int = 1): Bitmap? {
        val f = archivoFinal(c, m)
        if (!f.exists()) return cargar(c, m, reducir)
        val opciones = BitmapFactory.Options().apply { inSampleSize = reducir }
        return BitmapFactory.decodeFile(f.path, opciones)
    }

    // Carga la animación reducida a "anchoObjetivo" píxeles de ancho (para gastar menos memoria).
    fun cargarAnimado(c: Context, m: Metodo, anchoObjetivo: Int): Drawable? {
        if (Build.VERSION.SDK_INT < 28) return null
        val f = archivoAnim(c, m)
        if (!f.exists()) return null
        return try {
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(f)) { decoder, info, _ ->
                val ancho = info.size.width
                if (ancho > anchoObjetivo) {
                    val k = anchoObjetivo.toFloat() / ancho
                    decoder.setTargetSize(anchoObjetivo, maxOf(1, (info.size.height * k).toInt()))
                }
            }
        } catch (e: Exception) {
            LogStore.anotar(c, "Error al cargar la animación: ${e.message}")
            null
        }
    }

    // Si el archivo elegido es un GIF o WebP animado, lo guarda tal cual y devuelve true.
    // Si no lo es (una foto normal), no hace nada y devuelve false.
    fun guardarAnimadoDesdeUri(c: Context, uri: Uri, m: Metodo): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        val temporal = File(c.applicationContext.filesDir, m.archivo + ".tmp")
        return try {
            // 1. ¿Parece GIF o WebP? Se mira solo el comienzo del archivo.
            val cabecera = ByteArray(12)
            val leidos = c.contentResolver.openInputStream(uri)?.use { it.read(cabecera) } ?: return false
            val texto = String(cabecera, Charsets.ISO_8859_1)
            val parece = leidos >= 12 &&
                    (texto.startsWith("GIF8") || (texto.startsWith("RIFF") && texto.substring(8, 12) == "WEBP"))
            if (!parece) return false

            // 2. Copiarlo a un archivo temporal
            c.contentResolver.openInputStream(uri)?.use { entrada ->
                temporal.outputStream().use { salida -> entrada.copyTo(salida) }
            } ?: return false

            // 3. Comprobar que de verdad se mueve (un WebP puede ser una imagen fija)
            if (!esAnimacion(temporal)) {
                temporal.delete()
                return false
            }

            // 4. Dejarlo como el fondo animado y quitar la imagen fija anterior
            val destino = archivoAnim(c, m)
            destino.delete()
            if (!temporal.renameTo(destino)) {
                temporal.delete()
                return false
            }
            limpiarOtros(c, m, "animado")
            true
        } catch (e: Exception) {
            temporal.delete()
            LogStore.anotar(c, "Error al guardar la animación: ${e.message}")
            false
        }
    }

    // Si el archivo elegido es un video, lo guarda SIN AUDIO (más una vista previa) y devuelve true.
    // Si no lo es, no hace nada y devuelve false.
    fun guardarVideoDesdeUri(c: Context, uri: Uri, m: Metodo): Boolean {
        val tipoMime = c.contentResolver.getType(uri) ?: ""
        if (!tipoMime.startsWith("video/")) return false

        val dir = c.applicationContext.filesDir
        val temporal = File(dir, m.archivo + ".vtmp")
        val sinAudio = File(dir, m.archivo + ".vtmp2")
        return try {
            // 1. Copiarlo a un archivo temporal
            c.contentResolver.openInputStream(uri)?.use { entrada ->
                temporal.outputStream().use { salida -> entrada.copyTo(salida) }
            } ?: return false

            if (temporal.length() > 150L * 1024 * 1024) {
                temporal.delete()
                LogStore.anotar(c, "El video pesa más de 150 MB: no se usa")
                return false
            }

            // 2. Quitarle el audio (se copia solo la pista de video, sin recomprimir).
            //    Si no se puede, se usa tal cual (el volumen ya se pone en 0 al reproducirlo).
            var fuente = temporal
            if (quitarAudio(c, temporal, sinAudio)) {
                temporal.delete()
                fuente = sinAudio
            } else {
                sinAudio.delete()
            }

            // 3. Comprobar que tiene imagen y sacar el primer cuadro para la vista previa
            val lector = MediaMetadataRetriever()
            var primerCuadro: Bitmap? = null
            var tieneVideo: String? = null
            try {
                lector.setDataSource(fuente.path)
                tieneVideo = lector.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
                primerCuadro = lector.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } finally {
                try {
                    lector.release()
                } catch (e: Exception) {
                    // nada
                }
            }
            if (tieneVideo != "yes") {
                fuente.delete()
                return false
            }

            // 4. Dejarlo como el fondo de video
            val destino = archivoVideo(c, m)
            destino.delete()
            if (!fuente.renameTo(destino)) {
                fuente.delete()
                return false
            }
            val previa = archivoPrev(c, m)
            previa.delete()
            if (primerCuadro != null) {
                val ancho = 360
                val alto = maxOf(1, primerCuadro.height * ancho / maxOf(1, primerCuadro.width))
                val chico = Bitmap.createScaledBitmap(primerCuadro, ancho, alto, true)
                previa.outputStream().use { chico.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            }
            limpiarOtros(c, m, "video")
            true
        } catch (e: Exception) {
            temporal.delete()
            sinAudio.delete()
            LogStore.anotar(c, "Error al guardar el video: ${e.message}")
            false
        }
    }

    // Copia solo la pista de video de "entrada" a "salida" (mp4), sin pista de audio y sin recomprimir.
    // Devuelve true si quedó un archivo válido; false si no se pudo (entonces "salida" se borra).
    private fun quitarAudio(c: Context, entrada: File, salida: File): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerIniciado = false
        return try {
            extractor.setDataSource(entrada.path)

            // 1. Buscar la pista de video; contar si hay otras (audio, subtítulos...)
            var pistaVideo = -1
            var hayOtras = false
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/") && pistaVideo < 0) pistaVideo = i else hayOtras = true
            }
            if (pistaVideo < 0) return false
            if (!hayOtras) {
                // Ya no tiene audio: no hace falta copiarlo de nuevo
                return false
            }

            val formato = extractor.getTrackFormat(pistaVideo)

            // 2. Conservar la rotación del video (si venía grabado de lado)
            var rotacion = 0
            val lector = MediaMetadataRetriever()
            try {
                lector.setDataSource(entrada.path)
                rotacion = lector.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
                )?.toIntOrNull() ?: 0
            } catch (e: Exception) {
                // nada
            } finally {
                try {
                    lector.release()
                } catch (e: Exception) {
                    // nada
                }
            }

            // 3. Copiar los cuadros de la pista de video tal cual
            salida.delete()
            val mx = MediaMuxer(salida.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mx
            mx.setOrientationHint(rotacion)
            val destinoPista = mx.addTrack(formato)
            mx.start()
            muxerIniciado = true

            extractor.selectTrack(pistaVideo)
            val maxEntrada = if (formato.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                formato.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            } else 0
            val buffer = ByteBuffer.allocate(maxOf(maxEntrada, 2 * 1024 * 1024))
            val info = MediaCodec.BufferInfo()
            while (true) {
                buffer.clear()
                val tam = extractor.readSampleData(buffer, 0)
                if (tam < 0) break
                info.offset = 0
                info.size = tam
                info.presentationTimeUs = extractor.sampleTime
                info.flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else 0
                mx.writeSampleData(destinoPista, buffer, info)
                extractor.advance()
            }

            mx.stop()
            muxerIniciado = false
            salida.exists() && salida.length() > 0
        } catch (e: Exception) {
            LogStore.anotar(c, "No se pudo quitar el audio del video: ${e.message}")
            if (muxerIniciado) {
                try {
                    muxer?.stop()
                } catch (x: Exception) {
                    // nada
                }
            }
            salida.delete()
            false
        } finally {
            try {
                muxer?.release()
            } catch (e: Exception) {
                // nada
            }
            try {
                extractor.release()
            } catch (e: Exception) {
                // nada
            }
        }
    }

    @TargetApi(28)
    private fun esAnimacion(f: File): Boolean {
        return try {
            val d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(f)) { decoder, info, _ ->
                // Pequeña, solo para comprobar el tipo
                decoder.setTargetSize(maxOf(1, info.size.width / 8), maxOf(1, info.size.height / 8))
            }
            d is AnimatedImageDrawable
        } catch (e: Exception) {
            false
        }
    }

    // Aplica los efectos guardados a la foto original y guarda el resultado (solo imágenes).
    fun generarFinal(c: Context, m: Metodo): Boolean {
        return try {
            val original = cargar(c, m) ?: return false
            val resultado = Efectos.procesar(original, Ajustes.efecto(c, m))
            archivoFinal(c, m).outputStream().use {
                resultado.compress(Bitmap.CompressFormat.JPEG, 92, it)
            }
            true
        } catch (e: Exception) {
            LogStore.anotar(c, "Error al aplicar efectos: ${e.message}")
            false
        }
    }

    // Copia la foto elegida a la carpeta de la app, ya recortada al tamaño de la pantalla.
    fun guardarDesdeUri(c: Context, uri: Uri, m: Metodo): Boolean {
        return try {
            val dm = c.resources.displayMetrics
            val w = dm.widthPixels
            val h = dm.heightPixels

            // 1. Medir la foto sin cargarla entera
            val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            c.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, medidas)
            }
            var reduccion = 1
            while (medidas.outWidth / (reduccion * 2) >= w && medidas.outHeight / (reduccion * 2) >= h) {
                reduccion *= 2
            }

            // 2. Cargarla reducida
            val opciones = BitmapFactory.Options().apply { inSampleSize = reduccion }
            var imagen = c.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opciones)
            } ?: return false

            // 3. Enderezarla si la cámara la guardó girada
            val grados = c.contentResolver.openInputStream(uri)?.use { leerRotacion(it) } ?: 0
            if (grados != 0) {
                val giro = Matrix().apply { postRotate(grados.toFloat()) }
                imagen = Bitmap.createBitmap(imagen, 0, 0, imagen.width, imagen.height, giro, true)
            }

            // 4. Recortarla al tamaño exacto de la pantalla y guardarla
            imagen = recortarCentrado(imagen, w, h)
            archivo(c, m).outputStream().use { imagen.compress(Bitmap.CompressFormat.JPEG, 92, it) }

            // 5. Ahora este fondo es una imagen (se borra la animación anterior, si había)
            limpiarOtros(c, m, "imagen")

            // 6. Aplicar los efectos que ya tenga ese fondo
            generarFinal(c, m)
            true
        } catch (e: Exception) {
            LogStore.anotar(c, "Error al guardar la foto: ${e.message}")
            false
        }
    }

    // (Ya no se usa: el fondo animado dibuja las fotos directamente.)
    fun aplicar(c: Context, m: Metodo, forzar: Boolean = false): Boolean {
        return try {
            val wm = WallpaperManager.getInstance(c)
            if (!forzar &&
                Ajustes.ultimoMetodo(c) == m.name &&
                Ajustes.ultimoIdFondo(c) == wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
            ) return true

            val imagen = cargarFinal(c, m) ?: return false
            wm.setBitmap(imagen, null, true, WallpaperManager.FLAG_SYSTEM)
            Ajustes.setUltimoAplicado(c, m.name, wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM))
            true
        } catch (e: Exception) {
            LogStore.anotar(c, "Error al poner el fondo: ${e.message}")
            false
        }
    }

    private fun leerRotacion(entrada: InputStream): Int {
        return try {
            val exif = ExifInterface(entrada)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (e: Exception) {
            0
        }
    }

    private fun recortarCentrado(origen: Bitmap, w: Int, h: Int): Bitmap {
        val escala = maxOf(w.toFloat() / origen.width, h.toFloat() / origen.height)
        val sw = (origen.width * escala).toInt().coerceAtLeast(w)
        val sh = (origen.height * escala).toInt().coerceAtLeast(h)
        val escalada = Bitmap.createScaledBitmap(origen, sw, sh, true)
        return Bitmap.createBitmap(escalada, (sw - w) / 2, (sh - h) / 2, w, h)
    }
}

// Todo lo que toca las clases de animación (que solo existen desde Android 9) está aquí.
@TargetApi(28)
object Animacion {

    fun esAnimada(d: Drawable?) = Build.VERSION.SDK_INT >= 28 && d is AnimatedImageDrawable

    // Para el fondo: repite sin parar y avisa por "llamada" cuando hay un cuadro nuevo.
    fun configurar(d: Drawable?, llamada: Drawable.Callback) {
        if (Build.VERSION.SDK_INT >= 28 && d is AnimatedImageDrawable) {
            d.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            d.callback = llamada
        }
    }

    // Para las vistas previas de la app: repite sin parar y empieza.
    fun reproducir(d: Drawable?) {
        if (Build.VERSION.SDK_INT >= 28 && d is AnimatedImageDrawable) {
            d.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            d.start()
        }
    }

    fun iniciar(d: Drawable?) {
        if (Build.VERSION.SDK_INT >= 28 && d is AnimatedImageDrawable && !d.isRunning) d.start()
    }

    fun detener(d: Drawable?) {
        if (Build.VERSION.SDK_INT >= 28 && d is AnimatedImageDrawable && d.isRunning) d.stop()
    }

    fun soltar(d: Drawable?) {
        if (d == null) return
        detener(d)
        d.callback = null
    }
}
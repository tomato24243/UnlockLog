package com.example.unlocklog

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Guarda cada evento con la hora exacta (con milisegundos) en un archivo de texto
// y también en logcat (etiqueta "UnlockLog").
object LogStore {

    private val formato = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private fun archivo(context: Context) =
        File(context.applicationContext.filesDir, "eventos.txt")

    @Synchronized
    fun anotar(context: Context, evento: String) {
        val linea = "${formato.format(Date())}  $evento"
        Log.d("UnlockLog", linea)
        try {
            archivo(context).appendText(linea + "\n")
        } catch (e: Exception) {
            Log.e("UnlockLog", "No se pudo escribir el archivo", e)
        }
    }

    @Synchronized
    fun leer(context: Context): String {
        val f = archivo(context)
        return if (f.exists()) f.readText() else "(sin eventos todavía)"
    }

    @Synchronized
    fun borrar(context: Context) {
        archivo(context).delete()
    }
}
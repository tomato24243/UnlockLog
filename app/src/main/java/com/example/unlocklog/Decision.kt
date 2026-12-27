package com.example.unlocklog

import android.content.Context
import android.os.SystemClock
import java.util.Locale

data class Resultado(val metodo: Metodo, val motivo: String)

// Decide si el desbloqueo fue con PIN o con huella/rostro.
//  1) Si llegó "PIN correcto" hace menos de 5 s  -> PIN.
//  2) Si no, si pasó más del umbral desde que se encendió la pantalla -> PIN.
//  3) Si no -> huella o rostro.
// Devuelve null si no hay datos suficientes.
object Decision {

    fun decidir(c: Context): Resultado? {
        val ahora = SystemClock.elapsedRealtime()
        val umbral = Ajustes.umbralSeg(c)
        val desdePin = (ahora - EstadoDesbloqueo.pinOkMs) / 1000f
        val tardo = (ahora - EstadoDesbloqueo.pantallaOnMs) / 1000f
        val tardoTexto = String.format(Locale.US, "%.1f", tardo)

        val resultado = when {
            EstadoDesbloqueo.pinOkMs != 0L && desdePin < 5f ->
                Resultado(Metodo.PIN, "aviso de PIN correcto")
            EstadoDesbloqueo.pantallaOnMs == 0L ->
                null
            tardo > umbral ->
                Resultado(Metodo.PIN, "tardó $tardoTexto s")
            else ->
                Resultado(Metodo.BIOMETRIA, "tardó $tardoTexto s")
        }
        EstadoDesbloqueo.pinOkMs = 0L
        return resultado
    }
}
package com.example.unlocklog

import android.content.Context

// Guarda las preferencias de la app (tiempo límite, último desbloqueo, efectos...)
object Ajustes {

    private fun p(c: Context) =
        c.applicationContext.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    fun activo(c: Context) = p(c).getBoolean("activo", false)
    fun setActivo(c: Context, v: Boolean) = p(c).edit().putBoolean("activo", v).apply()

    // Segundos entre "pantalla encendida" y "desbloqueo" a partir de los cuales se cuenta como PIN
    fun umbralSeg(c: Context) = p(c).getFloat("umbral", 4f)
    fun setUmbralSeg(c: Context, v: Float) = p(c).edit().putFloat("umbral", v).apply()

    // Formato: "Método|motivo|hora en milisegundos"
    fun ultimaDecision(c: Context): String = p(c).getString("decision", "") ?: ""
    fun setUltimaDecision(c: Context, v: String) = p(c).edit().putString("decision", v).apply()

    // Qué fondo está puesto ahora
    fun ultimoMetodo(c: Context): String = p(c).getString("ult_metodo", "") ?: ""
    fun ultimoIdFondo(c: Context): Int = p(c).getInt("ult_id", -1)
    fun setUltimoAplicado(c: Context, metodo: String, id: Int) =
        p(c).edit().putString("ult_metodo", metodo).putInt("ult_id", id).apply()

    // Si el fondo es una imagen fija ("imagen") o un GIF/WebP animado ("animado")
    fun tipo(c: Context, m: Metodo): String = p(c).getString("${m.name}_tipo", "imagen") ?: "imagen"
    fun setTipo(c: Context, m: Metodo, v: String) = p(c).edit().putString("${m.name}_tipo", v).apply()

    // Efectos de cada fondo (uno distinto para PIN y para huella/rostro)
    fun efecto(c: Context, m: Metodo): Efecto {
        val p = p(c)
        val k = m.name
        val porDefecto = Efecto()
        return Efecto(
            filtro = p.getInt("${k}_filtro", porDefecto.filtro),
            tinte = p.getInt("${k}_tinte", porDefecto.tinte),
            tinteFuerza = p.getInt("${k}_tinteFuerza", porDefecto.tinteFuerza),
            desenfoque = p.getInt("${k}_desenfoque", porDefecto.desenfoque),
            oscurecer = p.getInt("${k}_oscurecer", porDefecto.oscurecer),
            transicion = p.getInt("${k}_transicion", porDefecto.transicion)
        )
    }

    fun setEfecto(c: Context, m: Metodo, e: Efecto) {
        val k = m.name
        p(c).edit()
            .putInt("${k}_filtro", e.filtro)
            .putInt("${k}_tinte", e.tinte)
            .putInt("${k}_tinteFuerza", e.tinteFuerza)
            .putInt("${k}_desenfoque", e.desenfoque)
            .putInt("${k}_oscurecer", e.oscurecer)
            .putInt("${k}_transicion", e.transicion)
            .apply()
    }
}

// Datos "de hace unos segundos" que comparten el receptor del administrador y el servicio.
object EstadoDesbloqueo {
    @Volatile var pinOkMs: Long = 0L        // cuándo llegó el aviso de PIN correcto
    @Volatile var pantallaOnMs: Long = 0L   // cuándo se encendió la pantalla
}
package com.example.unlocklog

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

// Lo que necesita cualquier "pantalla" de fondo para que se le pueda cambiar la imagen.
interface Conmutable {
    fun mostrar(m: Metodo)   // cambia de fondo (con la transición elegida)
    fun fijar(m: Metodo)     // cambia de fondo sin transición
    fun recargar()           // vuelve a cargar los fondos (por si cambiaron o cambiaron los efectos)
    fun actualizarEstado() {} // vuelve a decidir si el video debe correr (por ejemplo, al desbloquear)
}

// Punto de unión: el administrador, la app y el servicio le piden cambios al fondo desde aquí.
object PuenteFondo {
    private val motores = CopyOnWriteArrayList<Conmutable>()

    fun registrar(x: Conmutable) { motores.add(x) }
    fun quitar(x: Conmutable) { motores.remove(x) }
    fun mostrar(m: Metodo) { for (x in motores) x.mostrar(m) }
    fun fijar(m: Metodo) { for (x in motores) x.fijar(m) }
    fun recargar() { for (x in motores) x.recargar() }
    fun actualizarEstado() { for (x in motores) x.actualizarEstado() }
    fun hayMotores() = motores.isNotEmpty()
}

// Fondo animado: guarda los dos fondos (imágenes con efectos, GIF/WebP animados o videos)
// y cambia entre ellos al instante.
//
// Todo se dibuja con OpenGL (LienzoGL). El video se reproduce en una superficie propia
// (un SurfaceTexture). Solo existe UN reproductor a la vez: se crea cuando toca mostrar
// un video y se destruye al dejarlo.
//
// El video CORRE en el escritorio (con el teléfono desbloqueado, que es donde se ve) y se PAUSA
// mientras el teléfono está bloqueado, porque ahí el escritorio está tapado. Mientras está
// bloqueado se queda en el primer cuadro, y al desbloquear arranca desde el principio.
//
// Idea para que el cambio no se vea:
//  - Al encender la pantalla (con el teléfono bloqueado) se pone el fondo de HUELLA/ROSTRO.
//  - Si pasa el tiempo límite sin desbloquear, se cambia al fondo de PIN.
//  - Como el inicio está tapado por la pantalla de bloqueo, estos cambios no se ven.
//  - Al desbloquear, el fondo correcto ya está puesto.
class FondoVivoService : WallpaperService() {

    private val manejador = Handler(Looper.getMainLooper())

    // Se ejecuta cuando se cumple el tiempo límite y el teléfono sigue bloqueado
    private val cambioPorTiempo = Runnable {
        if (pantallaBloqueada()) {
            LogStore.anotar(this, "pasó el tiempo sin desbloquear -> fondo PIN")
            PuenteFondo.mostrar(Metodo.PIN)
        }
    }

    private fun pantallaBloqueada(): Boolean {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return km.isKeyguardLocked && pm.isInteractive
    }

    private val receptor = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {

                Intent.ACTION_SCREEN_ON -> {
                    EstadoDesbloqueo.pantallaOnMs = SystemClock.elapsedRealtime()
                    manejador.removeCallbacks(cambioPorTiempo)
                    if (pantallaBloqueada()) {
                        val umbral = Ajustes.umbralSeg(context)
                        PuenteFondo.mostrar(Metodo.BIOMETRIA)
                        manejador.postDelayed(cambioPorTiempo, (umbral * 1000).toLong())
                        LogStore.anotar(
                            context,
                            "pantalla encendida (bloqueada): fondo huella/rostro, " +
                                    "cambia a PIN en ${String.format(Locale.US, "%.1f", umbral)} s"
                        )
                    } else {
                        LogStore.anotar(context, "pantalla encendida (ya desbloqueada)")
                    }
                    PuenteFondo.actualizarEstado()
                }

                Intent.ACTION_SCREEN_OFF -> {
                    manejador.removeCallbacks(cambioPorTiempo)
                    LogStore.anotar(context, "pantalla apagada")
                    PuenteFondo.actualizarEstado()
                }

                Intent.ACTION_USER_PRESENT -> {
                    manejador.removeCallbacks(cambioPorTiempo)
                    val r = Decision.decidir(context)
                    if (r == null) {
                        LogStore.anotar(context, "=== DESBLOQUEO sin referencia de pantalla: no se cambia el fondo")
                        PuenteFondo.actualizarEstado()   // ya desbloqueado: el video arranca
                        return
                    }
                    LogStore.anotar(context, "=== DESBLOQUEO -> ${r.metodo.nombre} (${r.motivo})")
                    Ajustes.setUltimaDecision(
                        context, "${r.metodo.nombre}|${r.motivo}|${System.currentTimeMillis()}"
                    )
                    // Normalmente el fondo ya está puesto; solo cambia si la predicción falló
                    PuenteFondo.mostrar(r.metodo)
                    PuenteFondo.actualizarEstado()       // ya desbloqueado: el video arranca
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filtro = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receptor, filtro, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(receptor, filtro)
        }
        LogStore.anotar(this, "Fondo animado iniciado")
    }

    override fun onDestroy() {
        manejador.removeCallbacks(cambioPorTiempo)
        try {
            unregisterReceiver(receptor)
        } catch (e: Exception) {
            // ya estaba desregistrado
        }
        LogStore.anotar(this, "Fondo animado detenido")
        super.onDestroy()
    }

    override fun onCreateEngine(): Engine = Motor()

    inner class Motor : Engine(), Conmutable {

        private var gl: LienzoGL? = null                           // el dibujante OpenGL (uno por superficie)
        private val imagenes = HashMap<Metodo, Bitmap?>()          // fondos que son imagen
        private val animados = HashMap<Metodo, Drawable?>()        // fondos que son GIF/WebP animado
        private val conVideo = HashSet<Metodo>()                   // fondos que son video
        private var jugador: MediaPlayer? = null                   // solo existe uno a la vez
        private var listo = false                                  // el reproductor ya está preparado
        private var yaSeVe = false                                 // el video ya mostró su primer cuadro
        private val previas = HashMap<Metodo, Bitmap?>()           // foto que tapa el hueco mientras carga el video
        private var conectado: Metodo? = null                      // de qué fondo es el reproductor
        private var superficieLista = false
        private var actual: Metodo = Metodo.BIOMETRIA
        private var animador: ValueAnimator? = null                // transición en curso
        private var dibujando = false

        // La animación (GIF) avisa por aquí cuando hay un cuadro nuevo que dibujar.
        private val llamada = object : Drawable.Callback {
            override fun invalidateDrawable(who: Drawable) {
                if (!dibujando && animador == null && isVisible) dibujar()
            }

            override fun scheduleDrawable(who: Drawable, what: Runnable, cuando: Long) {
                manejador.postAtTime(what, who, cuando)
            }

            override fun unscheduleDrawable(who: Drawable, what: Runnable) {
                manejador.removeCallbacks(what, who)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(false)
            actual = if (Ajustes.ultimoMetodo(this@FondoVivoService) == Metodo.PIN.name) {
                Metodo.PIN
            } else {
                Metodo.BIOMETRIA
            }
            cargarFondos()
            PuenteFondo.registrar(this)
        }

        override fun onDestroy() {
            detenerTransicion()
            liberarAnimaciones()
            soltarVideo()
            gl?.liberar()
            gl = null
            PuenteFondo.quitar(this)
            super.onDestroy()
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            superficieLista = true
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            // El video se suelta antes de que se libere el dibujante
            soltarVideo()
            gl?.liberar()
            gl = try {
                LienzoGL(holder.surface, width, height, manejador) {
                    // Llegó un cuadro nuevo del video
                    if (isVisible && animador == null && !dibujando) dibujar()
                }
            } catch (e: Exception) {
                LogStore.anotar(this@FondoVivoService, "No se pudo iniciar OpenGL: ${e.message}")
                null
            }
            superficieLista = true
            aplicarActual()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            superficieLista = false
            soltarVideo()      // el video se suelta antes de liberar OpenGL
            gl?.liberar()
            gl = null
            super.onSurfaceDestroyed(holder)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            // Las animaciones y los videos solo corren mientras el fondo se está viendo (ahorra batería)
            actualizarAnimaciones(null)
            // Si el video se soltó por un error, se intenta crear de nuevo al volver a verse
            if (visible && superficieLista && actual in conVideo) conectarVideo(actual)
            actualizarVideo()
            if (visible) dibujar()
        }

        // ----- Conmutable -----
        override fun mostrar(m: Metodo) {
            if (m == actual) return
            val de = actual
            detenerTransicion()
            actual = m
            Ajustes.setUltimoAplicado(this@FondoVivoService, m.name, 0)

            // Los fondos animados y los videos no tienen transición (los efectos son solo para imágenes)
            val conMovimiento = animados[m] != null || m in conVideo || de in conVideo
            val tipo = if (conMovimiento) 0 else Ajustes.efecto(this@FondoVivoService, m).transicion
            if (tipo == 0 || !isVisible) {
                aplicarActual()
                return
            }

            // Durante la transición se mueven los dos fondos
            actualizarAnimaciones(de)
            animador = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 320
                addUpdateListener { v ->
                    val t = v.animatedValue as Float
                    dibujar { pintarTransicion(de, m, t, tipo) }
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        animador = null
                        aplicarActual()
                    }
                })
                start()
            }
        }

        override fun fijar(m: Metodo) {
            detenerTransicion()
            actual = m
            aplicarActual()
        }

        override fun recargar() {
            cargarFondos()
            gl?.olvidarTexturas()
            aplicarActual()
        }

        override fun actualizarEstado() {
            actualizarVideo()
        }

        // ----- Carga -----
        private fun detenerTransicion() {
            animador?.removeAllListeners()
            animador?.cancel()
            animador = null
        }

        private fun liberarAnimaciones() {
            for (d in animados.values) Animacion.soltar(d)
            animados.clear()
        }

        private fun cargarFondos() {
            liberarAnimaciones()
            soltarVideo()
            conVideo.clear()
            previas.clear()
            val ancho = this@FondoVivoService.resources.displayMetrics.widthPixels
            for (m in Metodo.values()) {
                animados[m] = null
                imagenes[m] = null
                when {
                    Fondos.esVideo(this@FondoVivoService, m) -> {
                        conVideo.add(m)
                        previas[m] = Fondos.cargarPrevia(this@FondoVivoService, m)?.let { ajustarAPantalla(it) }
                    }
                    Fondos.esAnimado(this@FondoVivoService, m) -> {
                        val d = Fondos.cargarAnimado(this@FondoVivoService, m, ancho)
                        Animacion.configurar(d, llamada)
                        animados[m] = d
                    }
                    else -> imagenes[m] = Fondos.cargarFinal(this@FondoVivoService, m)
                }
            }
        }

        // ----- Video -----
        // Recorta y amplía la vista previa para que llene la pantalla igual que el video.
        private fun ajustarAPantalla(b: Bitmap): Bitmap {
            val dm = this@FondoVivoService.resources.displayMetrics
            val escala = maxOf(dm.widthPixels.toFloat() / b.width, dm.heightPixels.toFloat() / b.height)
            val w = minOf(b.width, maxOf(1, (dm.widthPixels / escala).toInt()))
            val h = minOf(b.height, maxOf(1, (dm.heightPixels / escala).toInt()))
            val recorte = Bitmap.createBitmap(b, (b.width - w) / 2, (b.height - h) / 2, w, h)
            return Bitmap.createScaledBitmap(recorte, dm.widthPixels, dm.heightPixels, true)
        }

        // Destruye el reproductor actual (si hay).
        private fun soltarVideo() {
            val mp = jugador
            jugador = null
            listo = false
            yaSeVe = false
            conectado = null
            try {
                mp?.release()
            } catch (e: Exception) {
                // nada
            }
        }

        // Crea el reproductor del fondo "m" (o ninguno, si m es null). Sin sonido y en bucle.
        private fun conectarVideo(m: Metodo?) {
            if (conectado == m) return
            soltarVideo()
            if (m == null) return
            val destino = gl?.superficieVideo ?: return

            val mp = MediaPlayer()
            jugador = mp
            conectado = m
            try {
                mp.setSurface(destino)   // primero la superficie, luego preparar
                mp.setDataSource(Fondos.archivoVideo(this@FondoVivoService, m).path)
                mp.isLooping = true
                mp.setVolume(0f, 0f)
                mp.setOnPreparedListener {
                    if (jugador === mp) {
                        listo = true
                        try {
                            mp.seekTo(0)   // deja puesto el primer cuadro aunque esté en pausa
                        } catch (e: Exception) {
                            // nada
                        }
                        actualizarVideo()
                    }
                }
                mp.setOnInfoListener { _, que, _ ->
                    if (jugador === mp && que == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                        yaSeVe = true
                        if (isVisible && animador == null) dibujar()
                    }
                    false
                }
                mp.setOnErrorListener { _, que, extra ->
                    LogStore.anotar(this@FondoVivoService, "Error del video ${m.nombre}: $que / $extra")
                    if (jugador === mp) soltarVideo()   // un reproductor con error ya no sirve
                    true
                }
                mp.prepareAsync()
            } catch (e: Exception) {
                LogStore.anotar(this@FondoVivoService, "No se pudo preparar el video: ${e.message}")
                soltarVideo()
            }
        }

        // El video corre solo si el fondo se está viendo Y el teléfono está DESBLOQUEADO
        // (en el escritorio). Con el teléfono bloqueado se pausa y vuelve al primer cuadro,
        // así al desbloquear arranca siempre desde el principio.
        private fun actualizarVideo() {
            val mp = jugador ?: return
            if (!listo) return
            try {
                if (isVisible && !pantallaBloqueada()) {
                    if (!mp.isPlaying) mp.start()
                } else {
                    if (mp.isPlaying) {
                        mp.pause()
                        mp.seekTo(0)
                    }
                }
            } catch (e: Exception) {
                LogStore.anotar(this@FondoVivoService, "Error del video: ${e.message}")
            }
        }

        // ----- Qué se ve en la pantalla -----
        // Pone el fondo actual: si es un video se crea su reproductor, y en todo caso se dibuja.
        private fun aplicarActual() {
            if (!superficieLista) return
            conectarVideo(if (actual in conVideo) actual else null)
            dibujar()
            actualizarAnimaciones(null)
            actualizarVideo()
        }

        // Pone en marcha la animación del fondo que se ve (y de "tambien", si se indica); detiene las demás.
        private fun actualizarAnimaciones(tambien: Metodo?) {
            for ((m, d) in animados) {
                if (d == null) continue
                if (isVisible && (m == actual || m == tambien)) Animacion.iniciar(d) else Animacion.detener(d)
            }
        }

        // ----- Dibujo (imágenes, GIF y video, todo con OpenGL) -----
        // Prepara el cuadro, deja que "pintor" dibuje, y lo publica.
        private fun dibujar(pintor: () -> Unit = { pintar(actual, 0f, 255) }) {
            val g = gl ?: return
            if (!superficieLista) return
            dibujando = true
            try {
                g.empezar()
                pintor()
                g.terminar()
            } catch (e: Exception) {
                LogStore.anotar(this@FondoVivoService, "Error al dibujar: ${e.message}")
            } finally {
                dibujando = false
            }
        }

        private fun pintarTransicion(de: Metodo, a: Metodo, t: Float, tipo: Int) {
            if (tipo == 1) {
                // Desvanecer: la foto nueva aparece poco a poco encima de la anterior
                pintar(de, 0f, 255)
                pintar(a, 0f, (t * 255).toInt())
            } else {
                // Deslizar: la foto nueva entra desde la derecha empujando a la anterior
                val ancho = (gl?.ancho ?: 0).toFloat()
                pintar(de, -ancho * t, 255)
                pintar(a, ancho * (1f - t), 255)
            }
        }

        private fun pintar(m: Metodo, dx: Float, alfa: Int) {
            val g = gl ?: return

            if (m in conVideo) {
                val mp = jugador
                if (mp != null && conectado == m && listo && yaSeVe) {
                    g.video(mp.videoWidth, mp.videoHeight, dx, alfa)
                } else {
                    previas[m]?.let { g.imagen(it, dx, alfa) }   // en vez de pantalla negra
                }
                return
            }

            val animado = animados[m]
            if (animado != null) {
                g.animado(dx, alfa) { lienzo -> pintarAnimado(lienzo, animado) }
                return
            }

            val imagen = imagenes[m]
            if (imagen != null) g.imagen(imagen, dx, alfa)
        }

        // Dibuja el cuadro actual de la animación, ampliado para llenar todo el lienzo.
        private fun pintarAnimado(lienzo: Canvas, animado: Drawable) {
            val cw = lienzo.width
            val ch = lienzo.height
            val iw = maxOf(1, animado.intrinsicWidth).toFloat()
            val ih = maxOf(1, animado.intrinsicHeight).toFloat()
            val escala = maxOf(cw / iw, ch / ih)
            val w = (iw * escala).toInt()
            val h = (ih * escala).toInt()
            val x = (cw - w) / 2
            val y = (ch - h) / 2
            animado.setBounds(x, y, x + w, y + h)
            animado.alpha = 255
            animado.draw(lienzo)
        }
    }
}
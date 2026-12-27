package com.example.unlocklog

import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity() {

    // ---------- Colores ----------
    private val cFondoA = Color.parseColor("#0E1020")
    private val cFondoB = Color.parseColor("#1B1744")
    private val cTarjeta = Color.parseColor("#1C2147")
    private val cBorde = Color.parseColor("#2E3466")
    private val cMarco = Color.parseColor("#141737")
    private val cTexto = Color.parseColor("#F4F5FF")
    private val cSuave = Color.parseColor("#A9AEDB")
    private val cApagado = Color.parseColor("#6B7099")
    private val cAcento1 = Color.parseColor("#8B6CFF")   // violeta: PIN
    private val cAcento2 = Color.parseColor("#3DDCC8")   // turquesa: huella o rostro

    // ---------- Vistas que se actualizan ----------
    private lateinit var textoEstado: TextView
    private lateinit var detalleEstado: TextView
    private lateinit var puntoEstado: View
    private lateinit var botonEstablecer: TextView
    private lateinit var textoUmbral: TextView
    private lateinit var textoUltimo: TextView
    private lateinit var botonAdmin: TextView
    private val vistaFondo = HashMap<Metodo, ImageView>()
    private val vistaVacio = HashMap<Metodo, TextView>()
    private val botonesEfectos = HashMap<Metodo, TextView>()
    private val etiquetasTipo = HashMap<Metodo, TextView>()

    private var metodoPendiente: Metodo? = null

    // =====================================================================
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val contenido = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(32))
        }
        val scroll = ScrollView(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(cFondoA, cFondoB)
            )
            isFillViewport = true
            addView(contenido)
        }

        // Para que el contenido no quede debajo de la barra de estado ni de navegación
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            val arriba: Int
            val abajo: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars())
                arriba = b.top
                abajo = b.bottom
            } else {
                arriba = insets.systemWindowInsetTop
                abajo = insets.systemWindowInsetBottom
            }
            contenido.setPadding(dp(20), arriba + dp(24), dp(20), abajo + dp(32))
            insets
        }

        // ----- Encabezado -----
        contenido.addView(tv("Fondos por desbloqueo", 28f, cTexto, true))
        contenido.addView(
            tv("Un fondo para tu PIN y otro para tu huella o rostro.", 14f, cSuave, false),
            params(top = 6)
        )

        // ----- Estado -----
        contenido.addView(construirEstado(), params(top = 20))

        // ----- Fondos -----
        contenido.addView(etiqueta("TUS FONDOS"), params(top = 26))
        val filaFondos = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        filaFondos.addView(
            tarjetaFondo(Metodo.PIN, cAcento1),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(6)
            }
        )
        filaFondos.addView(
            tarjetaFondo(Metodo.BIOMETRIA, cAcento2),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(6)
            }
        )
        contenido.addView(filaFondos, params(top = 10))
        contenido.addView(tv("Toca una imagen, un GIF o un video para cambiarlo.", 12f, cSuave, false), params(top = 8))

        // ----- Sensibilidad -----
        contenido.addView(etiqueta("AJUSTE"), params(top = 26))
        contenido.addView(construirUmbral(), params(top = 10))

        // ----- Último desbloqueo -----
        contenido.addView(etiqueta("ÚLTIMO DESBLOQUEO"), params(top = 26))
        contenido.addView(construirUltimo(), params(top = 10))

        // ----- Requisitos -----
        contenido.addView(etiqueta("REQUISITOS"), params(top = 26))
        contenido.addView(construirRequisitos(), params(top = 10))

        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refrescar()
    }

    override fun onPause() {
        super.onPause()
        for (v in vistaFondo.values) Animacion.detener(v.drawable)
    }

    // =====================================================================
    //  Secciones
    // =====================================================================

    private fun construirEstado(): LinearLayout {
        val fila = tarjeta()
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL

        puntoEstado = View(this)
        fila.addView(puntoEstado, LinearLayout.LayoutParams(dp(10), dp(10)).apply {
            rightMargin = dp(12)
        })

        val columna = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textoEstado = tv("", 16f, cTexto, true)
        detalleEstado = tv("", 12f, cSuave, false)
        columna.addView(textoEstado)
        columna.addView(detalleEstado, params(top = 2))
        fila.addView(columna, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        botonEstablecer = pastilla("Establecer", cAcento1) { establecerFondo() }
        fila.addView(botonEstablecer)
        return fila
    }

    private fun tarjetaFondo(m: Metodo, acento: Int): LinearLayout {
        val t = tarjeta()
        t.setPadding(dp(12), dp(12), dp(12), dp(12))

        // Etiqueta con punto de color
        val titulo = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titulo.addView(
            View(this).apply { background = circulo(acento) },
            LinearLayout.LayoutParams(dp(8), dp(8)).apply { rightMargin = dp(8) }
        )
        titulo.addView(tv(m.nombre, 14f, cTexto, true))
        t.addView(titulo)

        // Vista previa tipo pantalla de teléfono
        val marco = FrameLayout(this).apply {
            background = redondo(cMarco, 16)
            clipToOutline = true
            outlineProvider = esquinas(16)
            setOnClickListener { pedirImagen(m) }
        }
        val imagen = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val vacio = tv("+\nElegir foto, GIF o video", 13f, acento, true).apply { gravity = Gravity.CENTER }
        marco.addView(
            imagen,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        marco.addView(
            vacio,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        val etiquetaTipo = tv("ANIMADO", 10f, Color.WHITE, true).apply {
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = redondo(Color.parseColor("#99000000"), 10)
            letterSpacing = 0.06f
            visibility = View.GONE
        }
        marco.addView(
            etiquetaTipo,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                setMargins(dp(8), dp(8), dp(8), dp(8))
            }
        )
        etiquetasTipo[m] = etiquetaTipo
        vistaFondo[m] = imagen
        vistaVacio[m] = vacio

        val anchoTarjeta = (resources.displayMetrics.widthPixels - dp(40) - dp(12)) / 2
        val alto = ((anchoTarjeta - dp(24)) * 1.8f).toInt()
        t.addView(marco, params(h = alto, top = 10))

        // Botones en una sola fila: probar el cambio y editar los efectos
        val botonProbar = pastilla("Probar", acento) { probar(m) }
        val botonEfectos = pastilla("Efectos", acento) { abrirEditor(m, acento) }
        botonesEfectos[m] = botonEfectos
        for (b in listOf(botonProbar, botonEfectos)) b.setPadding(dp(4), dp(8), dp(4), dp(8))
        val filaBotones = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        filaBotones.addView(
            botonProbar,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(4)
            }
        )
        filaBotones.addView(
            botonEfectos,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(4)
            }
        )
        t.addView(filaBotones, params(top = 12))
        return t
    }

    private fun construirUmbral(): LinearLayout {
        val t = tarjeta()
        t.addView(tv("Tiempo para considerar PIN", 16f, cTexto, true))
        t.addView(
            tv(
                "Si pasa más tiempo que este entre que se enciende la pantalla y el desbloqueo, se cuenta como PIN.",
                12f, cSuave, false
            ),
            params(top = 4)
        )

        textoUmbral = tv("", 18f, cAcento1, true)

        val barra = SeekBar(this)
        barra.max = 80   // de 2.0 s a 10.0 s, en pasos de 0.1
        barra.progress = ((Ajustes.umbralSeg(this) - 2f) * 10).toInt().coerceIn(0, 80)
        barra.progressTintList = ColorStateList.valueOf(cAcento1)
        barra.thumbTintList = ColorStateList.valueOf(cAcento1)
        textoUmbral.text = formatoSeg(2f + barra.progress / 10f)
        barra.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progreso: Int, delUsuario: Boolean) {
                val seg = 2f + progreso / 10f
                textoUmbral.text = formatoSeg(seg)
                if (delUsuario) Ajustes.setUmbralSeg(this@MainActivity, seg)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        val fila = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fila.addView(barra, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fila.addView(textoUmbral, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(12) })
        t.addView(fila, params(top = 10))
        return t
    }

    private fun construirUltimo(): LinearLayout {
        val t = tarjeta()
        textoUltimo = tv("", 15f, cTexto, false)
        t.addView(textoUltimo)
        t.addView(
            pastilla("Ver registro", cSuave) { verRegistro() },
            params(w = ViewGroup.LayoutParams.WRAP_CONTENT, top = 12)
        )
        return t
    }

    private fun construirRequisitos(): LinearLayout {
        val t = tarjeta()

        botonAdmin = pastilla("Activar", cAcento1) {
            if (adminActivo()) {
                Toast.makeText(this, "Ya está activo", Toast.LENGTH_SHORT).show()
            } else {
                activarAdministrador()
            }
        }
        val fila = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val columna = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        columna.addView(tv("Administrador de dispositivo", 15f, cTexto, true))
        columna.addView(
            tv("Avisa antes de terminar el desbloqueo cuando escribes el PIN", 12f, cSuave, false),
            params(top = 2)
        )
        fila.addView(columna, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fila.addView(botonAdmin)
        t.addView(fila)

        t.addView(
            tv(
                "Al establecer el fondo, elige \"Pantalla de inicio\" para no tocar el fondo de bloqueo.",
                12f, cSuave, false
            ),
            params(top = 14)
        )
        return t
    }

    // =====================================================================
    //  Editor de efectos
    // =====================================================================

    private fun abrirEditor(m: Metodo, acento: Int, inicial: Efecto = Ajustes.efecto(this, m)) {
        if (!Fondos.existe(this, m)) {
            Toast.makeText(this, "Primero elige la foto", Toast.LENGTH_SHORT).show()
            return
        }
        if (Fondos.esAnimado(this, m) || Fondos.esVideo(this, m)) {
            Toast.makeText(this, "Los efectos solo están disponibles para imágenes", Toast.LENGTH_SHORT).show()
            return
        }
        val base = Fondos.cargar(this, m, 4) ?: return
        var ef = inicial

        val cont = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        val scroll = ScrollView(this).apply { addView(cont) }
        val dialogo = AlertDialog.Builder(this).setView(scroll).create()

        cont.addView(tv("Efectos · ${m.nombre}", 20f, cTexto, true))

        // Vista previa en vivo
        val vista = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = redondo(cMarco, 16)
            clipToOutline = true
            outlineProvider = esquinas(16)
        }
        val anchoVista = (resources.displayMetrics.widthPixels * 0.40f).toInt()
        cont.addView(
            vista,
            params(w = anchoVista, h = (anchoVista * 1.8f).toInt(), top = 14).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        )
        fun actualizar() {
            vista.setImageBitmap(Efectos.procesar(base, ef))
        }
        actualizar()

        // ----- Tinte (solo se ve si el filtro es "Tinte") -----
        val panelTinte = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (ef.filtro == 3) View.VISIBLE else View.GONE
        }
        val colores = listOf("#8B6CFF", "#3DDCC8", "#FF6FB5", "#FFA94D", "#4DA3FF", "#7BE06A")
            .map { Color.parseColor(it) }
        val filaColores = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun pintarColores() {
            filaColores.removeAllViews()
            for (color in colores) {
                val elegido = color == ef.tinte
                val punto = View(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(color)
                        if (elegido) setStroke(dp(3), Color.WHITE)
                    }
                    setOnClickListener {
                        ef = ef.copy(tinte = color)
                        pintarColores()
                        actualizar()
                    }
                }
                filaColores.addView(punto, LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                    rightMargin = dp(10)
                })
            }
        }
        pintarColores()
        panelTinte.addView(filaColores, params(top = 12))
        panelTinte.addView(
            deslizador("Intensidad del tinte", 100, ef.tinteFuerza, acento, "%") { v ->
                ef = ef.copy(tinteFuerza = v)
                actualizar()
            },
            params(top = 12)
        )

        // ----- Filtro -----
        cont.addView(etiqueta("FILTRO"), params(top = 22))
        cont.addView(
            selector(listOf("Ninguno", "Blanco y negro", "Sepia", "Tinte"), ef.filtro, acento) { i ->
                ef = ef.copy(filtro = i)
                panelTinte.visibility = if (i == 3) View.VISIBLE else View.GONE
                actualizar()
            },
            params(top = 8)
        )
        cont.addView(panelTinte, params())

        // ----- Desenfoque y oscurecer -----
        cont.addView(etiqueta("DESENFOQUE Y OSCURECER"), params(top = 22))
        cont.addView(
            deslizador("Desenfoque", 100, ef.desenfoque, acento, "") { v ->
                ef = ef.copy(desenfoque = v)
                actualizar()
            },
            params(top = 10)
        )
        cont.addView(
            deslizador("Oscurecer", 80, ef.oscurecer, acento, "%") { v ->
                ef = ef.copy(oscurecer = v)
                actualizar()
            },
            params(top = 14)
        )

        // ----- Transición -----
        cont.addView(etiqueta("TRANSICIÓN AL APARECER ESTE FONDO"), params(top = 22))
        cont.addView(
            selector(listOf("Ninguna", "Desvanecer", "Deslizar"), ef.transicion, acento) { i ->
                ef = ef.copy(transicion = i)
            },
            params(top = 8)
        )

        // ----- Botones -----
        val botones = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        botones.addView(pastilla("Restablecer", cSuave) {
            dialogo.dismiss()
            abrirEditor(m, acento, Efecto())
        })
        botones.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        botones.addView(pastilla("Cancelar", cSuave) { dialogo.dismiss() })
        val guardar = pastilla("Guardar", cFondoA) {
            val efectoFinal = ef
            Thread {
                Ajustes.setEfecto(this, m, efectoFinal)
                val ok = Fondos.generarFinal(this, m)
                runOnUiThread {
                    if (ok) PuenteFondo.recargar()
                    refrescar()
                    dialogo.dismiss()
                    Toast.makeText(
                        this,
                        if (ok) "Efectos guardados" else "No se pudieron guardar",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }.start()
        }
        guardar.background = redondo(acento, 20)
        guardar.setTextColor(cFondoA)
        botones.addView(guardar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(8) })
        cont.addView(botones, params(top = 26))

        dialogo.show()
        dialogo.window?.apply {
            setBackgroundDrawable(redondo(cFondoB, 26))
            setLayout(
                (resources.displayMetrics.widthPixels * 0.94f).toInt(),
                (resources.displayMetrics.heightPixels * 0.88f).toInt()
            )
        }
    }

    // Fila de opciones: una sola puede estar elegida.
    private fun selector(
        opciones: List<String>,
        inicial: Int,
        acento: Int,
        alElegir: (Int) -> Unit
    ): HorizontalScrollView {
        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(fila)
        }
        var elegido = inicial
        fun dibujar() {
            fila.removeAllViews()
            opciones.forEachIndexed { i, texto ->
                fila.addView(
                    chip(texto, i == elegido, acento) {
                        elegido = i
                        dibujar()
                        alElegir(i)
                    },
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = dp(8) }
                )
            }
        }
        dibujar()
        return scroll
    }

    // Título con valor a la derecha y una barra deslizante debajo.
    private fun deslizador(
        titulo: String,
        maximo: Int,
        inicial: Int,
        acento: Int,
        sufijo: String,
        alCambiar: (Int) -> Unit
    ): LinearLayout {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val encabezado = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val valor = tv("$inicial$sufijo", 14f, acento, true)
        encabezado.addView(
            tv(titulo, 15f, cTexto, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        encabezado.addView(valor)

        val barra = SeekBar(this)
        barra.max = maximo
        barra.progress = inicial
        barra.progressTintList = ColorStateList.valueOf(acento)
        barra.thumbTintList = ColorStateList.valueOf(acento)
        barra.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progreso: Int, delUsuario: Boolean) {
                valor.text = "$progreso$sufijo"
                if (delUsuario) alCambiar(progreso)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        col.addView(encabezado)
        col.addView(barra, params(top = 4))
        return col
    }

    // =====================================================================
    //  Acciones
    // =====================================================================

    private fun establecerFondo() {
        if (!Fondos.existe(this, Metodo.PIN) || !Fondos.existe(this, Metodo.BIOMETRIA)) {
            Toast.makeText(this, "Primero elige los dos fondos", Toast.LENGTH_SHORT).show()
            return
        }
        if (esNuestroFondo()) {
            Toast.makeText(this, "Ya está establecido", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(this@MainActivity, FondoVivoService::class.java)
            )
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            // Si el teléfono no abre la vista previa directa, se abre la lista de fondos animados
            startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        }
    }

    private fun pedirImagen(m: Metodo) {
        metodoPendiente = m
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        startActivityForResult(Intent.createChooser(intent, "Elige una foto, un GIF o un video"), 100)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        val m = metodoPendiente
        if (requestCode == 100 && resultCode == RESULT_OK && uri != null && m != null) {
            Toast.makeText(this, "Procesando…", Toast.LENGTH_SHORT).show()
            Thread {
                val ok = Fondos.guardarVideoDesdeUri(this, uri, m) ||
                        Fondos.guardarAnimadoDesdeUri(this, uri, m) ||
                        Fondos.guardarDesdeUri(this, uri, m)
                runOnUiThread {
                    if (ok) {
                        PuenteFondo.recargar()   // el fondo animado carga la foto nueva
                    } else {
                        Toast.makeText(this, "No se pudo usar ese archivo", Toast.LENGTH_SHORT).show()
                    }
                    refrescar()
                }
            }.start()
        }
    }

    // Te lleva al inicio y ahí se ve el cambio de fondo, con su transición.
    private fun probar(m: Metodo) {
        if (!Fondos.existe(this, m)) {
            Toast.makeText(this, "Primero elige la foto", Toast.LENGTH_SHORT).show()
            return
        }
        if (!PuenteFondo.hayMotores()) {
            Toast.makeText(this, "Primero pulsa Establecer", Toast.LENGTH_SHORT).show()
            return
        }
        val otro = if (m == Metodo.PIN) Metodo.BIOMETRIA else Metodo.PIN
        startActivity(
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        val reloj = Handler(Looper.getMainLooper())
        reloj.postDelayed({ PuenteFondo.fijar(otro) }, 450)   // deja puesto el otro fondo
        reloj.postDelayed({ PuenteFondo.mostrar(m) }, 1300)   // y cambia a este, con su transición
    }

    private fun activarAdministrador() {
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(
                DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                ComponentName(this@MainActivity, AdminReceiver::class.java)
            )
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Solo se usa para saber si el PIN se escribió bien o mal."
            )
        }
        startActivity(intent)
    }

    private fun verRegistro() {
        val lineas = LogStore.leer(this).trim().lines().takeLast(60).reversed().joinToString("\n")
        val texto = TextView(this).apply {
            text = lineas
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        AlertDialog.Builder(this)
            .setTitle("Registro")
            .setView(ScrollView(this).apply { addView(texto) })
            .setPositiveButton("Cerrar", null)
            .setNeutralButton("Borrar") { _, _ -> LogStore.borrar(this) }
            .show()
    }

    // =====================================================================
    //  Actualizar la pantalla
    // =====================================================================

    private fun adminActivo(): Boolean {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return dpm.isAdminActive(ComponentName(this, AdminReceiver::class.java))
    }

    private fun esNuestroFondo(): Boolean {
        val info = WallpaperManager.getInstance(this).wallpaperInfo ?: return false
        return info.packageName == packageName && info.serviceName == FondoVivoService::class.java.name
    }

    private fun refrescar() {
        // Estado general
        val activo = esNuestroFondo()
        textoEstado.text = if (activo) "Activo" else "Sin establecer"
        detalleEstado.text = if (activo) {
            "El fondo cambia al instante al desbloquear"
        } else {
            "Elige tus fotos y pulsa Establecer"
        }
        puntoEstado.background = circulo(if (activo) cAcento2 else cApagado)
        if (activo) {
            estiloPastilla(botonEstablecer, "Listo", cAcento2)
        } else {
            estiloPastilla(botonEstablecer, "Establecer", cAcento1)
        }

        // Vistas previas (imagen con sus efectos, GIF en movimiento, o primer cuadro del video)
        for (m in Metodo.values()) {
            val animado = Fondos.esAnimado(this, m)
            val video = Fondos.esVideo(this, m)
            val vista = vistaFondo[m]
            if (animado) {
                val d = Fondos.cargarAnimado(this, m, 360)
                vista?.setImageDrawable(d)
                Animacion.reproducir(d)
            } else if (video) {
                vista?.setImageBitmap(Fondos.cargarPrevia(this, m))
            } else {
                vista?.setImageBitmap(Fondos.cargarFinal(this, m, 2))
            }
            vistaVacio[m]?.visibility = if (Fondos.existe(this, m)) View.GONE else View.VISIBLE
            etiquetasTipo[m]?.text = if (video) "VIDEO" else "ANIMADO"
            etiquetasTipo[m]?.visibility = if (animado || video) View.VISIBLE else View.GONE
            botonesEfectos[m]?.alpha = if (animado || video) 0.35f else 1f
        }

        // Último desbloqueo
        val d = Ajustes.ultimaDecision(this).split("|")
        if (d.size == 3) {
            val hace = DateUtils.getRelativeTimeSpanString(
                d[2].toLongOrNull() ?: 0L, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS
            )
            textoUltimo.text = "${d[0]} · ${d[1]}\n$hace"
        } else {
            textoUltimo.text = "Todavía no hay desbloqueos registrados."
        }

        // Requisitos
        if (adminActivo()) {
            estiloPastilla(botonAdmin, "Activo", cAcento2)
        } else {
            estiloPastilla(botonAdmin, "Activar", cAcento1)
        }
    }

    // =====================================================================
    //  Herramientas de diseño
    // =====================================================================

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun formatoSeg(s: Float) = String.format(Locale.US, "%.1f s", s)

    private fun tv(t: String, tam: Float, color: Int, negrita: Boolean) = TextView(this).apply {
        text = t
        textSize = tam
        setTextColor(color)
        if (negrita) typeface = Typeface.DEFAULT_BOLD
    }

    private fun etiqueta(t: String) = tv(t, 12f, cSuave, true).apply { letterSpacing = 0.12f }

    private fun params(
        w: Int = ViewGroup.LayoutParams.MATCH_PARENT,
        h: Int = ViewGroup.LayoutParams.WRAP_CONTENT,   // en píxeles
        top: Int = 0                                     // en dp
    ) = LinearLayout.LayoutParams(w, h).apply { topMargin = dp(top) }

    private fun tarjeta() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = redondo(cTarjeta, 22, cBorde)
    }

    private fun redondo(color: Int, radio: Int, borde: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radio).toFloat()
        if (borde != null) setStroke(dp(1), borde)
    }

    private fun circulo(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun esquinas(radio: Int) = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, dp(radio).toFloat())
        }
    }

    private fun pastilla(texto: String, color: Int, accion: () -> Unit): TextView =
        TextView(this).apply {
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { accion() }
            estiloPastilla(this, texto, color)
        }

    private fun estiloPastilla(v: TextView, texto: String, color: Int) {
        v.text = texto
        v.setTextColor(color)
        v.background = redondo(Color.TRANSPARENT, 20, color)
    }

    // Opción de un selector: rellena si está elegida, con borde si no.
    private fun chip(texto: String, activo: Boolean, acento: Int, accion: () -> Unit): TextView =
        TextView(this).apply {
            text = texto
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            if (activo) {
                setTextColor(cFondoA)
                background = redondo(acento, 20)
            } else {
                setTextColor(cSuave)
                background = redondo(Color.TRANSPARENT, 20, cBorde)
            }
            setOnClickListener { accion() }
        }
}
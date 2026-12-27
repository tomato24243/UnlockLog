package com.example.unlocklog

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

// Dibuja imágenes, cuadros de GIF y video sobre la superficie del fondo usando OpenGL.
// El video llega por "superficieVideo", que es independiente de la superficie de la pantalla.
class LienzoGL(
    ventana: Surface,
    val ancho: Int,
    val alto: Int,
    manejador: Handler,
    alTenerCuadro: () -> Unit
) {
    private val dpy: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val ctx: EGLContext
    private val sup: EGLSurface
    private val prog2D: Int
    private val progOES: Int
    private val texVideo: Int
    private val texAnim: Int
    private val st: SurfaceTexture
    val superficieVideo: Surface

    private val texturas = HashMap<Bitmap, Int>()
    @Volatile private var hayCuadro = false
    private var buffer: Bitmap? = null
    private var lienzoBuffer: Canvas? = null
    private val tm = FloatArray(16)
    private val voltear = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, -1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 1f, 0f, 1f
    )
    private val vertices: FloatBuffer =
        ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            position(0)
        }

    init {
        val ver = IntArray(2)
        EGL14.eglInitialize(dpy, ver, 0, ver, 1)
        val atributos = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        EGL14.eglChooseConfig(dpy, atributos, 0, configs, 0, 1, n, 0)
        val cfg = configs[0] ?: throw RuntimeException("Sin configuración EGL")
        ctx = EGL14.eglCreateContext(
            dpy, cfg, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
        )
        sup = EGL14.eglCreateWindowSurface(dpy, cfg, ventana, intArrayOf(EGL14.EGL_NONE), 0)
        if (sup == EGL14.EGL_NO_SURFACE) throw RuntimeException("Sin superficie EGL")
        EGL14.eglMakeCurrent(dpy, sup, sup, ctx)

        prog2D = programa(FS_2D)
        progOES = programa(FS_OES)
        texVideo = nuevaTextura(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        texAnim = nuevaTextura(GLES20.GL_TEXTURE_2D)
        st = SurfaceTexture(texVideo)
        st.setOnFrameAvailableListener(
            SurfaceTexture.OnFrameAvailableListener {
                hayCuadro = true
                alTenerCuadro()
            }, manejador
        )
        superficieVideo = Surface(st)
    }

    // ----- Un cuadro -----
    fun empezar() {
        EGL14.eglMakeCurrent(dpy, sup, sup, ctx)
        GLES20.glViewport(0, 0, ancho, alto)
        GLES20.glClearColor(0.055f, 0.063f, 0.125f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }

    fun terminar() {
        EGL14.eglSwapBuffers(dpy, sup)
    }

    // ----- Qué dibujar -----
    fun imagen(b: Bitmap, dx: Float, alfa: Int) {
        val tex = texturas.getOrPut(b) {
            val t = nuevaTextura(GLES20.GL_TEXTURE_2D)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
            t
        }
        quad(prog2D, GLES20.GL_TEXTURE_2D, tex, b.width.toFloat() / b.height, dx, alfa, voltear)
    }

    // "pintar" dibuja el cuadro actual del GIF en un Canvas normal (de un Bitmap del tamaño de la pantalla)
    fun animado(dx: Float, alfa: Int, pintar: (Canvas) -> Unit) {
        var b = buffer
        if (b == null) {
            b = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
            buffer = b
            lienzoBuffer = Canvas(b)
        }
        val c = lienzoBuffer!!
        c.drawColor(0, PorterDuff.Mode.CLEAR)
        pintar(c)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texAnim)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
        quad(prog2D, GLES20.GL_TEXTURE_2D, texAnim, ancho.toFloat() / alto, dx, alfa, voltear)
    }

    fun video(vw: Int, vh: Int, dx: Float, alfa: Int) {
        if (!hayCuadro) return
        st.updateTexImage()
        st.getTransformMatrix(tm)
        val ca = if (vw > 0 && vh > 0) vw.toFloat() / vh else ancho.toFloat() / alto
        quad(progOES, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texVideo, ca, dx, alfa, tm)
    }

    // Borra las texturas de las imágenes (cuando se recargan los fondos)
    fun olvidarTexturas() {
        EGL14.eglMakeCurrent(dpy, sup, sup, ctx)
        for (t in texturas.values) GLES20.glDeleteTextures(1, intArrayOf(t), 0)
        texturas.clear()
    }

    // Antes de llamar a esto, el MediaPlayer ya debe haber soltado "superficieVideo".
    fun liberar() {
        try {
            EGL14.eglMakeCurrent(dpy, sup, sup, ctx)
            for (t in texturas.values) GLES20.glDeleteTextures(1, intArrayOf(t), 0)
            texturas.clear()
            GLES20.glDeleteTextures(2, intArrayOf(texVideo, texAnim), 0)
        } catch (e: Exception) {
            // nada
        }
        try { superficieVideo.release() } catch (e: Exception) { }
        try { st.release() } catch (e: Exception) { }
        EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(dpy, sup)
        EGL14.eglDestroyContext(dpy, ctx)
        buffer = null
    }

    // ----- Interno -----
    private fun quad(prog: Int, destino: Int, tex: Int, ca: Float, dx: Float, alfa: Int, matriz: FloatArray) {
        GLES20.glUseProgram(prog)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(destino, tex)

        // Llenar toda la pantalla recortando lo que sobre
        val sa = ancho.toFloat() / alto
        var ex = 1f
        var ey = 1f
        if (ca > sa) ex = ca / sa else ey = sa / ca

        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "s"), 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "a"), alfa / 255f)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "esc"), ex, ey)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "mov"), dx * 2f / ancho, 0f)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(prog, "tm"), 1, false, matriz, 0)

        val lp = GLES20.glGetAttribLocation(prog, "p")
        GLES20.glEnableVertexAttribArray(lp)
        GLES20.glVertexAttribPointer(lp, 2, GLES20.GL_FLOAT, false, 0, vertices)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(lp)
    }

    private fun nuevaTextura(destino: Int): Int {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(destino, t[0])
        GLES20.glTexParameteri(destino, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(destino, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(destino, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(destino, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return t[0]
    }

    private fun shader(tipo: Int, codigo: String): Int {
        val s = GLES20.glCreateShader(tipo)
        GLES20.glShaderSource(s, codigo)
        GLES20.glCompileShader(s)
        return s
    }

    private fun programa(fragmento: String): Int {
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, VS))
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fragmento))
        GLES20.glLinkProgram(p)
        return p
    }

    companion object {
        private const val VS = """
            attribute vec2 p;
            uniform vec2 esc;
            uniform vec2 mov;
            uniform mat4 tm;
            varying vec2 t;
            void main() {
                gl_Position = vec4(p * esc + mov, 0.0, 1.0);
                vec2 uv = (p + 1.0) * 0.5;
                t = (tm * vec4(uv, 0.0, 1.0)).xy;
            }
        """
        private const val FS_2D = """
            precision mediump float;
            uniform sampler2D s;
            uniform float a;
            varying vec2 t;
            void main() { gl_FragColor = vec4(texture2D(s, t).rgb, a); }
        """
        private const val FS_OES = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES s;
            uniform float a;
            varying vec2 t;
            void main() { gl_FragColor = vec4(texture2D(s, t).rgb, a); }
        """
    }
}
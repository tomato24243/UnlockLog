package com.example.unlocklog

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock

// Android avisa a este receptor cuando se escribe el PIN (bien o mal).
// Solo avisa de "PIN correcto" si antes hubo un fallo.
class AdminReceiver : DeviceAdminReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PASSWORD_SUCCEEDED -> {
                EstadoDesbloqueo.pinOkMs = SystemClock.elapsedRealtime()
                LogStore.anotar(context, ">>> PIN CORRECTO (aviso del sistema)")
                // El teléfono sigue en la pantalla de bloqueo: el fondo del inicio no se ve todavía,
                // así que se puede cambiar ya, antes de que termine el desbloqueo.
                PuenteFondo.mostrar(Metodo.PIN)
            }
            ACTION_PASSWORD_FAILED ->
                LogStore.anotar(context, ">>> PIN INCORRECTO (aviso del sistema)")
        }
        super.onReceive(context, intent)
    }

    override fun onEnabled(context: Context, intent: Intent) {
        LogStore.anotar(context, "Administrador activado")
    }

    override fun onDisabled(context: Context, intent: Intent) {
        LogStore.anotar(context, "Administrador desactivado")
    }
}
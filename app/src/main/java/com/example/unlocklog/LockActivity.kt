package com.example.unlocklog

import android.app.Activity
import android.app.admin.DeviceAdminInfo
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.widget.Toast

// Actividad sin pantalla: se abre, bloquea el teléfono y se cierra al instante.
// El asistente (Google/Gemini) la abre cuando dices "abre Bloquear".
class LockActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = ComponentName(this, AdminReceiver::class.java)

        when {
            !dpm.isAdminActive(admin) ->
                Toast.makeText(
                    this, "Primero activa el administrador en UnlockLog", Toast.LENGTH_LONG
                ).show()

            !dpm.hasGrantedPolicy(admin, DeviceAdminInfo.USES_POLICY_FORCE_LOCK) ->
                Toast.makeText(
                    this,
                    "Desactiva y vuelve a activar el administrador (falta el permiso de bloqueo)",
                    Toast.LENGTH_LONG
                ).show()

            else -> {
                LogStore.anotar(this, "Bloqueo por comando (lockNow)")
                dpm.lockNow()
            }
        }

        finish()
    }
}
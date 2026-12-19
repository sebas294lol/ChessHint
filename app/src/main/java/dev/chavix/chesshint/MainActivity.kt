package dev.chavix.chesshint

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {
    private lateinit var info: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 60, 40, 40) }
        info = TextView(this).apply { textSize = 14f }
        root.addView(info)
        root.addView(Button(this).apply {
            text = "1. Permiso de superposición"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        })
        root.addView(Button(this).apply {
            text = "2. Iniciar (pedirá permiso de captura)"
            setOnClickListener { start() }
        })
        setContentView(root)

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
    }

    override fun onResume() {
        super.onResume()
        val engine = File(applicationInfo.nativeLibraryDir, "libstockfish.so")
        info.text = buildString {
            appendLine("Superposición: " + if (Settings.canDrawOverlays(this@MainActivity)) "concedida" else "FALTA")
            appendLine("Motor: " + if (engine.exists()) "libstockfish.so presente" else "FALTA libstockfish.so (ver README)")
            appendLine()
            appendLine("Uso: abre Chess.com con la posición inicial, pulsa Auto (o Tablero para marcarlo a mano), pon Abajo según tu color y pulsa Aprender.")
        }
    }

    private fun start() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Concede primero el permiso de superposición", Toast.LENGTH_LONG).show()
            return
        }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE)
    }

    @Deprecated("framework callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_CAPTURE) return
        if (resultCode != RESULT_OK || data == null) {
            Toast.makeText(this, "Captura de pantalla denegada", Toast.LENGTH_LONG).show()
            return
        }
        val svc = Intent(this, CaptureService::class.java)
            .putExtra(CaptureService.EXTRA_RESULT_CODE, resultCode)
            .putExtra(CaptureService.EXTRA_DATA, data)
        startForegroundService(svc)
        moveTaskToBack(true)
    }

    companion object { private const val REQ_CAPTURE = 100 }
}

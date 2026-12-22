package dev.chavix.chesshint

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Brand.BG_TOP
        window.navigationBarColor = Brand.BG

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui.dp(this@MainActivity, 18f)
            setPadding(p, Ui.dp(this@MainActivity, 28f), p, p)
        }

        page.addView(TextView(this).apply {
            text = "\u265E ${Brand.NAME}"
            textSize = 34f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Brand.TEXT)
        })
        page.addView(TextView(this).apply {
            text = "by ${Brand.AUTHOR} \u00B7 ${Brand.TAGLINE} \u2728"
            textSize = 15f
            setTextColor(Brand.CYAN)
            setPadding(0, 0, 0, Ui.dp(this@MainActivity, 14f))
        })

        statusText = TextView(this).apply { textSize = 14f; setTextColor(Brand.TEXT) }
        page.addView(card("\uD83D\uDEE0\uFE0F Estado", statusText))

        page.addView(Ui.pill(this, "1\uFE0F\u20E3  Permiso de superposici\u00F3n", false, 16f, 56f) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }, buttonLp())
        page.addView(Ui.pill(this, "2\uFE0F\u20E3  Iniciar ChessHint \uD83D\uDE80", true, 16f, 56f) { start() }, buttonLp())

        page.addView(card("\uD83D\uDCD6 C\u00F3mo se usa", body(
            "1. Abre Chess.com con una partida nueva (posici\u00F3n inicial).\n" +
                "2. Pulsa \uD83D\uDD0E Auto: aparece un marco verde alrededor del tablero.\n" +
                "3. Pulsa \uD83E\uDDE0 Aprender: detecta tu color y las piezas.\n" +
                "4. Listo: la flecha rosa marca la jugada cuando es tu turno."
        )))
        page.addView(card("\uD83C\uDFAE Modos del panel (solo uno a la vez)", body(
            "\uD83C\uDFAF Normal: la mejor jugada del motor.\n" +
                "\uD83D\uDCCA ELO: juega como un jugador de ELO ${Elo.MIN}\u2013${Elo.MAX} (escala de Stockfish).\n" +
                "\uD83C\uDFAD Estrategia: ataque, posicional, cambios, gambito (libro de aperturas) o rey ahogado.\n" +
                "\uD83D\uDC64 Jugadores: Magnus, Fischer, Hikaru, Tal, Capablanca, Karpov, Kasparov.\n\n" +
                "Ojo: los jugadores y las estrategias son un estilo aproximado hecho con reglas sobre Stockfish; no es una copia de su juego real."
        )))
        page.addView(TextView(this).apply {
            text = "Hecho para ${Brand.HANDLE} \u2665  \u00B7  v${versionName()}"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Brand.TEXT_DIM)
            setPadding(0, Ui.dp(this@MainActivity, 14f), 0, Ui.dp(this@MainActivity, 8f))
        })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Brand.BG_TOP, Brand.BG))
            addView(page)
        }
        setContentView(scroll)

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (_: Exception) { "?" }

    private fun buttonLp() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { setMargins(0, Ui.dp(this@MainActivity, 5f), 0, Ui.dp(this@MainActivity, 5f)) }

    private fun body(text: String) = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(Brand.TEXT)
        setLineSpacing(0f, 1.15f)
    }

    private fun card(title: String, content: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val p = Ui.dp(this@MainActivity, 14f)
        setPadding(p, p, p, p)
        background = Ui.shape(Brand.CARD, Ui.dp(this@MainActivity, 18f).toFloat(), 0x33FFFFFF, Ui.dp(this@MainActivity, 1f))
        addView(TextView(this@MainActivity).apply {
            text = title
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Brand.GOLD)
            setPadding(0, 0, 0, Ui.dp(this@MainActivity, 6f))
        })
        addView(content)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, Ui.dp(this@MainActivity, 6f), 0, Ui.dp(this@MainActivity, 6f)) }
    }

    override fun onResume() {
        super.onResume()
        val engine = File(applicationInfo.nativeLibraryDir, "libstockfish.so")
        val overlay = Settings.canDrawOverlays(this)
        statusText.text = buildString {
            appendLine((if (overlay) "\u2705" else "\u274C") + " Superposici\u00F3n: " + if (overlay) "concedida" else "FALTA (paso 1)")
            append((if (engine.exists()) "\u2705" else "\u274C") + " Motor: " + if (engine.exists()) "Stockfish presente" else "FALTA libstockfish.so (ver README)")
        }
    }

    private fun start() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Concede primero el permiso de superposici\u00F3n", Toast.LENGTH_LONG).show()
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

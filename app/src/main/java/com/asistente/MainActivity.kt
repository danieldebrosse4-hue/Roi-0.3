package com.asistente

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.TextView
import java.text.Normalizer
import java.util.Locale

class MainActivity : Activity(), RecognitionListener {
    private lateinit var texto: TextView
    private lateinit var voz: TextToSpeech
    private lateinit var oido: SpeechRecognizer
    private val reloj = Handler(Looper.getMainLooper())
    private var activo = false
    private var esperaHasta = 0L

    private val escuchar = Runnable {
        if (!activo || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return@Runnable
        if (voz.isSpeaking) {
            programar(500)
        } else {
            oido.startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
            )
        }
    }

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        texto = TextView(this).apply {
            textSize = 22f
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            text = "Di: Roi, y tu orden"
        }
        setContentView(texto)
        voz = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) voz.language = Locale("es", "ES") }
        oido = SpeechRecognizer.createSpeechRecognizer(this)
        oido.setRecognitionListener(this)
        requestPermissions(
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS), 1
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun programar(ms: Long) {
        reloj.removeCallbacks(escuchar)
        reloj.postDelayed(escuchar, ms)
    }

    override fun onResume() {
        super.onResume()
        activo = true
        if (Settings.canDrawOverlays(this)) startForegroundService(Intent(this, Burbuja::class.java))
        if (intent.getBooleanExtra("activar", false)) {
            intent.removeExtra("activar")
            esperaHasta = System.currentTimeMillis() + 10000
            decir("Dime")
        }
        programar(500)
    }

    override fun onPause() {
        activo = false
        reloj.removeCallbacks(escuchar)
        oido.cancel()
        super.onPause()
    }

    override fun onDestroy() {
        oido.destroy()
        voz.shutdown()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(codigo: Int, permisos: Array<out String>, resultados: IntArray) {
        super.onRequestPermissionsResult(codigo, permisos, resultados)
        programar(500)
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }

    override fun onResults(datos: Bundle?) {
        val frase = datos?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
        if (frase != null) {
            texto.text = "Oí: $frase"
            procesar(limpiar(frase))
        }
        programar(1000)
    }

    override fun onError(error: Int) {
        if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) oido.cancel()
        programar(1000)
    }

    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onPartialResults(partialResults: Bundle?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}

    private fun procesar(f: String) {
        val clave = Regex("\\b(roi|roy)\\b").find(f)
        if (clave != null) {
            val orden = f.substring(clave.range.last + 1).trim(' ', ',', '.')
            if (orden.isEmpty()) {
                esperaHasta = System.currentTimeMillis() + 8000
                decir("Dime")
            } else {
                esperaHasta = 0
                ejecutar(orden)
            }
        } else if (System.currentTimeMillis() < esperaHasta) {
            esperaHasta = 0
            ejecutar(f)
        }
    }

    private fun limpiar(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").trim()

    private fun ejecutar(f: String) {
        when {
            f.startsWith("abre ") -> abrir(f.removePrefix("abre ").trim())
            f.startsWith("llama a ") -> llamar(f.removePrefix("llama a ").trim())
            "siguiente" in f || "cambia la musica" in f || "cambia la cancion" in f ->
                musica(KeyEvent.KEYCODE_MEDIA_NEXT)
            "anterior" in f -> musica(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            "pausa" in f -> musica(KeyEvent.KEYCODE_MEDIA_PAUSE)
            "reproduce" in f || "continua" in f -> musica(KeyEvent.KEYCODE_MEDIA_PLAY)
            else -> decir("No entendí la orden: $f")
        }
    }

    private fun abrir(nombre: String) {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(i, 0)
            .map { limpiar(it.loadLabel(packageManager).toString()) to it.activityInfo.packageName }
        val app = apps.firstOrNull { it.first == nombre } ?: apps.firstOrNull { nombre in it.first }
        val abrirApp = app?.let { packageManager.getLaunchIntentForPackage(it.second) }
        if (abrirApp == null) return decir("No encontré la aplicación $nombre")
        decir("Abriendo $nombre")
        startActivity(abrirApp)
    }

    private fun llamar(nombre: String) {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED
        ) return decir("Necesito permiso de contactos y teléfono")

        val lista = mutableListOf<Pair<String, String>>()
        contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use {
            while (it.moveToNext()) {
                val n = it.getString(0) ?: continue
                val t = it.getString(1) ?: continue
                lista.add(limpiar(n) to t)
            }
        }
        val exactos = lista.filter { it.first == nombre }
        val posibles = exactos.ifEmpty { lista.filter { nombre in it.first } }
        val nombres = posibles.map { it.first }.distinct()
        when {
            nombres.isEmpty() -> decir("No encontré a $nombre")
            nombres.size > 1 -> decir("Hay varios: ${nombres.take(3).joinToString()}. Di el nombre completo")
            else -> {
                decir("Llamando a ${nombres[0]}")
                startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", posibles[0].second, null)))
            }
        }
    }

    private fun musica(tecla: Int) {
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, tecla))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, tecla))
        texto.text = "Listo"
    }

    private fun decir(mensaje: String) {
        texto.text = mensaje
        voz.speak(mensaje, TextToSpeech.QUEUE_FLUSH, null, "m")
    }
}

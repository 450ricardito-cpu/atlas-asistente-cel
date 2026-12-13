package com.rojascorp.atlasassistant

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var orbView: AtlasOrbView
    private lateinit var tvStatus: TextView
    private lateinit var tvMainMsg: TextView
    private lateinit var tvResponse: TextView
    private lateinit var etInput: EditText
    private lateinit var btnHandsFree: Button

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingGreeting: String? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var handsFree = true
    private var isListening = false
    private val client = OkHttpClient()
    private val history = mutableListOf<String>()

    companion object {
        private const val REQ_VOICE = 2001
        private const val REQ_AUDIO_PERM = 2002
        private const val PREFS = "atlas_prefs"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        orbView = findViewById(R.id.orbView)
        tvStatus = findViewById(R.id.tvStatus)
        tvMainMsg = findViewById(R.id.tvMainMsg)
        tvResponse = findViewById(R.id.tvResponse)
        etInput = findViewById(R.id.etInput)
        btnHandsFree = findViewById(R.id.btnHandsFree)

        tts = TextToSpeech(this, this)
        ensureAudioPermission()

        orbView.setOnClickListener { startVoiceInput() }
        findViewById<Button>(R.id.btnMic).setOnClickListener { startVoiceInput() }
        findViewById<Button>(R.id.btnSend).setOnClickListener {
            val t = etInput.text.toString().trim()
            if (t.isNotEmpty()) {
                etInput.setText("")
                handleCommand(t)
            }
        }
        findViewById<Button>(R.id.btnKey).setOnClickListener { showKeyDialog() }
        findViewById<Button>(R.id.btnTrading).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://atlas-2-qfphrrr5pbib9uubspqfs5.streamlit.app")))
        }
        btnHandsFree.setOnClickListener {
            handsFree = !handsFree
            btnHandsFree.text = if (handsFree) "Voz Auto: ON" else "Voz Auto: OFF"
            btnHandsFree.setTextColor(Color.parseColor(if (handsFree) "#22C55E" else "#94A3B8"))
        }

        etInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                val t = etInput.text.toString().trim()
                if (t.isNotEmpty()) {
                    etInput.setText("")
                    handleCommand(t)
                }
                true
            } else false
        }

        loadGreeting()
    }

    private fun ensureAudioPermission(): Boolean {
        return if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO_PERM)
            false
        } else true
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val ve = Locale("es", "VE")
            val res = tts?.setLanguage(ve)
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.setLanguage(Locale("es", "ES"))
            }
            tts?.setSpeechRate(1.30f)
            tts?.setPitch(1.05f)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    runOnUiThread {
                        orbView.speaking = true
                        tvStatus.text = "● HABLANDO"
                    }
                }
                override fun onDone(utteranceId: String?) {
                    runOnUiThread {
                        orbView.speaking = false
                        tvStatus.text = "● LISTO"
                        if (handsFree) {
                            orbView.postDelayed({ startVoiceInput() }, 450)
                        }
                    }
                }
                override fun onError(utteranceId: String?) {
                    runOnUiThread {
                        orbView.speaking = false
                        tvStatus.text = "● LISTO"
                    }
                }
            })
            ttsReady = true
            pendingGreeting?.let { speak(it) }
        }
    }

    private fun speak(text: String) {
        val clean = text.replace(Regex("[*_`#>-]+"), " ").replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return
        if (!ttsReady) {
            pendingGreeting = clean
            return
        }
        tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "atlas_${System.currentTimeMillis()}")
    }

    private fun loadGreeting() {
        CoroutineScope(Dispatchers.IO).launch {
            val temp = fetchTempC()
            val hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val saludo = when {
                hr < 12 -> "buenos días"
                hr < 19 -> "buenas tardes"
                else -> "buenas noches"
            }
            val clima = if (temp != null) " Hoy estamos a ${temp.toInt()} grados centígrados." else ""
            val msg = "¡Hola, $saludo! ¿Cómo va todo? Cuéntame qué vamos a hacer hoy.$clima"
            withContext(Dispatchers.Main) {
                tvMainMsg.text = msg
                speak(msg)
            }
        }
    }

    private fun fetchTempC(): Double? {
        return try {
            val req = Request.Builder()
                .url("https://api.open-meteo.com/v1/forecast?latitude=9.7457&longitude=-63.1832&current_weather=true")
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string() ?: return null
                JSONObject(body).getJSONObject("current_weather").getDouble("temperature")
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun startVoiceInput() {
        if (!ensureAudioPermission()) return
        if (isListening || orbView.speaking) return

        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            try {
                speechRecognizer?.destroy()
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            isListening = true
                            tvStatus.text = "● ESCUCHANDO..."
                        }
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {
                            isListening = false
                            tvStatus.text = "● PENSANDO..."
                        }
                        override fun onError(error: Int) {
                            isListening = false
                            tvStatus.text = "● LISTO (toca la esfera para hablar)"
                        }
                        override fun onResults(results: Bundle?) {
                            isListening = false
                            val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                            if (!spoken.isNullOrBlank()) {
                                handleCommand(spoken)
                            } else {
                                tvStatus.text = "● LISTO"
                            }
                        }
                        override fun onPartialResults(partialResults: Bundle?) {}
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-VE")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                }
                speechRecognizer?.startListening(intent)
                return
            } catch (_: Exception) {
                isListening = false
            }
        }

        // Respaldo con dialogo estándar si el dispositivo bloquea reconocimiento inline
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-VE")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Habla con ATLAS...")
        }
        try {
            startActivityForResult(intent, REQ_VOICE)
        } catch (_: Exception) {
            tvResponse.text = "Activa el reconocimiento de voz de Google en Ajustes para hablarle."
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VOICE && resultCode == Activity.RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                handleCommand(spoken)
            }
        }
    }

    private fun hasAllFilesPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else true
    }

    private fun requestAllFilesPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        }
    }

    private fun getPublicDirs(): List<File> = listOfNotNull(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
    )

    private fun organizePhoneFiles(): String {
        if (!hasAllFilesPermission()) {
            requestAllFilesPermission()
            return "Activa el permiso 'Permitir acceso a todos los archivos' en la pantalla que te abrí y vuelve a pedírmelo."
        }
        val categories = mapOf(
            "Fotos" to setOf("jpg", "jpeg", "png", "webp", "gif", "heic"),
            "Videos" to setOf("mp4", "mkv", "mov", "avi", "webm", "3gp"),
            "Documentos" to setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv"),
            "Audio" to setOf("mp3", "wav", "ogg", "m4a", "flac"),
            "Comprimidos" to setOf("zip", "rar", "7z", "tar", "gz"),
            "APKs" to setOf("apk")
        )
        var moved = 0
        for (dir in getPublicDirs()) {
            if (!dir.exists() || !dir.isDirectory) continue
            val children = dir.listFiles() ?: continue
            for (f in children) {
                if (!f.isFile || f.name.startsWith(".")) continue
                val ext = f.extension.lowercase()
                val cat = categories.entries.firstOrNull { ext in it.value }?.key ?: "Otros"
                val destDir = File(dir, cat)
                if (!destDir.exists()) destDir.mkdirs()
                var destFile = File(destDir, f.name)
                if (destFile.exists()) {
                    destFile = File(destDir, "${f.nameWithoutExtension}_${System.currentTimeMillis()}.${f.extension}")
                }
                if (f.renameTo(destFile)) moved++
            }
        }
        return "Listo, ya te organicé $moved archivos entre Descargas, Fotos, Videos y Documentos."
    }

    private fun searchPhoneFiles(query: String): String {
        if (!hasAllFilesPermission()) {
            requestAllFilesPermission()
            return "Activa el permiso de archivos para poder buscar en tu teléfono."
        }
        val q = query.trim().lowercase()
        val hits = mutableListOf<String>()
        for (dir in getPublicDirs()) {
            if (!dir.exists()) continue
            dir.walkTopDown().maxDepth(3).forEach { f ->
                if (f.isFile && q in f.name.lowercase() && hits.size < 8) {
                    hits.add("${dir.name}/${f.name}")
                }
            }
        }
        return if (hits.isEmpty()) {
            "No encontré archivos que coincidan con $query."
        } else {
            "Encontré ${hits.size} archivo(s): " + hits.joinToString(", ")
        }
    }

    private fun cleanBackgroundApps(): String {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val pkgs = packageManager.getInstalledApplications(0)
        for (app in pkgs) {
            if (app.packageName != packageName) {
                try { am.killBackgroundProcesses(app.packageName) } catch (_: Exception) {}
            }
        }
        try { startActivity(Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)) } catch (_: Exception) {}
        return "Liberé los procesos en caché que permite Android y te abrí la lista de apps para cerrar al instante cualquier app pesada."
    }

    private fun showKeyDialog() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val input = EditText(this).apply {
            hint = "Pega tu GEMINI_API_KEY"
            setText(prefs.getString("gemini_key", ""))
        }
        AlertDialog.Builder(this)
            .setTitle("Clave de Gemini")
            .setView(input)
            .setPositiveButton("Guardar") { _, _ ->
                prefs.edit().putString("gemini_key", input.text.toString().trim()).apply()
                tvResponse.text = "Clave guardada. Ya puedes hablar conmigo."
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun handleCommand(rawCmd: String) {
        val cleaned = rawCmd.replace(Regex("^(oye\\s+)?atlas[,\\s]*", RegexOption.IGNORE_CASE), "").trim()
        val cmd = if (cleaned.isNotEmpty()) cleaned else rawCmd
        tvResponse.text = "Tú: $rawCmd\n\nPensando..."

        val low = cmd.lowercase()
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        if (low.contains("organiza") || low.contains("acomoda")) {
            CoroutineScope(Dispatchers.IO).launch {
                val ans = organizePhoneFiles()
                withContext(Dispatchers.Main) {
                    tvResponse.text = "Tú: $rawCmd\n\nATLAS: $ans"
                    speak(ans)
                }
            }
            return
        }
        if (low.startsWith("busca ") || low.startsWith("buscar ") || low.startsWith("encuentra ")) {
            val q = cmd.substringAfter(" ").trim()
            CoroutineScope(Dispatchers.IO).launch {
                val ans = searchPhoneFiles(q)
                withContext(Dispatchers.Main) {
                    tvResponse.text = "Tú: $rawCmd\n\nATLAS: $ans"
                    speak(ans)
                }
            }
            return
        }
        if (low.contains("segundo plano") || low.contains("cierra app") || low.contains("cerrar app") || low.contains("limpia la ram") || low.contains("limpiar ram")) {
            val ans = cleanBackgroundApps()
            tvResponse.text = "Tú: $rawCmd\n\nATLAS: $ans"
            speak(ans)
            return
        }
        if (low.startsWith("anota ") || low.startsWith("anotar ")) {
            val note = cmd.substringAfter(" ").trim()
            val old = prefs.getString("notes", "") ?: ""
            val updated = "$old\n• $note".trim()
            prefs.edit().putString("notes", updated).apply()
            val ans = "Anotado en tus notas: $note"
            tvResponse.text = "Tú: $rawCmd\n\nATLAS: $ans"
            speak(ans)
            return
        }
        if (low.contains("mis notas") || low.contains("lee notas") || low.contains("lee mis notas")) {
            val notes = prefs.getString("notes", "") ?: ""
            val ans = if (notes.isEmpty()) "Todavía no tienes notas guardadas." else "Tus notas:\n$notes"
            tvResponse.text = "Tú: $rawCmd\n\nATLAS: $ans"
            speak(ans)
            return
        }
        if (low.contains("youtube")) {
            val q = low.replace("abre youtube", "").replace("busca en youtube", "").replace("youtube", "").trim()
            val url = if (q.isEmpty()) "https://m.youtube.com" else "https://m.youtube.com/results?search_query=${Uri.encode(q)}"
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            val ans = "Dale, abriendo YouTube."
            tvResponse.text = "Tú: $rawCmd\n\nATLAS: $ans"
            speak(ans)
            return
        }
        if (low.contains("trading") || low.contains("abre atlas")) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://atlas-2-qfphrrr5pbib9uubspqfs5.streamlit.app")))
            val ans = "Abriendo ATLAS Trading."
            tvResponse.text = "Tú: $rawCmd\n\nATLAS: $ans"
            speak(ans)
            return
        }

        val apiKey = prefs.getString("gemini_key", "") ?: ""
        if (apiKey.isEmpty()) {
            val ans = "Toca el botón Clave arriba para pegar tu clave gratuita de Gemini y poder conversar."
            tvResponse.text = "Tú: $rawCmd\n\nATLAS: $ans"
            speak(ans)
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            val ans = askGemini(apiKey, cmd)
            withContext(Dispatchers.Main) {
                tvResponse.text = "Tú: $rawCmd\n\nATLAS: $ans"
                speak(ans)
            }
        }
    }

    private fun askGemini(apiKey: String, prompt: String): String {
        history.add("Ricardo: $prompt")
        val ctx = history.takeLast(6).joinToString("\n")
        val sys = "Eres ATLAS, asistente personal de Ricardo en Venezuela. Hablas español venezolano fluido, natural y cercano. Responde en 1 a 3 frases directas sin asteriscos ni listas."
        val bodyJson = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply {
                            put("text", "$sys\n\n$ctx\n\nATLAS:")
                        })
                    })
                })
            })
        }
        return try {
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string() ?: return "Sin respuesta."
                val text = JSONObject(raw)
                    .getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                    .trim()
                history.add("ATLAS: $text")
                text
            }
        } catch (e: Exception) {
            "Hubo un error de red: ${e.message}"
        }
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }
}

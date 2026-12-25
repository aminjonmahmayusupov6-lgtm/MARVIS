package uz.marvis.app

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    // Replace this with the public URL of the Render service after deployment.
    private val apiBase = "https://marvis-api.onrender.com"
    private val http = OkHttpClient.Builder()
        .callTimeout(90, TimeUnit.SECONDS)
        .build()

    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var player: MediaPlayer? = null

    private var status by mutableStateOf("Tayyor")
    private var transcript by mutableStateOf("")
    private var answer by mutableStateOf("")
    private var recording by mutableStateOf(false)

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else status = "Mikrofon ruxsati berilmadi"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val navy = Color(0xFF07111F)
            val panel = Color(0xFF101F33)
            MaterialTheme(colorScheme = darkColorScheme(
                background = navy, surface = panel, primary = Color(0xFF36A7FF),
                onBackground = Color(0xFFEAF4FF), onSurface = Color(0xFFEAF4FF)
            )) {
                Surface(Modifier.fillMaxSize(), color = navy) {
                    Column(
                        Modifier.fillMaxSize().padding(22.dp).verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(Modifier.height(28.dp))
                        Text("M.A.R.V.I.S", style = MaterialTheme.typography.headlineLarge, color = Color(0xFF58B8FF))
                        Text("PERSONAL AI ASSISTANT", style = MaterialTheme.typography.labelMedium, color = Color.LightGray)
                        Spacer(Modifier.height(38.dp))
                        Box(
                            Modifier.size(190.dp).background(Color(0xFF123B63), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(Modifier.size(150.dp).background(Color(0xFF1765A0), CircleShape), contentAlignment = Alignment.Center) {
                                Text(if (recording) "●" else "M", style = MaterialTheme.typography.displayLarge, color = Color.White)
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Text(status, color = Color(0xFF79C7FF), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(24.dp))
                        Button(
                            onClick = { if (recording) stopAndProcess() else requestMic() },
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                            enabled = status != "Fikrlayapman..." && status != "Ovoz tayyorlanmoqda..."
                        ) {
                            Text(if (recording) "Yozishni tugatish" else "Gapirish uchun bosing")
                        }
                        Spacer(Modifier.height(26.dp))
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text("Siz aytdingiz", color = Color(0xFF79C7FF), style = MaterialTheme.typography.titleSmall)
                                Text(transcript.ifBlank { "Hozircha xabar yo‘q" })
                                Spacer(Modifier.height(16.dp))
                                Text("M.A.R.V.I.S javobi", color = Color(0xFF79C7FF), style = MaterialTheme.typography.titleSmall)
                                Text(answer.ifBlank { "Savolingizni ovoz orqali yuboring." })
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Text("Mikrofon faqat tugmani bosganingizda ishlaydi.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    private fun requestMic() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startRecording()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    @Suppress("DEPRECATION")
    private fun startRecording() {
        try {
            recordingFile = File(cacheDir, "marvis-recording.m4a")
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(128000)
            r.setAudioSamplingRate(44100)
            r.setOutputFile(recordingFile!!.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            recording = true
            status = "Tinglayapman..."
        } catch (e: Exception) {
            status = "Mikrofonni ishga tushirib bo‘lmadi"
            recording = false
        }
    }

    private fun stopAndProcess() {
        try {
            recorder?.stop()
            recorder?.release()
            recorder = null
            recording = false
            status = "Ovozni aniqlayapman..."
            val file = recordingFile ?: return
            lifecycleScope.launch {
                try {
                    val text = withContext(Dispatchers.IO) { transcribe(file) }
                    transcript = text
                    if (text.isBlank()) {
                        status = "Ovoz aniqlanmadi"
                        return@launch
                    }
                    status = "Fikrlayapman..."
                    val reply = withContext(Dispatchers.IO) { chat(text) }
                    answer = reply
                    status = "Ovoz tayyorlanmoqda..."
                    val audio = withContext(Dispatchers.IO) { synthesize(reply) }
                    playAudio(audio)
                    status = "Tayyor"
                } catch (e: Exception) {
                    status = "Xatolik: serverni tekshiring"
                }
            }
        } catch (e: Exception) {
            recorder?.release()
            recorder = null
            recording = false
            status = "Audio yozuvi yakunlanmadi"
        }
    }

    private fun transcribe(file: File): String {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("language", "uz")
            .addFormDataPart("file", file.name, file.asRequestBody("audio/mp4".toMediaType()))
            .build()
        val request = Request.Builder().url("$apiBase/api/voice/transcribe").post(body).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("STT HTTP ${response.code}")
            return JSONObject(response.body?.string().orEmpty()).optString("text")
        }
    }

    private fun chat(text: String): String {
        val body = JSONObject().put("message", text).toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url("$apiBase/api/chat").post(body).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Chat HTTP ${response.code}")
            return JSONObject(response.body?.string().orEmpty()).optString("answer")
        }
    }

    private fun synthesize(text: String): File {
        val body = JSONObject().put("text", text).put("language", "uz").toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url("$apiBase/api/voice/speak").post(body).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("TTS HTTP ${response.code}")
            val output = File(cacheDir, "marvis-reply.mp3")
            output.writeBytes(response.body?.bytes() ?: error("Empty audio"))
            return output
        }
    }

    private fun playAudio(file: File) {
        runOnUiThread {
            player?.release()
            player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener { it.release(); player = null; status = "Tayyor" }
                setOnErrorListener { mp, _, _ -> mp.release(); player = null; status = "Ovoz ijro etilmadi"; true }
                prepareAsync()
                setOnPreparedListener { it.start(); status = "Gapiryapman..." }
            }
        }
    }

    override fun onDestroy() {
        recorder?.runCatching { stop() }
        recorder?.release()
        player?.release()
        super.onDestroy()
    }
}

package com.madida

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal data class FamilyContact(
    val id: String = UUID.randomUUID().toString(),
    val displayName: String,
    val phoneNumber: String,
    val aliases: List<String> = emptyList(),
    val samplePaths: List<String> = emptyList(),
    val announcementPath: String? = null,
    val photoPath: String? = null
)

internal class FamilyStore(context: android.content.Context) {
    private val prefs = context.getSharedPreferences("family_call_store", android.content.Context.MODE_PRIVATE)
    private val gson = Gson()

    fun loadContacts(): List<FamilyContact> {
        val raw = prefs.getString("contacts", "[]") ?: "[]"
        return try {
            val type = object : TypeToken<List<FamilyContact>>() {}.type
            gson.fromJson<List<FamilyContact>>(raw, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveContacts(items: List<FamilyContact>) {
        prefs.edit().putString("contacts", gson.toJson(items)).apply()
    }

    /**
     * Removes the old prompt, spoken-confirmation and rejected-sound recordings.
     * Pronunciation samples belonging to contacts are explicitly protected.
     */
    fun clearLegacyVoiceData(recordingsDirectory: File) {
        val contacts = loadContacts()
        val legacyPaths = mutableListOf<String>()
        legacyPaths += collectPaths(
            prefs.getString("rejected_voice_samples", "[]") ?: "[]"
        )
        legacyPaths += collectPaths(
            prefs.getString("prompts", "{}") ?: "{}",
            setOf("askWho", "confirm", "repeat", "notFound")
        )
        legacyPaths += collectPaths(
            prefs.getString("voice_responses", "{}") ?: "{}",
            setOf("yesPaths", "noPaths")
        )
        legacyPaths += contacts.mapNotNull { it.announcementPath }

        val recordingsRoot = try {
            recordingsDirectory.canonicalFile
        } catch (_: Exception) {
            null
        }
        val protectedSamples = contacts
            .flatMap { it.samplePaths }
            .mapNotNull { path ->
                try { File(path).canonicalPath } catch (_: Exception) { null }
            }
            .toSet()

        if (recordingsRoot != null) {
            legacyPaths.distinct().forEach { path ->
                try {
                    val file = File(path).canonicalFile
                    if (file.parentFile == recordingsRoot &&
                        file.canonicalPath !in protectedSamples &&
                        file.isFile
                    ) {
                        file.delete()
                    }
                } catch (_: Exception) { }
            }
        }

        if (contacts.any { it.announcementPath != null }) {
            saveContacts(contacts.map { it.copy(announcementPath = null) })
        }

        prefs.edit()
            .remove("rejected_voice_samples")
            .remove("prompts")
            .remove("voice_responses")
            .apply()
    }

    private fun collectPaths(raw: String, acceptedKeys: Set<String>? = null): List<String> {
        return try {
            val root = JsonParser.parseString(raw)
            when {
                root.isJsonArray -> root.asJsonArray.mapNotNull { value ->
                    if (value.isJsonPrimitive && value.asJsonPrimitive.isString) value.asString
                    else null
                }
                root.isJsonObject -> root.asJsonObject.entrySet()
                    .filter { acceptedKeys == null || it.key in acceptedKeys }
                    .flatMap { (_, value) ->
                        when {
                            value.isJsonPrimitive && value.asJsonPrimitive.isString ->
                                listOf(value.asString)
                            value.isJsonArray -> value.asJsonArray.mapNotNull { item ->
                                if (item.isJsonPrimitive && item.asJsonPrimitive.isString) item.asString
                                else null
                            }
                            else -> emptyList()
                        }
                    }
                else -> emptyList()
            }.filter { it.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }
}

/** Records 16 kHz mono PCM WAV locally. No network or cloud dependency. */
internal class SimpleAudioRecorder {
    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }

    private var audioRecord: AudioRecord? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var recordingThread: Thread? = null
    private var currentFile: File? = null
    private var failureListener: ((String) -> Unit)? = null
    private val running = AtomicBoolean(false)

    @Volatile private var dataBytes: Long = 0
    @Volatile private var recordingFailure: String? = null

    @Synchronized
    fun start(file: File, onFailure: (String) -> Unit = {}) {
        stopQuietly()
        file.parentFile?.mkdirs()

        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            CHANNEL_CONFIG,
            AUDIO_FORMAT
        )
        if (minBuffer <= 0) {
            throw IllegalStateException("Le microphone ne prend pas en charge le format audio requis.")
        }

        val bufferSize = maxOf(minBuffer * 2, 8192)
        var recorder: AudioRecord? = null

        try {
            val speechRecorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize
            )
            recorder = if (speechRecorder.state == AudioRecord.STATE_INITIALIZED) {
                speechRecorder
            } else {
                try { speechRecorder.release() } catch (_: Exception) { }
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    CHANNEL_CONFIG,
                    AUDIO_FORMAT,
                    bufferSize
                )
            }

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException("Impossible d'initialiser le microphone.")
            }

            attachNoiseSuppressor(recorder)
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("Le microphone n'a pas démarré correctement.")
            }
            val activeRecorder = recorder

            currentFile = file
            dataBytes = 0
            recordingFailure = null
            failureListener = onFailure
            running.set(true)
            audioRecord = recorder

            recordingThread = Thread({
                try {
                    FileOutputStream(file).use { output ->
                        output.write(ByteArray(44))
                        val buffer = ByteArray(bufferSize)

                        while (running.get()) {
                            val count = activeRecorder.read(buffer, 0, buffer.size)
                            if (count > 0) {
                                output.write(buffer, 0, count)
                                dataBytes += count
                            } else if (count < 0) {
                                reportRecordingFailure(
                                    "Le microphone a interrompu l'enregistrement ($count)."
                                )
                                break
                            }
                        }
                        output.flush()
                    }
                } catch (e: Exception) {
                    reportRecordingFailure(
                        e.localizedMessage ?: "Erreur pendant la capture audio."
                    )
                }
            }, "MaDida-AudioRecorder").apply { start() }
        } catch (e: Exception) {
            running.set(false)
            try {
                recorder?.let {
                    if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) it.stop()
                }
            } catch (_: Exception) { }
            releaseNoiseSuppressor()
            try { recorder?.release() } catch (_: Exception) { }

            audioRecord = null
            recordingThread = null
            currentFile = null
            failureListener = null
            file.delete()

            throw IllegalStateException(
                e.localizedMessage ?: "Impossible de démarrer le microphone.",
                e
            )
        }
    }

    /**
     * Platform noise suppression can reduce non-stationary background sound,
     * including other people's conversations. It is optional and device-specific.
     */
    private fun attachNoiseSuppressor(activeRecorder: AudioRecord) {
        try {
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(activeRecorder.audioSessionId)?.also {
                    it.setEnabled(true)
                }
            }
        } catch (_: Exception) {
            try { noiseSuppressor?.release() } catch (_: Exception) { }
            noiseSuppressor = null
        }
    }

    private fun releaseNoiseSuppressor() {
        try { noiseSuppressor?.release() } catch (_: Exception) { }
        noiseSuppressor = null
    }

    private fun reportRecordingFailure(message: String) {
        recordingFailure = message
        running.set(false)
        failureListener?.invoke(message)
    }

    @Synchronized
    fun stop(): File? {
        val file = currentFile ?: return null
        running.set(false)

        val activeRecorder = audioRecord
        try {
            if (activeRecorder?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                activeRecorder.stop()
            }
        } catch (_: Exception) { }

        val thread = recordingThread
        try {
            thread?.join(3000)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }

        releaseNoiseSuppressor()
        try { activeRecorder?.release() } catch (_: Exception) { }

        if (thread?.isAlive == true) {
            try {
                thread.join(2000)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        audioRecord = null
        recordingThread = null
        currentFile = null
        failureListener = null

        if (thread?.isAlive == true) {
            file.delete()
            throw IllegalStateException("Le microphone ne s'est pas arrêté correctement. Réessayez.")
        }

        if (dataBytes <= 0) {
            file.delete()
            return null
        }

        recordingFailure?.let {
            file.delete()
            throw IllegalStateException(it)
        }

        try {
            writeWavHeader(file, dataBytes)
        } catch (e: Exception) {
            file.delete()
            throw IllegalStateException("Impossible de finaliser le fichier audio.", e)
        }

        return file
    }

    private fun writeWavHeader(file: File, pcmBytes: Long) {
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.writeBytes("RIFF")
            writeIntLe(raf, (36L + pcmBytes).toInt())
            raf.writeBytes("WAVE")
            raf.writeBytes("fmt ")
            writeIntLe(raf, 16)
            writeShortLe(raf, 1)
            writeShortLe(raf, 1)
            writeIntLe(raf, SAMPLE_RATE)
            writeIntLe(raf, SAMPLE_RATE * 2)
            writeShortLe(raf, 2)
            writeShortLe(raf, 16)
            raf.writeBytes("data")
            writeIntLe(raf, pcmBytes.toInt())
        }
    }

    private fun writeIntLe(raf: RandomAccessFile, value: Int) {
        raf.write(value and 0xff)
        raf.write((value shr 8) and 0xff)
        raf.write((value shr 16) and 0xff)
        raf.write((value shr 24) and 0xff)
    }

    private fun writeShortLe(raf: RandomAccessFile, value: Int) {
        raf.write(value and 0xff)
        raf.write((value shr 8) and 0xff)
    }

    private fun stopQuietly() {
        try { stop() } catch (_: Exception) { }
    }

    fun release() = stopQuietly()
}

internal class PromptPlayer {
    private var active: MediaPlayer? = null

    fun playSequence(paths: List<String>) {
        stop()
        playAt(paths.filter { File(it).exists() }, 0)
    }

    private fun playAt(paths: List<String>, index: Int) {
        if (index >= paths.size) return
        try {
            val player = MediaPlayer()
            active = player
            player.setDataSource(paths[index])
            player.setOnCompletionListener {
                it.release()
                if (active === it) active = null
                playAt(paths, index + 1)
            }
            player.setOnErrorListener { mediaPlayer, _, _ ->
                mediaPlayer.release()
                if (active === mediaPlayer) active = null
                playAt(paths, index + 1)
                true
            }
            player.prepare()
            player.start()
        } catch (_: Exception) {
            try { active?.release() } catch (_: Exception) { }
            active = null
            playAt(paths, index + 1)
        }
    }

    fun stop() {
        try { active?.stop() } catch (_: Exception) { }
        try { active?.release() } catch (_: Exception) { }
        active = null
    }

    fun release() = stop()
}

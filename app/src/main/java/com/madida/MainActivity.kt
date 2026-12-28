package com.madida

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.app.role.RoleManager
import android.os.Build
import android.os.Bundle
import android.telecom.TelecomManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private val BrandBlue = Color(0xFF173B57)
private val PaleBlue = Color(0xFFEAF2F7)
private val RecordingGreen = Color(0xFF168653)
private val PaleGreen = Color(0xFFE6F5EC)
private val DangerRed = Color(0xFFB3261E)
private val DarkText = Color(0xFF1B2633)
private val MutedText = Color(0xFF647184)
private val ScreenBackground = Color(0xFFF5F7FA)
private val OutlineColor = Color(0xFFD8E0E8)

class MainActivity : ComponentActivity() {
    private lateinit var store: FamilyStore
    private lateinit var recorder: SimpleAudioRecorder
    private lateinit var player: PromptPlayer

    private var contacts by mutableStateOf<List<FamilyContact>>(emptyList())
    private var screen by mutableStateOf(AppScreen.HOME)
    private var status by mutableStateOf("Prête")
    private var isRecording by mutableStateOf(false)
    private var recordingTask by mutableStateOf(RecordingTask.NONE)
    private var selectedContactId by mutableStateOf("")
    private var matchedContact by mutableStateOf<FamilyContact?>(null)
    private var retryNeeded by mutableStateOf(false)
    private var isDefaultDialer by mutableStateOf(false)

    private var pendingPermissionAction: (() -> Unit)? = null
    private var pendingPermissionFallback: (() -> Unit)? = null
    private var photoPickerContactId: String? = null
    private var pickingNewContactPhoto = false
    private var newContactPhotoPath by mutableStateOf<String?>(null)

    private val photoPicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val contactId = photoPickerContactId
        val isNewContactPhoto = pickingNewContactPhoto
        photoPickerContactId = null
        pickingNewContactPhoto = false
        if (uri != null) {
            if (isNewContactPhoto) saveNewContactDraftPhoto(uri)
            else if (contactId != null) saveContactPhoto(contactId, uri)
        }
    }
    private val defaultDialerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refreshDefaultDialerStatus()
        if (isDefaultDialer && Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch("android.permission.POST_NOTIFICATIONS")
        }
    }
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val allGranted = result.isNotEmpty() && result.values.all { it }
        val action = pendingPermissionAction
        pendingPermissionAction = null
        if (allGranted) {
            pendingPermissionFallback = null
            action?.invoke()
        } else {
            val fallback = pendingPermissionFallback
            pendingPermissionFallback = null
            if (fallback != null) fallback.invoke()
            else status = "Autorisation nécessaire pour utiliser le microphone ou appeler."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = FamilyStore(this)
        recorder = SimpleAudioRecorder()
        player = PromptPlayer()
        refreshData()
        refreshDefaultDialerStatus()
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = ScreenBackground
                ) {
                    if (screen == AppScreen.HOME) {
                        HomeScreen(
                            contacts = contacts,
                            recording = isRecording,
                            matchedContact = matchedContact,
                            retryNeeded = retryNeeded,
                            status = status,
                            isDefaultDialer = isDefaultDialer,
                            onRequestDefaultDialer = { requestDefaultDialer() },
                            onMainAction = {
                                if (isRecording && recordingTask == RecordingTask.CALL_NAME) {
                                    stopCurrentRecording()
                                } else if (!isRecording && matchedContact == null) {
                                    retryNeeded = false
                                    startRecording(RecordingTask.CALL_NAME)
                                }
                            },
                            onYes = {
                                player.stop()
                                matchedContact?.let { callContact(it) }
                            },
                            onNo = {
                                player.stop()
                                matchedContact = null
                                retryNeeded = false
                                status = "Prête"
                            },
                            onPlayContactName = { contact ->
                                contact.samplePaths.lastOrNull()?.let { playAudioSample(it) }
                            },
                            onChooseContact = { contact ->
                                retryNeeded = false
                                matchedContact = contact
                                status = "Vérifiez la personne avant l'appel."
                            },
                            onOpenSetup = {
                                if (!isRecording) {
                                    retryNeeded = false
                                    screen = AppScreen.SETUP
                                }
                            }
                        )
                    } else {
                        SetupScreen(
                            contacts = contacts,
                            recording = isRecording,
                            recordingTask = recordingTask,
                            selectedContactId = selectedContactId,
                            status = status,
                            onBack = { if (!isRecording) screen = AppScreen.HOME },
                            onPlaySample = { playAudioSample(it) },
                            onAddContact = { name, phone -> addContact(name, phone, newContactPhotoPath) },
                            newContactPhotoPath = newContactPhotoPath,
                            onChooseNewContactPhoto = {
                                if (!isRecording) {
                                    photoPickerContactId = null
                                    pickingNewContactPhoto = true
                                    photoPicker.launch("image/*")
                                }
                            },
                            onRemoveNewContactPhoto = {
                                newContactPhotoPath?.let { deleteContactPhotoFile(it) }
                                newContactPhotoPath = null
                                status = "Photo retirée du nouveau contact."
                            },
                            onChoosePhoto = { contactId ->
                                if (!isRecording) {
                                    pickingNewContactPhoto = false
                                    photoPickerContactId = contactId
                                    photoPicker.launch("image/*")
                                }
                            },
                            onRemovePhoto = { contactId -> removeContactPhoto(contactId) },
                            onSelectContact = { selectedContactId = it },
                            onDeleteContact = { deleteContact(it) },
                            onDeleteContactSample = { contactId, audioPath ->
                                deleteContactSample(contactId, audioPath)
                            },
                            onRecordSample = {
                                selectedContactId = it
                                startRecording(RecordingTask.ENROLLMENT)
                            },
                            onTestRecognition = { startRecording(RecordingTask.TEST_NAME) },
                            onStopRecording = { stopCurrentRecording() }
                        )
                    }
                }
            }
        }
    }

    private fun refreshDefaultDialerStatus() {
        isDefaultDialer = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_DIALER) == true
            } else {
                val telecom = getSystemService(TELECOM_SERVICE) as TelecomManager
                telecom.defaultDialerPackage == packageName
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun requestDefaultDialer() {
        if (isRecording) return
        refreshDefaultDialerStatus()
        if (isDefaultDialer) return

        try {
            val request = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roleManager = getSystemService(RoleManager::class.java)
                if (roleManager == null || !roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                    status = "Ce téléphone ne permet pas de changer l'application Téléphone."
                    return
                }
                roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER)
            } else {
                Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).apply {
                    putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, packageName)
                }
            }
            defaultDialerLauncher.launch(request)
        } catch (e: Exception) {
            status = "Impossible d'ouvrir le choix de l'application Téléphone."
        }
    }

    override fun onResume() {
        super.onResume()
        if (::store.isInitialized) refreshDefaultDialerStatus()
    }

    private fun refreshData() {
        store.clearLegacyVoiceData(File(filesDir, "recordings"))
        contacts = store.loadContacts()
        if (selectedContactId.isBlank() && contacts.isNotEmpty()) {
            selectedContactId = contacts.first().id
        }
    }

    private fun playAudioSample(path: String) {
        if (isRecording) return
        try {
            val recordingsDirectory = File(filesDir, "recordings").canonicalFile
            val candidate = File(path).canonicalFile
            if (candidate.parentFile != recordingsDirectory || !candidate.isFile) {
                status = "Cet enregistrement n'est plus disponible."
                return
            }
            player.playSequence(listOf(candidate.absolutePath))
            status = "Lecture de l'enregistrement."
        } catch (_: Exception) {
            status = "Impossible de lire cet enregistrement."
        }
    }

    private fun deleteContact(contactId: String) {
        if (isRecording) {
            status = "Arrêtez d'abord l'enregistrement avant de supprimer un contact."
            return
        }

        val contact = contacts.firstOrNull { it.id == contactId } ?: return
        player.stop()

        val updatedContacts = contacts.filterNot { it.id == contactId }
        store.saveContacts(updatedContacts)
        contacts = updatedContacts

        if (selectedContactId == contactId) {
            selectedContactId = updatedContacts.firstOrNull()?.id.orEmpty()
        }
        if (matchedContact?.id == contactId) {
            matchedContact = null
        }

        contact.photoPath?.let { deleteContactPhotoFile(it) }

        contact.samplePaths.distinct().forEach { path ->
                val audioFile = File(path)
                LocalVoiceMatcher.forget(audioFile)
                deleteRecordingFile(audioFile)
            }

        status = "Contact ${contact.displayName} supprimé."
    }

    private fun deleteRecordingFile(file: File) {
        try {
            val recordingsDirectory = File(filesDir, "recordings").canonicalFile
            val candidate = file.canonicalFile
            if (candidate.parentFile == recordingsDirectory && candidate.isFile) {
                candidate.delete()
            }
        } catch (_: Exception) { }
    }

    private fun deleteContactSample(contactId: String, audioPath: String) {
        if (isRecording) return
        val contact = contacts.firstOrNull { it.id == contactId } ?: return
        if (audioPath !in contact.samplePaths) return

        val updated = contact.copy(samplePaths = contact.samplePaths.filterNot { it == audioPath })
        contacts = contacts.map { if (it.id == contactId) updated else it }
        store.saveContacts(contacts)
        removeAudioFile(audioPath)
        status = "Prononciation supprimée. Il reste ${updated.samplePaths.size} exemple(s)."
    }

    private fun removeAudioFile(path: String) {
        val file = File(path)
        player.stop()
        LocalVoiceMatcher.forget(file)
        deleteRecordingFile(file)
    }

    private fun saveNewContactDraftPhoto(uri: Uri) {
        val directory = File(filesDir, "contact_photos").apply { mkdirs() }
        val destination = File(directory, "new_contact_${System.currentTimeMillis()}.image")
        try {
            val input = contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Image inaccessible.")
            input.use { source ->
                destination.outputStream().use { target -> source.copyTo(target) }
            }
            if (destination.length() == 0L || destination.length() > 20L * 1024L * 1024L) {
                throw IllegalStateException("La photo doit faire moins de 20 Mo.")
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(destination.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw IllegalStateException("Ce fichier n'est pas une image valide.")
            }
            newContactPhotoPath?.let { deleteContactPhotoFile(it) }
            newContactPhotoPath = destination.absolutePath
            status = "Photo prête pour le nouveau contact."
        } catch (e: Exception) {
            destination.delete()
            status = e.localizedMessage?.takeIf { it.isNotBlank() }
                ?: "Impossible d'ajouter cette photo."
        }
    }

    private fun saveContactPhoto(contactId: String, uri: Uri) {
        if (isRecording) return
        val contact = contacts.firstOrNull { it.id == contactId } ?: run {
            status = "Contact introuvable."
            return
        }
        val directory = File(filesDir, "contact_photos").apply { mkdirs() }
        val destination = File(directory, "${contactId}_${System.currentTimeMillis()}.image")
        try {
            val input = contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Image inaccessible.")
            input.use { source ->
                destination.outputStream().use { target -> source.copyTo(target) }
            }
            if (destination.length() == 0L || destination.length() > 20L * 1024L * 1024L) {
                throw IllegalStateException("La photo doit faire moins de 20 Mo.")
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(destination.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw IllegalStateException("Ce fichier n'est pas une image valide.")
            }

            val updated = contact.copy(photoPath = destination.absolutePath)
            contacts = contacts.map { if (it.id == contactId) updated else it }
            store.saveContacts(contacts)
            contact.photoPath?.let { deleteContactPhotoFile(it) }
            status = "Photo ajoutée pour ${contact.displayName}."
        } catch (e: Exception) {
            destination.delete()
            status = e.localizedMessage?.takeIf { it.isNotBlank() }
                ?: "Impossible d'ajouter cette photo."
        }
    }

    private fun removeContactPhoto(contactId: String) {
        if (isRecording) return
        val contact = contacts.firstOrNull { it.id == contactId } ?: return
        val oldPath = contact.photoPath ?: return
        val updated = contact.copy(photoPath = null)
        contacts = contacts.map { if (it.id == contactId) updated else it }
        store.saveContacts(contacts)
        deleteContactPhotoFile(oldPath)
        status = "Photo supprimée pour ${contact.displayName}."
    }

    private fun deleteContactPhotoFile(path: String) {
        try {
            val photoDirectory = File(filesDir, "contact_photos").canonicalFile
            val candidate = File(path).canonicalFile
            if (candidate.parentFile == photoDirectory && candidate.isFile) {
                candidate.delete()
            }
        } catch (_: Exception) { }
    }

    private fun addContact(name: String, phone: String, photoPath: String? = null) {
        val cleanName = name.trim()
        val cleanPhone = phone.trim()
        if (cleanName.isBlank() || cleanPhone.isBlank()) {
            status = "Renseignez le nom et le numéro."
            return
        }
        val contact = FamilyContact(
            id = UUID.randomUUID().toString(),
            displayName = cleanName,
            phoneNumber = cleanPhone,
            photoPath = photoPath
        )
        store.saveContacts(contacts + contact)
        newContactPhotoPath = null
        contacts = store.loadContacts()
        selectedContactId = contact.id
        status = "Contact ajouté."
    }

    private fun startRecording(task: RecordingTask) {
        if (isRecording) return
        if (task == RecordingTask.CALL_NAME) retryNeeded = false

        if (task == RecordingTask.CALL_NAME || task == RecordingTask.TEST_NAME) {
            if (contacts.isEmpty()) {
                status = "Ajoutez un contact."
                screen = AppScreen.SETUP
                return
            }
        }

        val neededPermission = Manifest.permission.RECORD_AUDIO
        if (ContextCompat.checkSelfPermission(this, neededPermission) != PackageManager.PERMISSION_GRANTED) {
            pendingPermissionAction = { startRecording(task) }
            pendingPermissionFallback = null
            permissionLauncher.launch(arrayOf(neededPermission))
            return
        }
        if (task == RecordingTask.ENROLLMENT && selectedContactId.isBlank()) {
            status = "Sélectionnez un contact."
            return
        }

        try {
            player.stop()
            val folder = File(filesDir, "recordings").apply { mkdirs() }
            val file = File(folder, "${task.name.lowercase()}_${System.currentTimeMillis()}.wav")
            recorder.start(file) { message ->
                runOnUiThread {
                    if (isRecording && recordingTask == task) {
                        try { recorder.stop() } catch (_: Exception) { }
                        isRecording = false
                        recordingTask = RecordingTask.NONE
                        if (task == RecordingTask.CALL_NAME) {
                            retryNeeded = true
                            status = "Prête"
                        } else {
                            status = "Erreur microphone : $message"
                        }
                    }
                }
            }
            recordingTask = task
            isRecording = true
            status = when (task) {
                RecordingTask.CALL_NAME -> "Écoute en cours…"
                RecordingTask.TEST_NAME -> "Test en cours…"
                RecordingTask.ENROLLMENT -> "Enregistrement en cours…"
                RecordingTask.NONE -> ""
            }
        } catch (e: Exception) {
            status = "Microphone indisponible : ${e.localizedMessage ?: "erreur"}"
            isRecording = false
            recordingTask = RecordingTask.NONE
        }
    }

    private fun stopCurrentRecording() {
        val task = recordingTask
        var stopError: String? = null
        val file = try {
            recorder.stop()
        } catch (e: Exception) {
            stopError = e.localizedMessage
            null
        }
        isRecording = false
        recordingTask = RecordingTask.NONE

        if (file == null || !file.exists() || file.length() < 1000) {
            file?.delete()
            if (task == RecordingTask.CALL_NAME) {
                retryNeeded = true
                status = "Prête"
            } else {
                status = stopError?.let { "Erreur d'enregistrement : $it" }
                    ?: "Enregistrement trop court. Réessayez."
            }
            return
        }

        when (task) {
            RecordingTask.CALL_NAME -> resolveSpokenContact(file)
            RecordingTask.TEST_NAME -> testSpokenContact(file)
            RecordingTask.ENROLLMENT -> saveEnrollment(file)
            RecordingTask.NONE -> file.delete()
        }
    }

    private fun saveEnrollment(file: File) {
        val contact = contacts.firstOrNull { it.id == selectedContactId } ?: run {
            file.delete()
            status = "Contact introuvable."
            return
        }
        val updated = contact.copy(samplePaths = contact.samplePaths + file.absolutePath)
        contacts = contacts.map { if (it.id == contact.id) updated else it }
        store.saveContacts(contacts)
        status = "Prononciation enregistrée (${updated.samplePaths.size})."
    }

    private fun resolveSpokenContact(file: File) {
        lifecycleScope.launch {
            try {
                status = "Recherche du contact…"
                val decision = withContext(Dispatchers.Default) {
                    LocalVoiceMatcher.identify(file, contacts)
                }
                val contact = decision.contact
                if (decision.status == "need_calibration") {
                    // All saved examples may have become unavailable or invalid.
                    // Only return to setup when no usable contact remains.
                    screen = AppScreen.SETUP
                }
                if (decision.status == "match" && contact != null) {
                    retryNeeded = false
                    matchedContact = contact
                    status = "Contact reconnu."
                } else {
                    matchedContact = null
                    retryNeeded = decision.status == "unknown_sound" ||
                        decision.status == "audio_invalid"
                    status = when (decision.status) {
                        "need_enrollment" -> "Ajoutez un contact."
                        "need_calibration" -> "Enregistrez trois prononciations par contact."
                        "unknown_sound", "audio_invalid" -> "Prête"
                        else -> "Reconnaissance impossible. Réessayez."
                    }
                }
            } catch (_: Exception) {
                matchedContact = null
                retryNeeded = true
                status = "Prête"
            } finally {
                LocalVoiceMatcher.forget(file)
                file.delete()
            }
        }
    }

    private fun testSpokenContact(file: File) {
        lifecycleScope.launch {
            try {
                status = "Test de reconnaissance…"
                val decision = withContext(Dispatchers.Default) {
                    LocalVoiceMatcher.identify(file, contacts)
                }
                status = when (decision.status) {
                    "match" -> "Test réussi : ${decision.contact?.displayName}."
                    "unknown_sound" -> "Son non reconnu."
                    "need_calibration" -> "Trois prononciations sont nécessaires par contact."
                    "need_enrollment" -> "Ajoutez un contact."
                    else -> "Enregistrement invalide."
                }
            } catch (_: Exception) {
                status = "Erreur pendant le test."
            } finally {
                LocalVoiceMatcher.forget(file)
                file.delete()
            }
        }
    }

    private fun callContact(contact: FamilyContact) {
        val permission = Manifest.permission.CALL_PHONE
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
            launchPhoneCall(contact, direct = true)
        } else {
            pendingPermissionAction = { launchPhoneCall(contact, direct = true) }
            pendingPermissionFallback = { launchPhoneCall(contact, direct = false) }
            permissionLauncher.launch(arrayOf(permission))
        }
    }

    private fun isDefaultDialerNow(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_DIALER) == true
            } else {
                (getSystemService(TELECOM_SERVICE) as TelecomManager).defaultDialerPackage == packageName
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun launchPhoneCall(contact: FamilyContact, direct: Boolean) {
        try {
            val action = if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL
            val cleanNumber = contact.phoneNumber.trim().replace(" ", "").replace("-", "")
            val address = Uri.fromParts("tel", cleanNumber, null)
            if (direct && isDefaultDialerNow()) {
                val telecom = getSystemService(TELECOM_SERVICE) as TelecomManager
                telecom.placeCall(address, Bundle())
            } else {
                startActivity(Intent(action, address))
            }
            status = if (direct) "Appel lancé vers ${contact.displayName}." else "Composeur téléphonique ouvert pour ${contact.displayName}."
            matchedContact = null
        } catch (e: Exception) {
            try {
                val cleanNumber = contact.phoneNumber.trim().replace(" ", "").replace("-", "")
                startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", cleanNumber, null)))
                status = "Le composeur téléphonique est ouvert."
            } catch (_: Exception) {
                status = "Impossible d'ouvrir l'application Téléphone."
            }
        }
    }

    override fun onPause() {
        if (::recorder.isInitialized && isRecording) {
            val interruptedTask = recordingTask
            try {
                recorder.stop()?.let { it.delete() }
            } catch (_: Exception) { }
            isRecording = false
            recordingTask = RecordingTask.NONE
            if (interruptedTask == RecordingTask.CALL_NAME) {
                retryNeeded = true
                status = "Prête"
            } else {
                status = "Enregistrement interrompu lorsque l'application a été quittée. Vous pouvez recommencer."
            }
        }
        super.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        recorder.release()
        player.release()
    }
}

private enum class AppScreen { HOME, SETUP }
private enum class RecordingTask { NONE, CALL_NAME, TEST_NAME, ENROLLMENT }

@Composable
private fun HomeScreen(
    contacts: List<FamilyContact>,
    status: String,
    recording: Boolean,
    isDefaultDialer: Boolean,
    onRequestDefaultDialer: () -> Unit,
    matchedContact: FamilyContact?,
    retryNeeded: Boolean,
    onMainAction: () -> Unit,
    onYes: () -> Unit,
    onNo: () -> Unit,
    onPlayContactName: (FamilyContact) -> Unit,
    onChooseContact: (FamilyContact) -> Unit,
    onOpenSetup: () -> Unit
) {
    val activeColor = if (recording) RecordingGreen else BrandBlue
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onRequestDefaultDialer,
                    enabled = !recording,
                    modifier = Modifier
                        .size(64.dp)
                        .background(if (isDefaultDialer) PaleGreen else Color.White, CircleShape)
                        .border(2.dp, if (isDefaultDialer) RecordingGreen else OutlineColor, CircleShape)
                ) {
                    Icon(
                        Icons.Default.Phone,
                        contentDescription = if (isDefaultDialer) "MaDida est l'application Téléphone" else "Définir MaDida comme application Téléphone",
                        tint = if (isDefaultDialer) RecordingGreen else BrandBlue,
                        modifier = Modifier.size(34.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                IconButton(
                    onClick = onOpenSetup,
                    enabled = !recording,
                    modifier = Modifier
                        .size(64.dp)
                        .background(Color.White, CircleShape)
                        .border(2.dp, OutlineColor, CircleShape)
                ) {
                    Icon(Icons.Default.Settings, contentDescription = "Réglages", tint = BrandBlue, modifier = Modifier.size(36.dp))
                }
            }
        }

        if (matchedContact == null) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .size(200.dp)
                            .shadow(18.dp, CircleShape)
                            .background(
                                Brush.linearGradient(
                                    if (recording) listOf(Color(0xFF20A66A), Color(0xFF087447))
                                    else listOf(Color(0xFF285C7C), Color(0xFF12364F))
                                ),
                                CircleShape
                            )
                            .border(7.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                            .clickable(onClick = onMainAction),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (recording) Icons.Default.Stop else Icons.Default.Mic,
                            contentDescription = if (recording) "Arrêter" else "Parler",
                            tint = Color.White,
                            modifier = Modifier.size(94.dp)
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    if (retryNeeded && !recording) {
                        Surface(
                            color = Color(0xFFFFF0E5),
                            shape = CircleShape
                        ) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = "Réessayer",
                                tint = Color(0xFFB85C28),
                                modifier = Modifier.padding(14.dp).size(46.dp)
                            )
                        }
                    }
                }
            }
            items(contacts, key = { it.id }) { contact ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !recording) { onChooseContact(contact) },
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    shape = RoundedCornerShape(24.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    ContactPhotoView(
                        photoPath = contact.photoPath,
                        initial = contact.displayName.take(1).uppercase(),
                        modifier = Modifier.fillMaxWidth().height(300.dp),
                        initialSize = 58,
                        contentScale = ContentScale.Fit
                    )
                }
            }
        } else {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    shape = RoundedCornerShape(28.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 5.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ContactPhotoView(
                            photoPath = matchedContact.photoPath,
                            initial = matchedContact.displayName.take(1).uppercase(),
                            modifier = Modifier.fillMaxWidth().height(320.dp),
                            initialSize = 68,
                            contentScale = ContentScale.Fit
                        )
                        Button(
                            onClick = { onPlayContactName(matchedContact) },
                            modifier = Modifier.fillMaxWidth().height(72.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PaleBlue,
                                contentColor = BrandBlue
                            ),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Default.VolumeUp, contentDescription = "Écouter le nom", modifier = Modifier.size(42.dp))
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Button(
                        onClick = onYes,
                        modifier = Modifier.weight(1f).height(88.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RecordingGreen),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = "Appeler", modifier = Modifier.size(48.dp))
                    }
                    Button(
                        onClick = onNo,
                        modifier = Modifier.weight(1f).height(88.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Annuler", modifier = Modifier.size(48.dp))
                    }
                }
            }
        }

        item { Spacer(Modifier.height(18.dp)) }
    }
}

@Composable
internal fun ContactPhotoView(
    photoPath: String?,
    initial: String,
    modifier: Modifier = Modifier,
    initialSize: Int = 40,
    contentScale: ContentScale = ContentScale.Crop
) {
    val bitmap = androidx.compose.runtime.remember(photoPath) { loadContactBitmap(photoPath) }
    Box(
        modifier = modifier
            .background(PaleBlue, RoundedCornerShape(20.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Photo de $initial",
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                Icons.Default.Person,
                contentDescription = "Contact sans photo",
                tint = BrandBlue,
                modifier = Modifier.size((initialSize + 24).dp)
            )
        }
    }
}

private fun loadContactBitmap(path: String?): Bitmap? {
    if (path.isNullOrBlank()) return null
    return try {
        val source = File(path)
        if (!source.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (maxOf(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > 1100) {
            sampleSize *= 2
        }
        BitmapFactory.decodeFile(
            source.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        )
    } catch (_: Exception) {
        null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetupScreen(
    contacts: List<FamilyContact>,
    recording: Boolean,
    recordingTask: RecordingTask,
    selectedContactId: String,
    status: String,
    onBack: () -> Unit,
    onPlaySample: (String) -> Unit,
    onAddContact: (String, String) -> Unit,
    newContactPhotoPath: String?,
    onChooseNewContactPhoto: () -> Unit,
    onRemoveNewContactPhoto: () -> Unit,
    onChoosePhoto: (String) -> Unit,
    onRemovePhoto: (String) -> Unit,
    onSelectContact: (String) -> Unit,
    onDeleteContact: (String) -> Unit,
    onDeleteContactSample: (String, String) -> Unit,
    onRecordSample: (String) -> Unit,
    onTestRecognition: () -> Unit,
    onStopRecording: () -> Unit
) {
    var name by androidx.compose.runtime.remember { mutableStateOf("") }
    var phone by androidx.compose.runtime.remember { mutableStateOf("") }
    var contactToDelete by androidx.compose.runtime.remember { mutableStateOf<FamilyContact?>(null) }
    var audioToDelete by androidx.compose.runtime.remember { mutableStateOf<PendingAudioDeletion?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Contacts", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                IconButton(
                    onClick = onBack,
                    enabled = !recording,
                    modifier = Modifier.size(58.dp).background(Color.White, CircleShape)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour", tint = BrandBlue, modifier = Modifier.size(32.dp))
                }
            }
        }
        if (recording) {
            item {
                Surface(color = PaleGreen, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null, tint = RecordingGreen, modifier = Modifier.size(26.dp))
                        Text("ENREGISTREMENT EN COURS", color = RecordingGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(24.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Nouveau contact", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = DarkText)
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Nom") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp)
                    )
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Téléphone") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp)
                    )
                    if (newContactPhotoPath != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ContactPhotoView(
                                photoPath = newContactPhotoPath,
                                initial = name.trim().take(1).uppercase(),
                                modifier = Modifier.size(76.dp),
                                initialSize = 28
                            )
                            Column(Modifier.weight(1f)) {
                                Text("Photo sélectionnée", color = RecordingGreen, fontWeight = FontWeight.SemiBold)
                                Text("Elle sera ajoutée au contact.", color = MutedText, fontSize = 12.sp)
                            }
                            TextButton(onClick = onRemoveNewContactPhoto) {
                                Text("Retirer", color = DangerRed)
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = onChooseNewContactPhoto,
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        enabled = !recording,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = PaleBlue,
                            contentColor = BrandBlue
                        ),
                        border = androidx.compose.foundation.BorderStroke(1.dp, BrandBlue.copy(alpha = 0.22f))
                    ) {
                        Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(9.dp))
                        Text(
                            if (newContactPhotoPath == null) "Ajouter une photo (facultatif)" else "Changer la photo",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                    }
                    Button(
                        onClick = {
                            onAddContact(name, phone)
                            name = ""
                            phone = ""
                        },
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        enabled = !recording && name.isNotBlank() && phone.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Default.PersonAdd, contentDescription = null)
                        Spacer(Modifier.width(9.dp))
                        Text("Ajouter", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Prononciations", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = DarkText)
                val testingNow = recording && recordingTask == RecordingTask.TEST_NAME
                OutlinedButton(
                    onClick = { if (testingNow) onStopRecording() else onTestRecognition() },
                    enabled = testingNow || (!recording && contacts.isNotEmpty() && contacts.all { it.samplePaths.size >= 3 }),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (testingNow) RecordingGreen else Color.White,
                        contentColor = if (testingNow) Color.White else BrandBlue
                    ),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        if (testingNow) RecordingGreen else OutlineColor
                    ),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(if (testingNow) Icons.Default.Stop else Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (testingNow) "Arrêter" else "Tester")
                }
            }
        }
        items(contacts, key = { it.id }) { contact ->
            var samplesExpanded by androidx.compose.runtime.remember(contact.id) {
                mutableStateOf(false)
            }
            val selected = selectedContactId == contact.id
            val recordingThisContact = recording &&
                recordingTask == RecordingTask.ENROLLMENT &&
                selectedContactId == contact.id
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !recording) { onSelectContact(contact.id) }
                    .border(
                        if (selected) 1.5.dp else 1.dp,
                        if (selected) BrandBlue.copy(alpha = 0.45f) else OutlineColor,
                        RoundedCornerShape(22.dp)
                    ),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(22.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = if (selected) 3.dp else 1.dp)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (contact.photoPath != null) {
                            ContactPhotoView(
                                photoPath = contact.photoPath,
                                initial = contact.displayName.take(1).uppercase(),
                                modifier = Modifier.size(78.dp),
                                initialSize = 28
                            )
                            Spacer(Modifier.width(12.dp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(contact.displayName, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = DarkText)
                            Text(contact.phoneNumber, fontSize = 13.sp, color = MutedText)
                        }
                        Surface(
                            color = if (contact.samplePaths.size >= 3) PaleGreen else PaleBlue,
                            shape = RoundedCornerShape(50.dp)
                        ) {
                            Text(
                                if (contact.samplePaths.size >= 3) "Prêt" else "${contact.samplePaths.size}/3",
                                color = if (contact.samplePaths.size >= 3) RecordingGreen else BrandBlue,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                        IconButton(onClick = { contactToDelete = contact }, enabled = !recording) {
                            Icon(Icons.Default.Delete, contentDescription = "Supprimer ${contact.displayName}", tint = DangerRed)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { onChoosePhoto(contact.id) },
                            modifier = Modifier.weight(1f).height(48.dp),
                            enabled = !recording,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(if (contact.photoPath == null) "Ajouter une photo" else "Changer la photo")
                        }
                        if (contact.photoPath != null) {
                            IconButton(onClick = { onRemovePhoto(contact.id) }, enabled = !recording) {
                                Icon(Icons.Default.Delete, contentDescription = "Retirer la photo", tint = DangerRed)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(PaleBlue, RoundedCornerShape(13.dp))
                            .clickable(enabled = !recording) {
                                samplesExpanded = !samplesExpanded
                            }
                            .padding(horizontal = 13.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Prononciations (${contact.samplePaths.size})",
                            color = BrandBlue,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Icon(
                            if (samplesExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (samplesExpanded) "Masquer les prononciations" else "Afficher les prononciations",
                            tint = BrandBlue
                        )
                    }
                    if (samplesExpanded) {
                        contact.samplePaths.forEachIndexed { index, audioPath ->
                            AudioSampleRow(
                                label = "Prononciation ${index + 1}",
                                onPlay = { onPlaySample(audioPath) },
                                onDelete = {
                                    audioToDelete = PendingAudioDeletion("la prononciation ${index + 1} de ${contact.displayName}") {
                                        onDeleteContactSample(contact.id, audioPath)
                                    }
                                },
                                enabled = !recording
                            )
                        }
                    }
                    Button(
                        onClick = {
                            onSelectContact(contact.id)
                            if (recordingThisContact) onStopRecording() else onRecordSample(contact.id)
                        },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        enabled = !recording || recordingThisContact,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (recordingThisContact) RecordingGreen else BrandBlue
                        ),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(
                            if (recordingThisContact) Icons.Default.Stop else Icons.Default.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(21.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (recordingThisContact) "Arrêter" else "Enregistrer une prononciation",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
        if (contacts.isEmpty()) {
            item {
                Surface(color = Color.White, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                    Text("Aucun contact", color = MutedText, modifier = Modifier.padding(20.dp), textAlign = TextAlign.Center)
                }
            }
        }
        if (status.isNotBlank() && status != "Prête") {
            item {
                Text(
                    status,
                    color = if (recording) RecordingGreen else MutedText,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                )
            }
        }
        item { Spacer(Modifier.height(18.dp)) }
    }

    audioToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { audioToDelete = null },
            title = { Text("Supprimer l'enregistrement ?") },
            text = { Text("Supprimer définitivement ${target.label} ?") },
            confirmButton = {
                TextButton(onClick = {
                    target.onDelete()
                    audioToDelete = null
                }) { Text("Supprimer", color = DangerRed) }
            },
            dismissButton = {
                TextButton(onClick = { audioToDelete = null }) { Text("Annuler") }
            }
        )
    }

    contactToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { contactToDelete = null },
            title = { Text("Supprimer le contact ?") },
            text = { Text("Supprimer ${target.displayName} et ses prononciations ?") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteContact(target.id)
                    contactToDelete = null
                }) { Text("Supprimer", color = DangerRed) }
            },
            dismissButton = {
                TextButton(onClick = { contactToDelete = null }) { Text("Annuler") }
            }
        )
    }
}

private data class PendingAudioDeletion(
    val label: String,
    val onDelete: () -> Unit
)

@Composable
private fun AudioSampleRow(
    label: String,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
    enabled: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f), color = MutedText, fontSize = 13.sp)
        IconButton(onClick = onPlay, enabled = enabled) {
            Icon(Icons.Default.PlayArrow, contentDescription = "Écouter $label", tint = BrandBlue)
        }
        IconButton(onClick = onDelete, enabled = enabled) {
            Icon(Icons.Default.Delete, contentDescription = "Supprimer $label", tint = DangerRed)
        }
    }
}


package com.martins.whisper.service

import com.martins.whisper.dictation.DictationState
import com.martins.whisper.dictation.DictationStateHolder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.File
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.martins.whisper.BuildConfig
import com.martins.whisper.MainActivity
import com.martins.whisper.R
import com.martins.whisper.accessibility.AccessibilityInserter
import com.martins.whisper.core.voice.MicLevel
import com.martins.whisper.core.SpeechEnvelope
import com.martins.whisper.accessibility.InsertResult
import com.martins.whisper.accessibility.TextInserter
import com.martins.whisper.asr.WhisperCppEngine
import com.martins.whisper.audio.AudioRecordSource
import com.martins.whisper.audio.AudioSource
import com.martins.whisper.core.AudioEnergy
import com.martins.whisper.core.TranscriptGate
import com.martins.whisper.core.asr.ModelManager
import com.martins.whisper.haptics.VibratorHaptics
import com.martins.whisper.data.SettingsStore
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.content.res.Configuration
import com.martins.whisper.overlay.OverlayController
import com.martins.whisper.core.asr.ModelCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

class DictationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var settings: SettingsStore
    private lateinit var overlay: OverlayController

    private lateinit var engineHost: DictationEngineHost
    private lateinit var audioSource: AudioSource
    @Volatile
    private var engineReady = false
    private var sessionId = 0
    private var pressed = false
    private var sessionActive = false
    private var speechDetected = false
    @Volatile
    private var currentLevel = 0f
    private var sessionStartElapsed = 0L
    private var timerJob: Job? = null
    private var watchdogJob: Job? = null
    private var stateResetJob: Job? = null
    private var lastNotificationKey: String? = null
    private var loadStartElapsed = 0L

    @Volatile
    private var telemetry: DictationTelemetry? = null

    private var sessionWav: File? = null
    private var sessionAudioDumped = false
    private var sessionPeakDb = 0f
    private var sessionRmsDb = 0f
    private var lastLoggedState: String? = null

    private val overlayListener = object : OverlayController.Listener {
        override fun onPress() = this@DictationService.onPress()
        override fun onRelease() = this@DictationService.onRelease()
        override fun onCancel() = cancelSession()
    }

    /** Screen lock cycle: a dismissed bubble stays hidden until the next unlock. */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> overlay.onScreenOff()
                Intent.ACTION_SCREEN_ON -> overlay.onScreenOn()
                Intent.ACTION_USER_PRESENT -> overlay.onUserPresent()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay.relayout()
    }

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        audioSource = audioSourceFactory(this)
        overlay = OverlayController(this, haptics = VibratorHaptics.from(this) { settings.hapticsEnabled })
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        engineHost = DictationEngineHost(
            createEngine = { EngineFactory.create(this, settings) },
            clock = { SystemClock.elapsedRealtime() },
            idleMs = settings.idleUnloadSeconds.coerceAtLeast(30) * 1000L,
        )
        watchdogJob = scope.launch {
            while (isActive) {
                delay(ModelManager.WATCHDOG_INTERVAL_MS)
                if (!pressed && !sessionActive) engineHost.unloadIfIdle()
            }
        }
        createNotificationChannel()
        scope.launch {
            DictationStateHolder.state.collect { current ->
                overlay.update(current)
                updateNotification(current)
            }
        }
        publishState(DictationState.Idle)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopEverything()
                return START_NOT_STICKY
            }
            ACTION_SETTINGS -> openSettings()
            ACTION_SHOW_BUBBLE -> overlay.showAgain()
        }
        val prohibitMicType = intent?.getBooleanExtra(EXTRA_NO_MIC, false) == true
        ensureForeground(withMicrophone = !prohibitMicType && hasMicrophonePermission())
        startOverlay()
        return START_STICKY
    }

    private fun startOverlay() {
        if (overlay.isShowing) {
            overlay.update(DictationStateHolder.state.value)
            return
        }
        if (!overlay.show(overlayListener)) {
            notifyOverlayMissing()
        } else {
            overlay.update(DictationStateHolder.state.value)
        }
    }

    private fun onPress() {
        if (pressed) return
        if (DictationStateHolder.state.value.isBusy) return
        targetCapture()
        pressed = true
        sessionActive = true
        sessionId += 1
        val id = sessionId
        sessionStartElapsed = SystemClock.elapsedRealtime()
        speechDetected = false
        currentLevel = 0f
        engineHost.beginSession()
        engineReady = false
        resetSessionAudio()
        stateLog("tap-start session=$id")
        stateResetJob?.cancel()
        val modelName = settings.customModels.firstOrNull { it.id == settings.modelId }?.displayName
            ?: ModelCatalog.byId(settings.modelId)?.displayName
            ?: settings.modelId
        telemetry = null
        val tm = telemetryFactory(this)
        telemetry = tm
        tm?.tTapStart = SystemClock.elapsedRealtime()
        tm?.model = settings.modelId
        tm?.threads = WhisperCppEngine.DEFAULT_THREADS
        publishState(DictationState.Loading("Loading $modelName\u2026"))
        loadStartElapsed = SystemClock.elapsedRealtime()

        if (!hasMicrophonePermission()) {
            fail(getString(R.string.error_mic))
            return
        }
        ensureForeground(withMicrophone = true)
        if (!startAudio(id)) return
        stateLog("capture-start session=$id")
        tm?.tMicOpen = SystemClock.elapsedRealtime()
        tm?.sampleRate = SAMPLE_RATE

        val modelId = settings.modelId
        scope.launch {
            try {
                stateLog("model-load-start model=$modelId")
                withContext(Dispatchers.Default) {
                    engineHost.prepare(modelId)
                    engineHost.load()
                }
                telemetry?.engineLoadMs = SystemClock.elapsedRealtime() - loadStartElapsed
                stateLog("model-load-end model=$modelId ms=${telemetry?.engineLoadMs}")
            } catch (t: Throwable) {
                if (pressed && id == sessionId) fail(t.message ?: "Engine failed to load")
                return@launch
            }
            if (!pressed || id != sessionId) return@launch
            engineReady = true
            val elapsed = SystemClock.elapsedRealtime() - sessionStartElapsed
            publishState(DictationState.Recording(elapsed, currentLevel, speechDetected))
            startTimer(id)
        }
    }

    private fun startAudio(id: Int): Boolean {
        var started = true
        try {
            audioSource.start(
                onFrame = { samples, capturedAt ->
                    if (!sessionActive || id != sessionId) return@start
                    if (!engineHost.addFrame(samples)) {
                        if (sessionActive && id == sessionId) {
                            scope.launch { fail("Audio buffer overflow; dictation aborted") }
                        }
                        return@start
                    }
                    val rms = AudioRecordSource.rms(samples)
                    currentLevel = MicLevel.fromRms(rms)
                    if (rms > SPEECH_RMS_THRESHOLD) speechDetected = true
                    if (engineReady) {
                        mainHandler.post {
                            if (pressed && id == sessionId) {
                                publishState(
                                    DictationState.Recording(
                                        SystemClock.elapsedRealtime() - sessionStartElapsed,
                                        currentLevel,
                                        speechDetected,
                                    ),
                                )
                            }
                        }
                    }
                },
                onError = { throwable ->
                    if (sessionActive && id == sessionId) {
                        scope.launch { fail(throwable.message ?: "Audio capture failed") }
                    }
                },
            )
        } catch (t: Throwable) {
            started = false
            fail(t.message ?: "Audio capture failed")
        }
        return started
    }

    private fun startTimer(id: Int) {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive && pressed && id == sessionId) {
                val elapsed = SystemClock.elapsedRealtime() - sessionStartElapsed
                if (elapsed >= MAX_HOLD_MS) {
                    onRelease()
                    break
                }
                publishState(DictationState.Recording(elapsed, currentLevel, speechDetected))
                delay(100L)
            }
        }
    }

    private fun onRelease() {
        if (!pressed) return
        pressed = false
        timerJob?.cancel()
        if (!sessionActive) return
        sessionActive = false
        val holdMs = SystemClock.elapsedRealtime() - sessionStartElapsed
        stateLog("tap-stop holdMs=$holdMs session=$sessionId")
        stopAudio()

        val captured = engineHost.finishSession()
        if (captured == null || captured.sampleCount == 0L) {
            publishState(DictationState.Idle)
            return
        }
        val samples = captured.toFloatArray()
        val durationMs = captured.durationMs()
        dumpSessionAudio(samples)
        if (holdMs < MIN_HOLD_MS && !speechDetected) {
            stateLog("session-too-short holdMs=$holdMs audioMs=$durationMs")
            telemetry?.gateVerdict = "too-short"
            writeSidecar("too-short", "hold too short", "", null)
            telemetry?.publishTelemetry(result = "cancelled", error = "hold too short")
            telemetry = null
            publishState(DictationState.Idle)
            Toast.makeText(this, R.string.hold_to_talk, Toast.LENGTH_SHORT).show()
            return
        }
        if (durationMs < MIN_AUDIO_MS) {
            stateLog("session-too-short audioMs=$durationMs")
            telemetry?.gateVerdict = "too-short"
            writeSidecar("too-short", "no audio captured", "", null)
            telemetry?.publishTelemetry(result = "cancelled", error = "no audio captured")
            telemetry = null
            publishState(DictationState.Idle)
            return
        }
        finalizeSession(samples, durationMs)
    }

    private fun finalizeSession(samples: FloatArray, durationMs: Long) {
        val energy = AudioEnergy.of(samples)
        publishState(DictationState.Processing())
        val tapStopElapsed = SystemClock.elapsedRealtime()
        val envelope = SpeechEnvelope.of(samples)
        Log.d(TAG, "captured ${samples.size} samples (${durationMs} ms) ${envelope.gateLog()}")
        telemetry?.tTapStop = tapStopElapsed
        telemetry?.audioMs = durationMs
        telemetry?.peakDbfs = envelope.peakDb
        telemetry?.rmsDbfs = SpeechEnvelope.toDbfs(energy.rms)
        telemetry?.noiseFloorDbfs = envelope.floorDb
        telemetry?.gateThresholdDb = SpeechEnvelope.GATE_MARGIN_DB
        sessionPeakDb = envelope.peakDb
        sessionRmsDb = SpeechEnvelope.toDbfs(energy.rms)
        stateLog(
            "gate-input samples=${samples.size} audioMs=$durationMs peak=${envelope.peakDb} " +
                "floor=${envelope.floorDb}",
        )

        if (energy.isDigitalSilence) {
            telemetry?.gateVerdict = "silent-mic"
            stateLog("gate=silent-mic")
            writeSidecar("silent-mic", TranscriptGate.SILENT_MIC_MESSAGE, "", null)
            telemetry?.publishTelemetry(result = "error", error = TranscriptGate.SILENT_MIC_MESSAGE)
            publishState(DictationState.Error(TranscriptGate.SILENT_MIC_MESSAGE))
            scheduleReset()
            return
        }
        val speech = envelope.isSpeech
        if (!speech) {
            telemetry?.gateVerdict = "no-speech"
            val message = envelope.gateMessage()
            stateLog("gate=no-speech message=$message")
            writeSidecar("no-speech", message, "", null)
            telemetry?.publishTelemetry(result = "error", error = message)
            publishState(DictationState.NothingHeard(message))
            scheduleReset()
            return
        }
        telemetry?.gateVerdict = "speak"
        telemetry?.language = settings.effectiveLanguage() ?: "auto"
        val language = settings.effectiveLanguage()
        stateLog("gate=speak language=${language ?: "auto"}")
        val inferStart = SystemClock.elapsedRealtime()
        scope.launch {
            try {
                stateLog("transcribe-start samples=${samples.size} audioMs=$durationMs")
                val transcript = withContext(Dispatchers.Default) {
                    engineHost.transcribe(samples, durationMs, language)
                }
                telemetry?.engineInferMs = SystemClock.elapsedRealtime() - inferStart
                stateLog("transcribe-end ms=${telemetry?.engineInferMs} chars=${transcript.text.length}")
                val text = when (val decision = TranscriptGate.evaluate(transcript.text, speech, energy.peak)) {
                    is TranscriptGate.Decision.Reject -> {
                        stateLog("transcript-rejected reason=${decision.reason}")
                        writeSidecar("reject-transcript", decision.reason, "", "")
                        telemetry?.publishTelemetry(result = "rejected", error = decision.reason)
                        publishState(
                            if (decision.message == TranscriptGate.SILENT_MIC_MESSAGE) {
                                DictationState.Error(decision.message)
                            } else {
                                DictationState.NothingHeard(decision.message)
                            },
                        )
                        scheduleReset()
                        return@launch
                    }
                    is TranscriptGate.Decision.Speak -> decision.text
                }
                telemetry?.textLen = text.length
                DictationStateHolder.publishTranscript(text)
                val result = inserterFactory(this@DictationService).insert(text)
                telemetry?.tInserted = SystemClock.elapsedRealtime()
                val (message, inserted) = when (result) {
                    InsertResult.Inserted -> "Inserted" to true
                    is InsertResult.Copied -> COPIED_MESSAGE to true
                    is InsertResult.Failed -> "Copy failed: ${result.reason}" to false
                    is InsertResult.Rejected -> "Nothing inserted: ${result.reason}" to false
                }
                writeSidecar("transcribed", null, text, insertedText = if (inserted) text else null)
                stateLog("insert result=$result inserted=$inserted chars=${text.length}")
                telemetry?.insertMethod = when (result) {
                    is InsertResult.Copied -> "clipboard"
                    else -> "accessibility"
                }
                telemetry?.targetPackage = AccessibilityInserter.lastTargetPackage
                telemetry?.targetChanged = (result as? InsertResult.Rejected)?.reason
                    ?.contains("target changed") == true || AccessibilityInserter.lastTargetChanged == true
                if (inserted) {
                    telemetry?.publishTelemetry(result = "inserted", error = null)
                    publishState(resultState(result, message))
                } else {
                    telemetry?.publishTelemetry(result = "insert-failed", error = message)
                    publishState(DictationState.Error(message))
                }
                updateNotification(
                    if (inserted) resultState(result, message) else DictationState.Error(message),
                    force = true,
                )
                if (inserted) scheduleReset(SUCCESS_DWELL_MS) else scheduleReset()
            } catch (t: Throwable) {
                fail(t.message ?: "Transcription failed")
            }
        }
    }

    private fun resultState(result: InsertResult, message: String): DictationState =
        if (result is InsertResult.Copied) DictationState.Copied(message) else DictationState.Success(message)

    private fun cancelSession() {
        if (!pressed && !sessionActive) return
        stateLog("cancel session=$sessionId")
        pressed = false
        sessionActive = false
        sessionId += 1
        timerJob?.cancel()
        stopAudio()
        val captured = engineHost.finishSession()
        if (captured != null && captured.sampleCount > 0L) {
            dumpSessionAudio(captured.toFloatArray())
            telemetry?.gateVerdict = "cancelled"
            writeSidecar("cancelled", "cancelled by user", "", null)
        } else {
            engineHost.cancelSession()
        }
        telemetry?.publishTelemetry(result = "cancelled", error = "cancelled by user")
        telemetry = null
        publishState(DictationState.Idle)
    }

    private fun wavDumpEnabled(): Boolean =
        DictationService.wavDumpEnabled && debugVariant

    private fun timestampedName(): String = DebugWavDump.stamp(System.currentTimeMillis())

    private fun stateLog(event: String) {
        Log.i(STATE_TAG, event)
    }

    private fun resetSessionAudio() {
        sessionWav = null
        sessionAudioDumped = false
        sessionPeakDb = 0f
        sessionRmsDb = 0f
    }

    /** Debug builds save the raw capture of every session, including aborted ones. */
    private fun dumpSessionAudio(samples: FloatArray): File? {
        if (sessionAudioDumped) return sessionWav
        sessionAudioDumped = true
        if (!wavDumpEnabled() || samples.isEmpty()) return null
        return runCatching {
            val energy = AudioEnergy.of(samples)
            sessionPeakDb = SpeechEnvelope.of(samples).peakDb
            sessionRmsDb = SpeechEnvelope.toDbfs(energy.rms)
            DebugWavDump.dump(filesDir, timestampedName(), samples).also {
                sessionWav = it
                Log.d(TAG, "debug WAV dump: $it")
            }
        }.getOrNull()
    }

    private fun writeSidecar(verdict: String, reason: String?, transcript: String, insertedText: String?) {
        val dump = sessionWav ?: return
        val sidecar = org.json.JSONObject()
            .put("verdict", verdict)
            .put("peak_dBFS", sessionPeakDb)
            .put("rms_dBFS", sessionRmsDb)
            .put("threshold", SpeechEnvelope.GATE_MARGIN_DB)
            .put("language", settings.effectiveLanguage() ?: "auto")
            .put("model", settings.modelId)
            .put("transcript", transcript)
            .put("inserted_text", insertedText ?: "")
            .put("target_package", AccessibilityInserter.lastTargetPackage ?: org.json.JSONObject.NULL)
            .put("engine_ms", telemetry?.engineInferMs ?: 0L)
            .put("ts", System.currentTimeMillis())
        if (!reason.isNullOrBlank()) sidecar.put("error", reason)
        DebugWavDump.writeSidecar(dump, sidecar)
    }

    private fun fail(message: String) {
        stateLog("fail: $message")
        pressed = false
        sessionActive = false
        sessionId += 1
        timerJob?.cancel()
        stopAudio()
        val captured = engineHost.finishSession()
        if (captured != null && captured.sampleCount > 0L) {
            dumpSessionAudio(captured.toFloatArray())
        } else {
            engineHost.cancelSession()
        }
        telemetry?.gateVerdict = telemetry?.gateVerdict?.takeIf { it.isNotBlank() } ?: "error"
        writeSidecar("error", message, "", null)
        telemetry?.error = message
        telemetry?.publishTelemetry(result = "error", error = message)
        telemetry = null
        publishState(DictationState.Error(message))
        scheduleReset()
    }

    private fun scheduleReset(durationMs: Long = ERROR_DWELL_MS) {
        stateResetJob?.cancel()
        stateResetJob = scope.launch {
            delay(durationMs)
            if (!pressed && !sessionActive) publishState(DictationState.Idle)
        }
    }

    private fun stopAudio() {
        stateLog("capture-stop session=$sessionId")
        runCatching { audioSource.stop() }
    }

    private fun stopEverything() {
        settings.overlayEnabled = false
        overlay.clearDismissed()
        pressed = false
        sessionActive = false
        sessionId += 1
        timerJob?.cancel()
        watchdogJob?.cancel()
        stateResetJob?.cancel()
        stopAudio()
        engineHost.cancelSession()
        engineHost.close()
        overlay.hide()
        publishState(DictationState.Idle)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun openSettings() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(intent)
    }

    private fun hasMicrophonePermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun ensureForeground(withMicrophone: Boolean = hasMicrophonePermission()) {
        val type = if (withMicrophone &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        ) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(DictationStateHolder.state.value), type)
        } catch (t: Throwable) {
            updateNotification(
                DictationState.Error(t.message ?: "Foreground service denied"),
                force = true,
            )
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(current: DictationState): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            REQUEST_CONTENT,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val settingsIntent = PendingIntent.getActivity(
            this,
            REQUEST_SETTINGS,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            REQUEST_STOP,
            Intent(this, DictationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = notificationText(current)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, getString(R.string.action_settings), settingsIntent)
            .addAction(0, getString(R.string.action_stop), stopIntent)
            .build()
    }

    private fun notificationText(current: DictationState): String = when (current) {
        is DictationState.Idle -> getString(R.string.notification_text)
        is DictationState.Loading -> current.label
        is DictationState.Recording -> getString(R.string.notification_recording)
        is DictationState.Processing -> getString(R.string.notification_processing)
        is DictationState.Success -> current.message
        is DictationState.Copied -> current.message
        is DictationState.NothingHeard -> current.message
        is DictationState.Error -> current.message
    }

    private fun notifyOverlayMissing() {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_overlay_missing))
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    REQUEST_CONTENT,
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    private fun updateNotification(current: DictationState, force: Boolean = false) {
        val key = current::class.simpleName ?: "state"
        if (!force && key == lastNotificationKey) return
        lastNotificationKey = key
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification(current)) }
    }

    private fun publishState(newState: DictationState) {
        val key = newState::class.simpleName ?: "Unknown"
        if (key != lastLoggedState) {
            lastLoggedState = key
            stateLog("state=$key ${stateDetail(newState)}")
        }
        DictationStateHolder.publish(newState)
    }

    private fun stateDetail(state: DictationState): String = when (state) {
        is DictationState.Loading -> state.label
        is DictationState.Recording -> "elapsedMs=${state.elapsedMs} speech=${state.speechDetected}"
        is DictationState.Processing -> state.label
        is DictationState.Success -> state.message
        is DictationState.Copied -> state.message
        is DictationState.NothingHeard -> state.message
        is DictationState.Error -> state.message
        DictationState.Idle -> ""
    }

    override fun onDestroy() {
        pressed = false
        sessionActive = false
        sessionId += 1
        timerJob?.cancel()
        watchdogJob?.cancel()
        stateResetJob?.cancel()
        stopAudio()
        runCatching { audioSource.release() }
        engineHost.close()
        runCatching { unregisterReceiver(screenReceiver) }
        overlay.hide()
        DictationStateHolder.publish(DictationState.Idle)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.martins.whisper.action.START"
        const val ACTION_STOP = "com.martins.whisper.action.STOP"
        const val ACTION_SHOW_BUBBLE = "com.martins.whisper.action.SHOW_BUBBLE"
        const val ACTION_SETTINGS = "com.martins.whisper.action.SETTINGS"
        const val COPIED_MESSAGE = "Copied \u2014 paste it"
        const val EXTRA_NO_MIC = "no_mic_type"

        const val TAG = "MartinsWhisper"
        const val STATE_TAG = "MartinsWhisperState"
        const val CHANNEL_ID = "dictation"
        const val NOTIFICATION_ID = 4201
        private const val REQUEST_CONTENT = 10
        private const val REQUEST_SETTINGS = 11
        private const val REQUEST_STOP = 12

        private const val SAMPLE_RATE = 16_000
        private const val MIN_HOLD_MS = 400L
        private const val MIN_AUDIO_MS = 150L
        /** Single-shot dictation: one tap-to-tap buffer and one transcribe call. */
        private const val MAX_HOLD_MS = 30_000L
        private const val SUCCESS_DWELL_MS = 600L
        private const val ERROR_DWELL_MS = 1_600L
        private const val SPEECH_RMS_THRESHOLD = 0.015f

        @Volatile
        var inserterFactory: (Context) -> TextInserter = { AccessibilityTextInserter(it) }

        @Volatile
        internal var audioSourceFactory: (Context) -> AudioSource = { AudioRecordSource(it) }

        /** Captures the focused field at the START tap so insertion can verify the target later. */
        @Volatile
        internal var targetCapture: () -> Unit = { AccessibilityInserter.captureTargetAtStart() }

        /** True only on debug builds; a JVM seam so the release path can be exercised. */
        @Volatile
        internal var debugVariant: Boolean = BuildConfig.DEBUG

        /** Release guard for the debug WAV dump; tests override it. */
        @Volatile
        internal var wavDumpEnabled: Boolean = BuildConfig.DEBUG

        /** Per-session telemetry builder; null on release builds. */
        @Volatile
        internal var telemetryFactory: (Context) -> DictationTelemetry? =
            { if (debugVariant) DictationTelemetry(TelemetryRecorder.forContext(it)) else null }

        fun start(context: Context) {
            val intent = Intent(context, DictationService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        /** Starts the service if needed and brings a dismissed bubble back immediately. */
        fun showBubble(context: Context) {
            val intent = Intent(context, DictationService::class.java).setAction(ACTION_SHOW_BUBBLE)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, DictationService::class.java).setAction(ACTION_STOP)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}

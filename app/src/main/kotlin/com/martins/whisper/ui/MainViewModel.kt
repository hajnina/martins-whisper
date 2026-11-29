package com.martins.whisper.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.martins.whisper.asr.ModelRepositoryProvider
import com.martins.whisper.asr.WhisperCppEngine
import com.martins.whisper.core.ComputeBackend
import com.martins.whisper.core.ModelSpec
import com.martins.whisper.core.asr.DownloadProgress
import com.martins.whisper.core.asr.EngineState
import com.martins.whisper.core.asr.ModelCatalog
import com.martins.whisper.core.asr.ModelRepository
import com.martins.whisper.data.SettingsStore
import com.martins.whisper.onboarding.OnboardingStore
import com.martins.whisper.service.DictationService
import com.martins.whisper.ui.home.BubbleHiddenFlag
import com.martins.whisper.ui.home.Readiness
import com.martins.whisper.ui.home.ReadinessInput
import com.martins.whisper.ui.home.ReadinessRules
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DiagnosticsInfo(
    val nativeAvailable: Boolean,
    val nativeError: String?,
    val engine: EngineState,
)

/** Everything the screens show, read live from the system and the settings store. */
data class MainUiState(
    val permissions: PermissionSnapshot,
    val readiness: Readiness,
    /** [SettingsStore.LANGUAGE_AUTO] or a whisper language code. */
    val languageCode: String,
    val modelName: String,
    val modelInstalled: Boolean,
    val hapticsEnabled: Boolean,
    val bubbleEnabled: Boolean,
    val bootStart: Boolean,
    val backend: ComputeBackend,
    val idleUnloadSeconds: Int,
    val onboardingCompleted: Boolean,
    val diagnostics: DiagnosticsInfo,
)

/**
 * The single state holder behind the Compose screens. It owns no Android views and survives
 * rotation; the model download keeps running while the user moves between screens.
 */
class MainViewModel(
    private val app: Application,
    private val settings: SettingsStore = SettingsStore(app),
    private val repository: ModelRepository = ModelRepositoryProvider.forContext(app),
    private val onboardingStore: OnboardingStore = OnboardingStore(app),
    private val readPermissions: () -> PermissionSnapshot = { SystemPermissions.read(app) },
    private val readBubbleHidden: () -> Boolean = { BubbleHiddenFlag.read(app) },
    private val startService: () -> Unit = { DictationService.start(app) },
    private val stopService: () -> Unit = { DictationService.stop(app) },
    private val showBubble: () -> Unit = { DictationService.showBubble(app) },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : AndroidViewModel(app) {

    private val browser = ModelBrowser(
        specs = modelSpecs(),
        installedIds = installedModelIds(),
        selectedId = settings.modelId,
    )

    private val _models = MutableStateFlow(browser.state)
    val models: StateFlow<ModelBrowserState> = _models.asStateFlow()

    private val _state = MutableStateFlow(buildState())
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    private var lastProgressAt = 0L

    /** The overlay writes overlay_hidden when the bubble is dismissed or restored; keep Home honest. */
    private val hiddenObserver = BubbleHiddenFlag.observe(app) { refresh() }

    override fun onCleared() {
        hiddenObserver.close()
    }

    /** Re-reads permissions, settings and installed models. Cheap; call on resume and after fixes. */
    fun refresh() {
        browser.syncInstalled(installedModelIds())
        pushModels()
        _state.value = buildState()
    }

    // ---- settings -------------------------------------------------------------------------

    fun setLanguage(code: String) {
        if (!SettingsStore.isSupportedLanguage(code)) return
        settings.language = code
        refresh()
    }

    fun setHaptics(enabled: Boolean) {
        settings.hapticsEnabled = enabled
        refresh()
    }

    fun setBootStart(enabled: Boolean) {
        settings.bootStart = enabled
        refresh()
    }

    fun setBackend(backend: ComputeBackend) {
        settings.backend = backend
        refresh()
    }

    fun setIdleUnloadSeconds(seconds: Int) {
        settings.idleUnloadSeconds = seconds
        refresh()
    }

    fun resetBubblePosition() {
        settings.resetBubblePosition()
        // A running bubble re-reads the position when it next starts; restarting is the overlay lane's call.
        refresh()
    }

    /**
     * Shows or hides the bubble. Returns false when the overlay permission blocks showing it, so
     * the caller can route the user to the permission instead of pretending it worked.
     */
    fun setBubbleEnabled(enabled: Boolean): Boolean {
        if (!enabled) {
            settings.overlayEnabled = false
            stopService()
            refresh()
            return true
        }
        if (!readPermissions().overlay) {
            settings.overlayEnabled = false
            refresh()
            return false
        }
        settings.overlayEnabled = true
        val wasHidden = readBubbleHidden()
        BubbleHiddenFlag.clear(app)
        // A running controller must hear about it, or the bubble stays a sliver until the next unlock.
        if (wasHidden) showBubble() else startService()
        refresh()
        return true
    }

    fun restartOnboarding() {
        onboardingStore.reset()
        refresh()
    }

    fun completeOnboarding() {
        onboardingStore.markCompleted()
        refresh()
    }

    // ---- models ---------------------------------------------------------------------------

    fun selectModel(id: String) {
        if (browser.state.row(id) == null) return
        settings.modelId = id
        browser.select(id)
        pushModels()
        _state.value = buildState()
    }

    /** Starts downloading the selected model unless it is already installed or busy. */
    fun ensureSelectedModel() {
        val id = settings.modelId
        if (browser.state.row(id)?.installed == true) return
        downloadModel(id)
    }

    fun downloadModel(id: String) {
        val spec = specById(id) ?: return
        if (spec.url == null) return
        if (!browser.begin(id, ModelAction.DOWNLOAD)) return
        pushModels()
        viewModelScope.launch {
            try {
                withContext(io) { repository.install(spec = spec) { progress -> publishProgress(progress) } }
                browser.completeInstalled(id)
            } catch (t: Throwable) {
                browser.fail(t.message ?: t.javaClass.simpleName)
            }
            refresh()
        }
    }

    fun importModel(id: String, uri: Uri) {
        val spec = specById(id) ?: return
        if (!browser.begin(id, ModelAction.IMPORT)) return
        pushModels()
        viewModelScope.launch {
            var temp: File? = null
            try {
                withContext(io) {
                    val tempFile = File(app.cacheDir, "model-import-${System.currentTimeMillis()}.bin")
                    temp = tempFile
                    copyUri(uri, tempFile)
                    repository.importFile(spec = spec, source = tempFile) { progress -> publishProgress(progress) }
                }
                browser.completeInstalled(id)
            } catch (t: Throwable) {
                browser.fail(t.message ?: t.javaClass.simpleName)
            } finally {
                temp?.delete()
            }
            refresh()
        }
    }

    fun importCustomModel(uri: Uri) {
        val displayName = queryDisplayName(uri)
        val spec = ModelCatalog.custom(
            id = uniqueCustomModelId(displayName),
            fileName = displayName,
            displayName = displayName,
        )
        if (!browser.begin(spec, ModelAction.IMPORT)) return
        pushModels()
        viewModelScope.launch {
            var temp: File? = null
            try {
                val result = withContext(io) {
                    val tempFile = File(app.cacheDir, "custom-model-import-${System.currentTimeMillis()}.bin")
                    temp = tempFile
                    copyUri(uri, tempFile)
                    repository.importFile(spec = spec, source = tempFile) { progress -> publishProgress(progress) }
                }
                val imported = spec.copy(
                    sha256 = result.sha256 ?: error("Could not compute the model checksum"),
                    sizeBytes = result.bytes.takeIf { it > 0 },
                )
                settings.addCustomModel(imported)
                settings.modelId = imported.id
                browser.setSpecs(modelSpecs())
                browser.completeInstalled(imported.id)
                browser.select(imported.id)
            } catch (t: Throwable) {
                browser.fail(t.message ?: t.javaClass.simpleName)
                browser.setSpecs(modelSpecs())
            } finally {
                temp?.delete()
            }
            refresh()
        }
    }

    fun deleteModel(id: String) {
        val spec = specById(id) ?: return
        if (!browser.begin(id, ModelAction.DELETE)) return
        pushModels()
        viewModelScope.launch {
            var failed = false
            try {
                val deleted = withContext(io) { repository.delete(spec) }
                if (deleted) browser.completeDeleted(id) else browser.fail("Model file was already absent")
            } catch (t: Throwable) {
                failed = true
                browser.fail(t.message ?: t.javaClass.simpleName)
            }
            if (!failed && spec.url == null) {
                settings.removeCustomModel(id)
                if (settings.modelId == id) settings.modelId = ModelCatalog.DEFAULT_MODEL_ID
                browser.setSpecs(modelSpecs())
                browser.select(settings.modelId)
            }
            refresh()
        }
    }

    fun dismissModelMessage() {
        browser.dismissMessage()
        pushModels()
    }

    // ---- internals ------------------------------------------------------------------------

    private fun publishProgress(progress: DownloadProgress) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastProgressAt < PROGRESS_INTERVAL_MS) return
        lastProgressAt = now
        // Called from the IO thread; StateFlow.value is thread-safe and the browser is only
        // mutated from here while a transfer is running (all other mutators check begin()).
        browser.progress(progress.fraction, progress.bytesDownloaded, progress.totalBytes)
        pushModels()
        val readiness = _state.value.readiness
        if (!readiness.isReady) _state.value = buildState()
    }

    private fun pushModels() {
        _models.value = browser.state
    }

    private fun buildState(): MainUiState {
        val permissions = readPermissions()
        val modelId = settings.modelId
        val row = browser.state.row(modelId)
        val installed = row?.installed == true
        val transfer = browser.state.transfer
        val busy = transfer != null && transfer.modelId == modelId && transfer !is ModelTransfer.Delete
        val fraction = when (transfer) {
            is ModelTransfer.Download -> transfer.fraction
            is ModelTransfer.Import -> transfer.fraction
            else -> null
        }
        val readiness = ReadinessRules.evaluate(
            ReadinessInput(
                permissions = permissions,
                modelInstalled = installed,
                modelProgress = fraction,
                modelBusy = busy,
                bubbleEnabled = settings.overlayEnabled,
                bubbleHidden = readBubbleHidden(),
            ),
        )
        return MainUiState(
            permissions = permissions,
            readiness = readiness,
            languageCode = settings.effectiveLanguage() ?: SettingsStore.LANGUAGE_AUTO,
            modelName = specById(modelId)?.displayName ?: modelId,
            modelInstalled = installed,
            hapticsEnabled = settings.hapticsEnabled,
            bubbleEnabled = settings.overlayEnabled,
            bootStart = settings.bootStart,
            backend = settings.backend,
            idleUnloadSeconds = settings.idleUnloadSeconds,
            onboardingCompleted = onboardingStore.isCompleted(),
            diagnostics = DiagnosticsInfo(
                nativeAvailable = WhisperCppEngine.isNativeAvailable,
                nativeError = WhisperCppEngine.nativeLoadError,
                engine = settings.engineState,
            ),
        )
    }

    private fun modelSpecs(): List<ModelSpec> =
        ModelCatalog.specs + settings.customModels.filter { ModelCatalog.byId(it.id) == null }

    private fun specById(id: String): ModelSpec? = modelSpecs().firstOrNull { it.id == id }

    private fun installedModelIds(): Set<String> =
        modelSpecs().filter { repository.isInstalled(it) }.map { it.id }.toSet()

    private fun copyUri(uri: Uri, target: File) {
        val input = app.contentResolver.openInputStream(uri) ?: error("Cannot open the selected file")
        input.use { source -> target.outputStream().use { out -> source.copyTo(out) } }
    }

    private fun queryDisplayName(uri: Uri): String {
        val fromProvider = runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()
        return (fromProvider ?: uri.lastPathSegment?.substringAfterLast('/'))
            ?.takeIf { it.isNotBlank() }
            ?: "custom-model.bin"
    }

    private fun uniqueCustomModelId(displayName: String): String {
        val base = displayName.substringBeforeLast('.')
            .lowercase()
            .map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '-' }
            .joinToString("")
            .trim('-')
            .take(40)
            .ifBlank { "model" }
        val taken = modelSpecs().map { it.id }.toSet()
        var candidate = "custom-$base"
        var suffix = 2
        while (candidate in taken) candidate = "custom-$base-${suffix++}"
        return candidate
    }

    companion object {
        private const val PROGRESS_INTERVAL_MS = 100L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                MainViewModel(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application)
            }
        }
    }
}

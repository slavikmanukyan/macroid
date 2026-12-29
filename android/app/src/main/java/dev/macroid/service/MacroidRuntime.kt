package dev.macroid.service

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import dev.macroid.BuildConfig
import dev.macroid.R
import dev.macroid.clipboard.AndroidClipboardAccess
import dev.macroid.clipboard.ClipboardEngine
import dev.macroid.clipboard.ClipboardMessageHandler
import dev.macroid.clipboard.ClipboardOutbound
import dev.macroid.clipboard.ClipboardPushBus
import dev.macroid.clipboard.ClipboardPushReason
import dev.macroid.clipboard.ClipboardPushTrigger
import android.net.Uri
import android.os.Build
import android.widget.Toast
import dev.macroid.filedrop.DownloadsFolder
import dev.macroid.filedrop.FileDropEngine
import dev.macroid.filedrop.FileDropMessageHandler
import dev.macroid.filedrop.FileDropNotifier
import dev.macroid.filedrop.FileDropStorage
import dev.macroid.filedrop.FileTransferHistory
import dev.macroid.filedrop.FileTransferHistoryEntry
import dev.macroid.filedrop.MediaStoreDownloads
import dev.macroid.filedrop.PhoneFileLibrary
import dev.macroid.protocol.FileBrowsePath
import dev.macroid.protocol.FileDropAck
import dev.macroid.protocol.FileDropOffer
import dev.macroid.protocol.FileListRequest
import dev.macroid.protocol.FileListResult
import dev.macroid.protocol.FilePullRequest
import dev.macroid.actions.ActionResultHandler
import dev.macroid.actions.QuickActionClient
import dev.macroid.actions.QuickActionFeedback
import dev.macroid.actions.QuickActionOutcome
import dev.macroid.i18n.ContextStringResolver
import dev.macroid.i18n.StringResolver
import dev.macroid.discovery.MacroidQrParser
import dev.macroid.discovery.TailscaleInterfaces
import dev.macroid.protocol.ClipboardCapabilities
import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.ClipboardSnapshot
import dev.macroid.protocol.ClipboardUpdate
import dev.macroid.protocol.DEFAULT_PORT
import dev.macroid.protocol.Capabilities
import dev.macroid.protocol.DeviceHello
import dev.macroid.protocol.MAX_TERMINAL_COMMAND_CHARS
import dev.macroid.protocol.ScreenControlStatus
import dev.macroid.protocol.ScreenKey
import dev.macroid.protocol.ScreenPointer
import dev.macroid.protocol.ScreenStart
import dev.macroid.protocol.ScreenStatus
import dev.macroid.protocol.TerminalOutput
import dev.macroid.protocol.TerminalStatus
import dev.macroid.screen.ScreenMessageHandler
import dev.macroid.terminal.TerminalCommandMatch
import dev.macroid.terminal.TerminalMessageHandler
import dev.macroid.protocol.PreparedClipboardImage
import dev.macroid.notifications.DeviceHelloHandler
import dev.macroid.notifications.ForwardingNotificationAccess
import dev.macroid.notifications.NotificationAccess
import dev.macroid.notifications.NotificationAccessSettings
import dev.macroid.notifications.NotificationMessageHandler
import dev.macroid.notifications.NotificationMirrorEngine
import dev.macroid.notifications.NotificationSnapshot
import dev.macroid.transport.DeviceToken
import dev.macroid.transport.EncryptedTokenStore
import dev.macroid.transport.MacroidTransport
import dev.macroid.transport.PeerEndpoint
import dev.macroid.transport.SocketSessionState
import dev.macroid.transport.TokenStore
import dev.macroid.ui.ScreenViewPolicy
import dev.macroid.ui.MacroidStateHolder
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.PairingError
import dev.macroid.ui.PairingFormState
import dev.macroid.ui.TailscaleHint
import dev.macroid.shizuku.ClipboardAutoSyncPolicy
import dev.macroid.shizuku.ShizukuClipboardController
import dev.macroid.ui.FileDropProgressUi
import dev.macroid.ui.IncomingFileDropUi
import dev.macroid.ui.SyncedClipboardItem
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * Process-wide wiring for the foreground service, push activities, and Compose UI.
 * Transport and clipboard implementations are reached through the public
 * interfaces stubbed on main.
 */
object MacroidRuntime : ClipboardPushTrigger {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val coordinator = ClipboardPushCoordinator()
    private val qrParser = MacroidQrParser()

    private lateinit var appContext: Context
    private lateinit var strings: StringResolver
    private lateinit var prefs: SharedPreferences
    private lateinit var orchestrator: SyncOrchestrator
    private lateinit var tokenStore: TokenStore
    private lateinit var clipboardEngine: ClipboardEngine
    private lateinit var clipboardAccess: AndroidClipboardAccess
    private lateinit var transport: MacroidTransport
    private lateinit var localDeviceId: String
    @Volatile
    private var mediaCancelled = false
    /** Hash of the image being uploaded, so one press does not send it twice. Main thread only. */
    private var imageInFlight: String? = null
    @Volatile
    private var peerCapabilities: Set<String> = DeviceHello.V1_CAPABILITIES.toSet()
    /** False until the Mac says what it supports. Before that [peerCapabilities] is only a guess. */
    private val peerHelloSeen = MutableStateFlow(false)
    private lateinit var fileDropEngine: FileDropEngine
    private lateinit var fileDropHandler: FileDropMessageHandler
    private lateinit var fileHistory: FileTransferHistory
    private lateinit var phoneFiles: PhoneFileLibrary
    @Volatile
    private var pendingOutboundAck: FileDropOffer? = null
    @Volatile
    private var outboundCacheFile: File? = null
    private lateinit var shizukuController: ShizukuClipboardController
    private lateinit var notificationEngine: NotificationMirrorEngine
    private val notificationAccess = ForwardingNotificationAccess()
    private lateinit var quickActionClient: QuickActionClient
    private lateinit var screenHandler: ScreenMessageHandler
    private lateinit var terminalHandler: TerminalMessageHandler
    @Volatile
    private var latestScreenFrame: ByteArray? = null
    private var screenControlRetryJob: Job? = null
    private var screenControlRetryAttempt = 0
    private var screenControlLocalStop = false
    private val screenControlRetryDelaysMs = longArrayOf(2_000, 4_000, 8_000)
    private val autoSyncPolicy = ClipboardAutoSyncPolicy(
        coordinator = coordinator,
        syncSensitive = { ::clipboardEngine.isInitialized && clipboardEngine.syncSensitive },
    )

    private val _uiState = MutableStateFlow(MacroidUiState())
    val uiState: StateFlow<MacroidUiState> = _uiState.asStateFlow()

    val stateHolder: MacroidStateHolder by lazy {
        MacroidStateHolder(
            initial = _uiState.value,
            onState = { _uiState.value = it },
            completionScope = scope
        )
    }

    @Volatile
    private var initialized = false

    var filePickLauncher: (() -> Unit)? = null

    fun requestFilePick() {
        filePickLauncher?.invoke()
    }

    @Synchronized
    fun ensureInitialized(context: Context) {
        if (initialized) return
        appContext = context.applicationContext
        strings = ContextStringResolver(appContext)
        prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Drop any leftover plaintext token from earlier builds. Tokens live in TokenStore.
        if (prefs.contains(KEY_TOKEN)) {
            prefs.edit().remove(KEY_TOKEN).apply()
        }
        val deviceId = prefs.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_DEVICE_ID, it).apply()
        }
        localDeviceId = deviceId
        tokenStore = EncryptedTokenStore.create(appContext)
        transport = MacroidTransport.create(
            tokenStore = tokenStore,
            localDeviceId = deviceId,
            helloFactory = { localHello() },
            socketStateListener = { socketState, _ ->
                scope.launch { onSocketSessionState(socketState) }
            }
        )
        clipboardAccess = AndroidClipboardAccess(appContext)
        clipboardEngine = ClipboardEngine(
            clipboard = clipboardAccess,
            localDeviceId = deviceId
        )
        clipboardEngine.syncSensitive = prefs.getBoolean(KEY_SYNC_SENSITIVE, false)
        clipboardEngine.syncMedia = prefs.getBoolean(KEY_SYNC_MEDIA, true)
        clipboardEngine.maxImageBytes = prefs.getInt(KEY_MAX_IMAGE_BYTES, 8_388_608)
        clipboardAccess.maxImageBytes = clipboardEngine.maxImageBytes
        clipboardAccess.maxImageDimension = prefs.getInt(KEY_MAX_IMAGE_DIMENSION, 4096)
        clipboardEngine.asyncLocalChange = { reason ->
            scope.launch { clipboardEngine.requestPushAwaitingImage(reason) }
        }
        ClipboardPushBus.bind(clipboardEngine)
        MacroidClientRegistry.pairingClient = transport.pairing
        MacroidClientRegistry.socketClient = TlsAwareSocketClient(transport.socket) {
            prefs.getBoolean(KEY_TLS, false)
        }
        val clipboardHandler = ClipboardMessageHandler(
            engine = clipboardEngine,
            localDeviceId = deviceId,
            send = { envelope -> transport.socket.send(envelope) },
            onApplied = { update ->
                coordinator.noteRemoteApply(ClipboardDigest.snapshot(update.text))
                recordInboundRecent(update)
            }
        )
        clipboardHandler.peerSupportsImage = { peerSupportsImage() }
        clipboardHandler.peerSupportsHtml = { peerSupportsHtml() }
        clipboardHandler.onImageRequest = { image -> sendImage(image, quiet = true) }
        clipboardHandler.onImageProgress = { progress, label ->
            if (progress < 0f) {
                stateHolder.setMediaProgress(null, null)
            } else {
                stateHolder.setMediaProgress(progress, label.ifBlank { RuntimeCopy.receivingImage(strings) })
            }
            publish()
        }
        clipboardHandler.onImageApplied = { image ->
            coordinator.noteRemoteApply(
                ClipboardSnapshot("[image]", image.sha256, image.byteLength)
            )
            stateHolder.addRecent(
                SyncedClipboardItem(
                    text = RuntimeCopy.clipboardImageRecent(strings, image.mimeType, image.width, image.height),
                    sha256 = image.sha256,
                    direction = "in"
                )
            )
            stateHolder.setMediaProgress(null, null)
            publish()
        }
        clipboardEngine.onImageOutbound = { image, reason ->
            scope.launch {
                val outcome = sendImage(image, quiet = false)
                // The tile and the notification have no screen of ours to show the result on.
                if (reason == ClipboardPushReason.QUICK_SETTINGS_TILE ||
                    reason == ClipboardPushReason.NOTIFICATION_ACTION
                ) {
                    Toast.makeText(appContext, outcome, Toast.LENGTH_SHORT).show()
                }
            }
        }
        transport.session.register(clipboardHandler)
        notificationEngine = NotificationMirrorEngine(
            ownPackage = appContext.packageName,
            localDeviceId = deviceId,
            mirroringEnabled = { prefs.getBoolean(KEY_NOTIFICATION_MIRRORING, false) },
            fullTextEnabled = { prefs.getBoolean(KEY_NOTIFICATION_FULL_TEXT, false) },
            peerSupportsMirror = { peerCapabilities.contains(Capabilities.NOTIFICATION_MIRROR) },
            send = { envelope ->
                if (orchestrator.status.value == ConnectionStatus.CONNECTED) {
                    transport.socket.send(envelope)
                }
            },
            access = notificationAccess
        )
        transport.session.register(NotificationMessageHandler(notificationEngine))
        transport.session.register(
            DeviceHelloHandler { hello ->
                peerCapabilities = hello.capabilities.toSet()
                peerHelloSeen.value = true
                scope.launch { resumeScreenViewIfOpen() }
            }
        )
        val downloads = File(appContext.cacheDir, "filedrop-verified").also { it.mkdirs() }
        val temp = File(appContext.cacheDir, "filedrop-tmp").also { it.mkdirs() }
        fileDropEngine = FileDropEngine(FileDropStorage(downloads, temp))
        fileHistory = FileTransferHistory(appContext)
        phoneFiles = PhoneFileLibrary(appContext)
        stateHolder.setFileHistory(fileHistory.entries())
        fileDropHandler = FileDropMessageHandler(
            engine = fileDropEngine,
            localDeviceId = deviceId,
            send = { envelope -> transport.socket.send(envelope) },
            senderName = { orchestrator.session?.peerDeviceName ?: RuntimeCopy.pairedMac(strings) },
            onPending = { pending ->
                scope.launch {
                    stateHolder.setPendingFileDrop(
                        IncomingFileDropUi(
                            filename = pending.sanitizedFilename,
                            byteLength = pending.offer.byteLength,
                            senderName = pending.senderName
                        )
                    )
                    publish(feedback = RuntimeCopy.incomingFileNeedsConfirmation(strings, pending.sanitizedFilename))
                    FileDropNotifier.showIncoming(appContext, pending.sanitizedFilename, pending.offer.byteLength, pending.senderName)
                }
            },
            onProgress = {
                scope.launch { publishFileDropProgress() }
            },
            onSaved = { file, offer ->
                scope.launch(Dispatchers.IO) {
                    val published = MediaStoreDownloads.publish(appContext, file, offer?.mimeType)
                    scope.launch {
                        stateHolder.setPendingFileDrop(null)
                        stateHolder.setFileDropProgress(null)
                        stateHolder.setLastReceivedFile(file.name)
                        recordFileHistory(file.name, FileTransferHistoryEntry.Kind.RECEIVED)
                        FileDropNotifier.clear(appContext)
                        FileDropNotifier.showReceived(appContext, file.name)
                        publish(
                            feedback = if (published != null) {
                                RuntimeCopy.savedToDownloads(strings, file.name)
                            } else {
                                RuntimeCopy.savedFile(strings, file.name)
                            }
                        )
                    }
                }
            },
            onFailed = { message ->
                scope.launch {
                    stateHolder.setPendingFileDrop(fileDropEngine.pendingIncoming?.let {
                        IncomingFileDropUi(it.sanitizedFilename, it.offer.byteLength, it.senderName)
                    })
                    publishFileDropProgress()
                    FileDropNotifier.clear(appContext)
                    publish(feedback = message)
                }
            },
            onOutboundFinished = { offer ->
                deleteOutboundCache()
                if (offer != null) {
                    pendingOutboundAck = offer
                    recordFileHistory(offer.filename, FileTransferHistoryEntry.Kind.SENT)
                    scope.launch {
                        publish(feedback = RuntimeCopy.fileWaitingAck(strings, offer.filename))
                        delay(8_000)
                        if (pendingOutboundAck?.transferId == offer.transferId) {
                            pendingOutboundAck = null
                            publish(feedback = RuntimeCopy.fileSent(strings, offer.filename))
                        }
                    }
                }
            },
            onList = { request: FileListRequest -> phoneFiles.list(request.path) },
            onPull = { request: FilePullRequest ->
                val cached = phoneFiles.copyForPull(request.path)
                if (cached == null) {
                    FileListResult(
                        path = FileBrowsePath.parent(request.path),
                        entries = emptyList(),
                        error = "not_found"
                    )
                } else {
                    sendCachedFile(cached, null)
                    null
                }
            },
            onRename = { request -> phoneFiles.rename(request.path, request.newName) },
            onDelete = { request -> phoneFiles.delete(request.path) },
            onAck = { ack: FileDropAck ->
                scope.launch {
                    val pending = pendingOutboundAck
                    if (pending != null && pending.transferId == ack.transferId) {
                        pendingOutboundAck = null
                        stateHolder.setLastDeliveredFile(ack.filename)
                        recordFileHistory(ack.filename, FileTransferHistoryEntry.Kind.DELIVERED)
                        FileDropNotifier.showDelivered(appContext, ack.filename)
                        publish(feedback = RuntimeCopy.fileDelivered(strings, ack.filename))
                    }
                }
            }
        )
        transport.session.register(fileDropHandler)
        orchestrator = SyncOrchestrator(
            pairingClient = MacroidClientRegistry.pairing(),
            socketClient = MacroidClientRegistry.socket(),
            localDeviceId = deviceId,
            appVersion = BuildConfig.VERSION_NAME.removeSuffix("-debug")
        )
        quickActionClient = QuickActionClient(
            localDeviceId = deviceId,
            send = { envelope ->
                if (orchestrator.status.value != ConnectionStatus.CONNECTED) {
                    orchestrator.connect()
                }
                if (orchestrator.status.value != ConnectionStatus.CONNECTED) {
                    false
                } else {
                    try {
                        MacroidClientRegistry.socket().send(envelope)
                        true
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        false
                    }
                }
            },
            isConnected = {
                orchestrator.session != null &&
                    stateHolder.state.value.syncEnabled &&
                    !stateHolder.state.value.paused
            }
        )
        transport.session.register(ActionResultHandler { result ->
            quickActionClient.onResult(result)
        })
        screenHandler = ScreenMessageHandler(
            localDeviceId = deviceId,
            send = { envelope ->
                if (transport.socket.sessionState == SocketSessionState.CONNECTED) {
                    transport.socket.send(envelope)
                }
            },
            onStatus = { status ->
                scope.launch {
                    if (!stateHolder.state.value.screenViewOpen) return@launch
                    stateHolder.setScreenStatus(status.state, status.reason, status.width, status.height)
                    if (status.state == ScreenStatus.STREAMING) {
                        stateHolder.setScreenReconnecting(false)
                        maybeEnableScreenControl()
                    } else {
                        latestScreenFrame = null
                        stateHolder.setScreenControlStatus(ScreenControlStatus.STOPPED, status.reason)
                    }
                    publish()
                }
            },
            onFrame = onFrame@{ frame, bytes ->
                if (!stateHolder.state.value.screenViewOpen) {
                    if (transport.socket.sessionState == SocketSessionState.CONNECTED) {
                        scope.launch { runCatching { screenHandler.sendStop() } }
                    }
                    return@onFrame
                }
                latestScreenFrame = bytes
                scope.launch {
                    if (!stateHolder.state.value.screenViewOpen) return@launch
                    stateHolder.noteScreenFrame(frame.width, frame.height)
                    publish()
                }
            },
            onControlStatus = { status ->
                scope.launch {
                    if (!stateHolder.state.value.screenViewOpen) return@launch
                    stateHolder.setScreenControlStatus(status.state, status.reason)
                    val current = stateHolder.state.value
                    if (status.state == ScreenControlStatus.STOPPED &&
                        current.screenControlRequested &&
                        !screenControlLocalStop &&
                        current.screenStatus == ScreenStatus.STREAMING &&
                        !current.screenReconnecting
                    ) {
                        stateHolder.setScreenControlRequested(false)
                    }
                    if (status.state == ScreenControlStatus.PERMISSION_REQUIRED &&
                        current.screenControlRequested
                    ) {
                        startScreenControlRetry()
                    } else if (status.state != ScreenControlStatus.PERMISSION_REQUIRED) {
                        stopScreenControlRetry()
                    }
                    screenControlLocalStop = false
                    publish()
                }
            }
        )
        transport.session.register(screenHandler)
        terminalHandler = TerminalMessageHandler(
            localDeviceId = deviceId,
            send = { envelope ->
                check(orchestrator.status.value == ConnectionStatus.CONNECTED) {
                    "terminal send requires a connected session"
                }
                transport.socket.send(envelope)
            },
            onStatus = { status ->
                scope.launch {
                    if (!TerminalCommandMatch.applies(status.commandId, stateHolder.state.value.terminalCommandId)) {
                        return@launch
                    }
                    val cwd = if (status.state == TerminalStatus.PERMISSION_REQUIRED) null else status.cwd
                    stateHolder.setTerminalStatus(status.state, status.reason, status.exitCode, cwd)
                    publish()
                }
            },
            onOutput = { output ->
                scope.launch {
                    if (!TerminalCommandMatch.applies(output.commandId, stateHolder.state.value.terminalCommandId)) {
                        return@launch
                    }
                    stateHolder.appendTerminalOutput(output.text, stderr = output.stream == TerminalOutput.STDERR)
                    publish()
                }
            }
        )
        transport.session.register(terminalHandler)
        ClipboardPushBus.listener = { snapshot, reason ->
            scope.launch { handleSnapshot(snapshot, reason) }
        }
        restoreSession()
        shizukuController = ShizukuClipboardController(
            context = appContext,
            onClip = { text, sensitive, itemCount -> onShizukuClip(text, sensitive, itemCount) },
            onStatus = { status ->
                scope.launch {
                    stateHolder.setShizukuStatus(status)
                    publish()
                }
            },
        )
        val shizukuEnabled = prefs.getBoolean(KEY_SHIZUKU_AUTO_SYNC, false)
        stateHolder.setShizukuAutoSync(shizukuEnabled)
        val paired = prefs.getString(KEY_HOST, null) != null
        if (shizukuEnabled && paired) {
            shizukuController.setEnabled(true)
        }
        val mirroring = prefs.getBoolean(KEY_NOTIFICATION_MIRRORING, false)
        val fullText = prefs.getBoolean(KEY_NOTIFICATION_FULL_TEXT, false)
        stateHolder.setNotificationMirroring(mirroring)
        stateHolder.setNotificationFullText(fullText)
        NotificationAccessSettings.setListenerEnabled(appContext, mirroring)
        refreshNotificationAccess()
        initialized = true
        publish()
        scope.launch {
            orchestrator.status.collect { status ->
                publish()
                if (status == ConnectionStatus.CONNECTED) {
                    fileDropEngine.resumeOfferIfNeeded()?.let { offer ->
                        runCatching { fileDropHandler.sendOffer(offer) }
                    }
                } else if (status == ConnectionStatus.DISCONNECTED) {
                    fileDropEngine.pauseInboundOnDisconnect()
                    stopScreenView(sendStop = false)
                    markTerminalDisconnected()
                }
            }
        }
    }

    fun orchestrator(): SyncOrchestrator {
        check(initialized) { "MacroidRuntime is not initialized" }
        return orchestrator
    }

    override fun requestPush(reason: ClipboardPushReason) {
        ensureInitialized(appContext)
        val intent = Intent(appContext, ClipboardPushActivity::class.java).apply {
            putExtra(ClipboardPushActivity.EXTRA_REASON, reason.name)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext.startActivity(intent)
    }

    fun startSyncService() {
        ensureInitialized(appContext)
        if (!stateHolder.state.value.syncEnabled) return
        val intent = Intent(appContext, ClipboardSyncService::class.java)
        appContext.startForegroundService(intent)
    }

    fun onAppFocusedMedia() {
        if (!initialized) return
        if (!peerSupportsImage()) return
        if (!stateHolder.state.value.autoSyncOnFocus) return
        scope.launch {
            if (clipboardEngine.snapshotImageForRequest() == null) return@launch
            clipboardEngine.requestPushAwaitingImage(dev.macroid.clipboard.ClipboardPushReason.APP_FOCUS)
        }
    }

    fun onAppFocused(text: String?, sensitive: Boolean = false) {
        if (!initialized) return
        scope.launch {
            if (peerSupportsImage() && clipboardEngine.snapshotImageForRequest() != null) {
                return@launch
            }
            val auto = stateHolder.state.value.autoSyncOnFocus
            when (val decision = coordinator.evaluateFocus(text, auto)) {
                is PushDecision.Send -> send(decision, sensitive)
                is PushDecision.Skip -> Unit
            }
        }
    }

    /** Text handed to us directly, for example from the share sheet. */
    fun onExplicitText(text: String?, reason: ClipboardPushReason) {
        if (!initialized) return
        scope.launch { pushExplicitText(text, reason, sensitive = false) }
    }

    /**
     * The user pressed push. [onComplete] gets what to tell them, once the clipboard has been read
     * and the caller no longer needs to hold window focus. A large image is still uploading then.
     */
    fun onExplicitClipboard(
        clip: FocusedClipboardClip?,
        reason: ClipboardPushReason,
        onComplete: (message: String?) -> Unit,
    ) {
        if (!initialized) {
            onComplete(null)
            return
        }
        scope.launch {
            var message: String? = null
            try {
                val image = clipboardEngine.snapshotImageForRequest()
                message = when {
                    image != null -> pushExplicitImage(image, reason)
                    clip?.imageOnly == true -> {
                        val problem = if (stateHolder.state.value.syncMedia) {
                            RuntimeCopy.imageUnreadable(strings)
                        } else {
                            RuntimeCopy.imageSyncOff(strings)
                        }
                        publish(feedback = problem)
                        problem
                    }
                    else -> pushExplicitText(clip?.text, reason, clip?.sensitive == true)
                }
            } finally {
                onComplete(message)
            }
        }
    }

    private fun pushExplicitImage(image: PreparedClipboardImage, reason: ClipboardPushReason): String {
        // Opening the app may already be sending this very image.
        if (image.sha256 == imageInFlight) return RuntimeCopy.sendingImage(strings)
        val blocked = outboundBlocker()
        if (blocked != null) {
            publish(feedback = blocked)
            return blocked
        }
        return if (clipboardEngine.pushImageExplicitly(image, reason)) {
            RuntimeCopy.sendingImage(strings)
        } else {
            RuntimeCopy.clipboardFromMac(strings).also { publish(feedback = it) }
        }
    }

    private suspend fun pushExplicitText(
        text: String?,
        reason: ClipboardPushReason,
        sensitive: Boolean,
    ): String? = when (val decision = coordinator.evaluateExplicit(text, reason)) {
        is PushDecision.Send -> send(decision, sensitive)
        is PushDecision.Skip -> {
            val message = if (decision.reason == SkipReason.REMOTE_ECHO) {
                RuntimeCopy.clipboardFromMac(strings)
            } else {
                skipMessage(decision.reason)
            }
            publish(feedback = message)
            message
        }
    }

    suspend fun handleSnapshot(snapshot: ClipboardSnapshot, reason: ClipboardPushReason) {
        val decision = when (reason) {
            ClipboardPushReason.APP_FOCUS ->
                coordinator.evaluateFocus(snapshot.text, stateHolder.state.value.autoSyncOnFocus)
            ClipboardPushReason.AUTO_WATCH ->
                coordinator.evaluateAutoWatch(snapshot.text)
            else ->
                coordinator.evaluateExplicit(snapshot.text, reason)
        }
        when (decision) {
            is PushDecision.Send -> send(
                decision,
                sensitive = clipboardEngine.lastOutbound?.update?.sensitive == true,
                quiet = reason == ClipboardPushReason.AUTO_WATCH,
            )
            is PushDecision.Skip -> if (reason != ClipboardPushReason.AUTO_WATCH) {
                publish(feedback = skipMessage(decision.reason))
            }
        }
    }

    fun onShizukuClip(text: String?, sensitive: Boolean, itemCount: Int) {
        if (!initialized) return
        scope.launch {
            if (!stateHolder.state.value.shizukuAutoSync) return@launch
            val decision = autoSyncPolicy.evaluate(
                dev.macroid.shizuku.AutoSyncClip(
                    text = text,
                    sensitive = sensitive,
                    itemCount = itemCount,
                )
            )
            when (decision) {
                is PushDecision.Skip -> Unit
                is PushDecision.Send -> {
                    val accepted = clipboardEngine.tryAcceptCapturedText(
                        text = decision.snapshot.text,
                        reason = ClipboardPushReason.AUTO_WATCH,
                        sensitive = sensitive,
                    )
                    if (!accepted) return@launch
                    send(decision, sensitive = sensitive, quiet = true)
                }
            }
        }
    }

    fun setShizukuAutoSync(enabled: Boolean) {
        stateHolder.setShizukuAutoSync(enabled)
        prefs.edit().putBoolean(KEY_SHIZUKU_AUTO_SYNC, enabled).apply()
        if (::shizukuController.isInitialized) {
            shizukuController.setEnabled(enabled)
        }
        publish()
    }

    fun requestShizukuPermission() {
        if (::shizukuController.isInitialized) {
            shizukuController.requestPermission()
        }
    }

    fun openShizukuManager() {
        if (::shizukuController.isInitialized) {
            shizukuController.launchShizukuManager()
        }
    }

    fun refreshShizuku() {
        if (::shizukuController.isInitialized) {
            shizukuController.refresh()
        }
    }

    suspend fun pairFromForm() {
        val form = stateHolder.state.value.pairing
        val validation = stateHolder.validatePairing(form)
        if (validation != null) {
            stateHolder.setPairingError(validation)
            publish()
            return
        }
        stateHolder.setPairingInProgress(true)
        publish()
        val endpoint = PeerEndpoint(form.host.trim(), form.port.toInt())
        try {
            val response = orchestrator.pair(endpoint, form.pairingCode.trim(), form.useTls)
            persistSession(endpoint, form.useTls, response.deviceToken, response.peerDeviceId, response.peerDeviceName)
            stateHolder.markPaired(
                host = endpoint.host,
                peerName = response.peerDeviceName,
                status = orchestrator.status.value
            )
            startSyncService()
            if (prefs.getBoolean(KEY_SHIZUKU_AUTO_SYNC, false) && ::shizukuController.isInitialized) {
                shizukuController.setEnabled(true)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            stateHolder.setPairingError(mapPairingFailure(error))
            orchestrator.disconnect()
        } finally {
            stateHolder.setPairingInProgress(false)
            publish()
        }
    }

    fun applyQrPayload(raw: String): Boolean {
        val applied = try {
            val qr = qrParser.parse(raw)
            stateHolder.applyQr(
                PairingFormState(
                    host = qr.host,
                    port = qr.port.toString(),
                    pairingCode = qr.pairingCode,
                    qrPayload = raw,
                    useTls = stateHolder.state.value.pairing.useTls
                )
            )
            true
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            stateHolder.setPairingError(PairingError.INVALID_QR)
            false
        }
        publish()
        return applied
    }

    fun applyDeepLink(uri: String) {
        applyQrPayload(uri)
    }

    fun retryConnection() {
        if (!initialized) return
        startSyncService()
        scope.launch {
            orchestrator.connect()
            publish()
        }
    }

    suspend fun setSyncEnabled(enabled: Boolean) {
        stateHolder.setSyncEnabled(enabled)
        prefs.edit().putBoolean(KEY_SYNC_ENABLED, enabled).apply()
        orchestrator.setSyncEnabled(enabled)
        if (enabled) startSyncService() else {
            appContext.stopService(Intent(appContext, ClipboardSyncService::class.java))
        }
        publish()
    }

    suspend fun setPaused(paused: Boolean) {
        orchestrator.setPaused(paused)
        stateHolder.setPaused(paused)
        publish()
    }

    fun latestScreenFrameBytes(): ByteArray? = latestScreenFrame

    fun openScreenView() {
        if (!initialized) return
        if (orchestrator.status.value != ConnectionStatus.CONNECTED) {
            publish(feedback = RuntimeCopy.peerUnreachable(strings))
            return
        }
        if (!peerCapabilities.contains(Capabilities.SCREEN_VIEW)) {
            stateHolder.setScreenView(open = true, status = ScreenStatus.UNAVAILABLE, reason = "capability_missing")
            stateHolder.setScreenControlStatus(ScreenControlStatus.UNAVAILABLE, "capability_missing")
            publish()
            return
        }
        stateHolder.setScreenView(open = true, status = "connecting", reason = null)
        stateHolder.setScreenControlStatus(null, null)
        stateHolder.setScreenControlRequested(false)
        publish()
        scope.launch {
            runCatching { screenHandler.sendStart(ScreenStart()) }
        }
    }

    fun setScreenControlEnabled(enabled: Boolean) {
        if (!initialized || !::screenHandler.isInitialized) return
        if (!stateHolder.state.value.screenViewOpen) return
        screenControlLocalStop = !enabled
        stateHolder.setScreenControlRequested(enabled)
        if (!enabled) {
            stopScreenControlRetry()
        }
        publish()
        if (enabled) {
            screenControlRetryAttempt = 0
        }
        if (stateHolder.state.value.screenStatus != ScreenStatus.STREAMING) return
        if (!peerCapabilities.contains(Capabilities.SCREEN_CONTROL)) return
        scope.launch {
            runCatching { screenHandler.sendControl(enabled) }
        }
    }

    fun retryScreenControl() {
        if (!initialized || !::screenHandler.isInitialized) return
        val state = stateHolder.state.value
        if (!state.screenViewOpen || !state.screenControlRequested) return
        if (state.screenStatus != ScreenStatus.STREAMING) return
        if (!peerCapabilities.contains(Capabilities.SCREEN_CONTROL)) return
        stopScreenControlRetry()
        scope.launch {
            runCatching { screenHandler.sendControl(true) }
        }
        startScreenControlRetry()
    }

    fun sendScreenPointer(
        action: String,
        x: Double,
        y: Double,
        button: String = ScreenPointer.LEFT,
        clickCount: Int = 1,
        deltaX: Double? = null,
        deltaY: Double? = null
    ) {
        if (!initialized || !::screenHandler.isInitialized) return
        if (stateHolder.state.value.screenControlStatus != ScreenControlStatus.READY) return
        if (orchestrator.status.value != ConnectionStatus.CONNECTED) return
        scope.launch {
            runCatching {
                screenHandler.sendPointer(
                    ScreenPointer(
                        action = action,
                        x = x.coerceIn(0.0, 1.0),
                        y = y.coerceIn(0.0, 1.0),
                        button = button,
                        clickCount = clickCount.coerceIn(1, 3),
                        deltaX = deltaX,
                        deltaY = deltaY
                    )
                )
            }
        }
    }

    fun sendScreenKey(key: String? = null, text: String? = null, modifiers: List<String>? = null) {
        if (!initialized || !::screenHandler.isInitialized) return
        if (stateHolder.state.value.screenControlStatus != ScreenControlStatus.READY) return
        if (orchestrator.status.value != ConnectionStatus.CONNECTED) return
        if (key.isNullOrEmpty() && text.isNullOrEmpty()) return
        scope.launch {
            runCatching {
                screenHandler.sendKey(
                    ScreenKey(
                        action = ScreenKey.PRESS,
                        key = key,
                        text = text,
                        modifiers = modifiers
                    )
                )
            }
        }
    }

    fun closeScreenView() {
        stopScreenView(sendStop = true)
    }

    fun openTerminal() {
        if (!initialized) return
        if (orchestrator.status.value != ConnectionStatus.CONNECTED) {
            stateHolder.markTerminalDisconnected()
            publish()
            return
        }
        if (!peerCapabilities.contains(Capabilities.TERMINAL_SHELL)) {
            stateHolder.setTerminalStatus(TerminalStatus.UNAVAILABLE, "capability_missing")
            publish()
            return
        }
        if (stateHolder.state.value.terminalStatus == null) {
            stateHolder.setTerminalStatus(TerminalStatus.IDLE)
        }
        publish()
    }

    fun closeTerminal() {
        // Leaving the terminal screen keeps a running command alive.
    }

    fun setTerminalDraft(command: String) {
        stateHolder.setTerminalDraft(command)
        publish()
    }

    fun runTerminalCommand() {
        if (!initialized || !::terminalHandler.isInitialized) return
        if (orchestrator.status.value != ConnectionStatus.CONNECTED) {
            stateHolder.markTerminalDisconnected()
            publish(feedback = RuntimeCopy.peerUnreachable(strings))
            return
        }
        if (!peerCapabilities.contains(Capabilities.TERMINAL_SHELL)) {
            stateHolder.setTerminalStatus(TerminalStatus.UNAVAILABLE, "capability_missing")
            publish()
            return
        }
        val command = stateHolder.state.value.terminalCommandDraft.trim()
        if (command.isEmpty() || command.length > MAX_TERMINAL_COMMAND_CHARS || command.contains('\u0000')) {
            stateHolder.setTerminalStatus(TerminalStatus.ERROR, "invalid_command")
            publish()
            return
        }
        if (stateHolder.state.value.terminalStatus == TerminalStatus.RUNNING) {
            stateHolder.setTerminalStatus(TerminalStatus.UNAVAILABLE, "busy")
            publish()
            return
        }
        val commandId = java.util.UUID.randomUUID().toString()
        stateHolder.beginTerminalCommand(commandId, command)
        publish()
        scope.launch {
            val sent = runCatching { terminalHandler.sendRun(commandId, command) }.isSuccess
            if (!sent &&
                stateHolder.state.value.terminalCommandId == commandId &&
                stateHolder.state.value.terminalStatus == TerminalStatus.RUNNING
            ) {
                stateHolder.setTerminalStatus(TerminalStatus.ERROR, "send_failed")
                publish()
            }
        }
    }

    fun stopTerminalCommand() {
        if (!initialized || !::terminalHandler.isInitialized) return
        val commandId = stateHolder.state.value.terminalCommandId
        if (orchestrator.status.value == ConnectionStatus.CONNECTED) {
            scope.launch { runCatching { terminalHandler.sendStop(commandId) } }
        } else {
            stateHolder.markTerminalDisconnected()
            publish()
        }
    }

    fun recallTerminalHistory(older: Boolean) {
        stateHolder.recallTerminalHistory(older)
        publish()
    }

    fun recallTerminalHistoryEntry(command: String) {
        stateHolder.recallTerminalHistoryEntry(command)
        publish()
    }

    fun clearTerminalHistory() {
        stateHolder.clearTerminalHistory()
        publish()
    }

    fun clearTerminalOutput() {
        stateHolder.clearTerminalOutput()
        publish()
    }

    fun copyTerminalText(text: String) {
        if (!initialized || text.isBlank()) return
        AndroidClipboardWriter(appContext).write(ClipboardDigest.snapshot(text))
        // Android 13 and later show their own confirmation.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(appContext, strings.get(R.string.mac_terminal_copied), Toast.LENGTH_SHORT).show()
        }
    }

    private fun markTerminalDisconnected() {
        stateHolder.markTerminalDisconnected()
    }

    private fun stopScreenView(sendStop: Boolean) {
        if (!::screenHandler.isInitialized) return
        latestScreenFrame = null
        stopScreenControlRetry()
        screenControlLocalStop = false
        stateHolder.clearScreenView()
        publish()
        if (sendStop && transport.socket.sessionState == SocketSessionState.CONNECTED) {
            scope.launch {
                runCatching { screenHandler.sendControl(false) }
                runCatching { screenHandler.sendStop() }
            }
        }
    }

    private fun onSocketSessionState(socketState: SocketSessionState) {
        if (!initialized) return
        if (socketState == SocketSessionState.AUTH_REVOKED) {
            stopScreenView(sendStop = false)
            return
        }
        val state = stateHolder.state.value
        if (ScreenViewPolicy.shouldMarkReconnecting(
                screenViewOpen = state.screenViewOpen,
                socketState = socketState,
                screenStatus = state.screenStatus,
                screenReconnecting = state.screenReconnecting,
            )
        ) {
            latestScreenFrame = null
            stateHolder.setScreenReconnecting(true)
            stateHolder.setScreenStatus("connecting", null)
            stateHolder.setScreenControlStatus(ScreenControlStatus.STOPPED, "reconnecting")
            publish()
        }
    }

    private fun resumeScreenViewIfOpen() {
        val state = stateHolder.state.value
        if (!state.screenReconnecting) return
        if (!ScreenViewPolicy.shouldResumeAfterReconnect(
                screenViewOpen = state.screenViewOpen,
                socketConnected = transport.socket.sessionState == SocketSessionState.CONNECTED,
                syncEnabled = state.syncEnabled,
                paused = state.paused,
                peerSupportsScreenView = peerCapabilities.contains(Capabilities.SCREEN_VIEW),
                screenStatus = state.screenStatus,
                screenReconnecting = state.screenReconnecting,
            )
        ) {
            return
        }
        latestScreenFrame = null
        stateHolder.setScreenReconnecting(true)
        stateHolder.setScreenStatus("connecting", null)
        publish()
        scope.launch {
            runCatching { screenHandler.sendStart(ScreenStart()) }
        }
    }

    private fun maybeEnableScreenControl() {
        val state = stateHolder.state.value
        if (!state.screenControlRequested) return
        if (!peerCapabilities.contains(Capabilities.SCREEN_CONTROL)) return
        scope.launch {
            runCatching { screenHandler.sendControl(true) }
        }
    }

    private fun startScreenControlRetry() {
        if (screenControlRetryJob?.isActive == true) return
        if (screenControlRetryAttempt >= screenControlRetryDelaysMs.size) return
        screenControlRetryJob = scope.launch {
            while (isActive && screenControlRetryAttempt < screenControlRetryDelaysMs.size) {
                delay(screenControlRetryDelaysMs[screenControlRetryAttempt])
                val state = stateHolder.state.value
                if (!state.screenViewOpen ||
                    !state.screenControlRequested ||
                    state.screenControlStatus != ScreenControlStatus.PERMISSION_REQUIRED
                ) {
                    break
                }
                screenControlRetryAttempt += 1
                runCatching { screenHandler.sendControl(true) }
            }
        }
    }

    private fun stopScreenControlRetry() {
        screenControlRetryJob?.cancel()
        screenControlRetryJob = null
        screenControlRetryAttempt = 0
    }

    suspend fun unpair() {
        stopScreenView(sendStop = true)
        stopTerminalCommand()
        stateHolder.resetTerminalSession()
        cancelActiveTransfersForUnpair()
        orchestrator.unpair()
        peerCapabilities = emptySet()
        peerHelloSeen.value = false
        tokenStore.clear()
        prefs.edit()
            .remove(KEY_HOST)
            .remove(KEY_PORT)
            .remove(KEY_TLS)
            .remove(KEY_TOKEN)
            .remove(KEY_PEER_ID)
            .remove(KEY_PEER_NAME)
            .putBoolean(KEY_SHIZUKU_AUTO_SYNC, false)
            .apply()
        stateHolder.setShizukuAutoSync(false)
        stateHolder.markUnpaired()
        appContext.stopService(Intent(appContext, ClipboardSyncService::class.java))
        publish()
    }

    private suspend fun cancelActiveTransfersForUnpair() {
        mediaCancelled = true
        stateHolder.setMediaProgress(null, null)
        val cancels = RuntimeSessionCleanup.unpairLocalResources(
            engine = if (::fileDropEngine.isInitialized) fileDropEngine else null,
        ) {
            if (::shizukuController.isInitialized) {
                shizukuController.stop()
            }
        }
        if (::fileDropHandler.isInitialized) {
            cancels.forEach { cancel ->
                try {
                    fileDropHandler.sendCancel(cancel)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // Peer may already be unreachable; local state is still cleared.
                }
            }
        }
        if (::fileDropEngine.isInitialized) {
            deleteOutboundCache()
            stateHolder.setPendingFileDrop(null)
            stateHolder.setFileDropProgress(null)
            if (::appContext.isInitialized) {
                FileDropNotifier.clear(appContext)
            }
        }
    }

    fun setAutoSyncOnFocus(enabled: Boolean) {
        stateHolder.setAutoSyncOnFocus(enabled)
        prefs.edit().putBoolean(KEY_AUTO_SYNC, enabled).apply()
        publish()
    }

    fun syncSensitive(): Boolean = stateHolder.state.value.syncSensitive

    fun setSyncMedia(enabled: Boolean) {
        val previous = stateHolder.state.value.syncMedia
        stateHolder.setSyncMedia(enabled)
        if (::clipboardEngine.isInitialized) {
            clipboardEngine.syncMedia = enabled
        }
        prefs.edit().putBoolean(KEY_SYNC_MEDIA, enabled).apply()
        publish()
        val paired = initialized && orchestrator().session != null
        val syncEnabled = stateHolder.state.value.syncEnabled
        val paused = stateHolder.state.value.paused
        if (RuntimeSessionCleanup.shouldRenegotiateHello(paired, syncEnabled, paused, previous, enabled)) {
            val runtimeOrchestrator = orchestrator()
            scope.launch {
                try {
                    RuntimeSessionCleanup.renegotiateHello(runtimeOrchestrator)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // Reconnect failures surface through the existing status collector.
                }
            }
        }
    }

    fun setMaxImageBytes(value: Int) {
        stateHolder.setMaxImageBytes(value)
        val sanitized = stateHolder.state.value.maxImageBytes
        if (::clipboardEngine.isInitialized) {
            clipboardEngine.maxImageBytes = sanitized
        }
        if (::clipboardAccess.isInitialized) {
            clipboardAccess.maxImageBytes = sanitized
        }
        prefs.edit().putInt(KEY_MAX_IMAGE_BYTES, sanitized).apply()
        publish()
    }

    fun setMaxImageDimension(value: Int) {
        stateHolder.setMaxImageDimension(value)
        val sanitized = stateHolder.state.value.maxImageDimension
        if (::clipboardAccess.isInitialized) {
            clipboardAccess.maxImageDimension = sanitized
        }
        prefs.edit().putInt(KEY_MAX_IMAGE_DIMENSION, sanitized).apply()
        publish()
    }

    fun cancelMediaTransfer() {
        mediaCancelled = true
        stateHolder.setMediaProgress(null, null)
        publish(feedback = RuntimeCopy.mediaTransferCancelled(strings))
    }

    fun setSyncSensitive(enabled: Boolean) {
        stateHolder.setSyncSensitive(enabled)
        if (::clipboardEngine.isInitialized) {
            clipboardEngine.syncSensitive = enabled
        }
        prefs.edit().putBoolean(KEY_SYNC_SENSITIVE, enabled).apply()
        publish()
    }

    fun setNotificationMirroring(enabled: Boolean) {
        ensureInitialized(appContext)
        prefs.edit().putBoolean(KEY_NOTIFICATION_MIRRORING, enabled).apply()
        if (!enabled) {
            prefs.edit().putBoolean(KEY_NOTIFICATION_FULL_TEXT, false).apply()
            stateHolder.setNotificationFullText(false)
        }
        stateHolder.setNotificationMirroring(enabled)
        NotificationAccessSettings.setListenerEnabled(appContext, enabled)
        refreshNotificationAccess()
        if (enabled && !stateHolder.state.value.notificationAccessGranted) {
            NotificationAccessSettings.openAccessSettings(appContext)
        }
        publish()
    }

    fun setNotificationFullText(enabled: Boolean) {
        ensureInitialized(appContext)
        prefs.edit().putBoolean(KEY_NOTIFICATION_FULL_TEXT, enabled).apply()
        stateHolder.setNotificationFullText(enabled)
        publish()
    }

    fun openNotificationAccessSettings() {
        ensureInitialized(appContext)
        NotificationAccessSettings.openAccessSettings(appContext)
    }

    fun refreshNotificationAccess() {
        if (!initialized && !::appContext.isInitialized) return
        val granted = runCatching { NotificationAccessSettings.isAccessGranted(appContext) }.getOrDefault(false)
        stateHolder.setNotificationAccessGranted(granted)
        publish()
    }

    fun attachNotificationAccess(access: NotificationAccess) {
        notificationAccess.live = access
        refreshNotificationAccess()
    }

    fun detachNotificationAccess(access: NotificationAccess) {
        if (notificationAccess.live === access) {
            notificationAccess.live = null
        }
        refreshNotificationAccess()
    }

    fun onNotificationPosted(snapshot: NotificationSnapshot) {
        if (!initialized) return
        scope.launch { notificationEngine.onPosted(snapshot) }
    }

    fun onNotificationRemoved(key: String) {
        if (!initialized) return
        scope.launch { notificationEngine.onRemoved(key) }
    }

    fun copyRecent(item: SyncedClipboardItem) {
        AndroidClipboardWriter(appContext).write(
            ClipboardSnapshot(item.text, item.sha256, item.text.toByteArray().size)
        )
        coordinator.noteRemoteApply(ClipboardSnapshot(item.text, item.sha256, item.text.toByteArray().size))
    }

    fun copyHost(host: String): Boolean {
        if (!initialized) return false
        return HostClipboardCopy.copy(
            host = host,
            write = { snapshot -> AndroidClipboardWriter(appContext).write(snapshot) },
            coordinator = coordinator
        )
    }

    fun clearFileHistory() {
        if (::fileHistory.isInitialized) {
            fileHistory.clear()
            stateHolder.setFileHistory(emptyList())
            publish()
        }
    }

    fun openDownloadsFolder() {
        if (!::appContext.isInitialized) return
        if (!DownloadsFolder.open(appContext) && ::strings.isInitialized) {
            publish(feedback = RuntimeCopy.openDownloadsFailed(strings))
        }
    }

    private fun recordFileHistory(filename: String, kind: FileTransferHistoryEntry.Kind) {
        if (!::fileHistory.isInitialized) return
        fileHistory.record(filename, kind)
        stateHolder.setFileHistory(fileHistory.entries())
    }

    fun clearRecent() {
        stateHolder.clearRecent()
        publish()
    }

    fun sendFile(uri: Uri) {
        if (!initialized) return
        scope.launch(Dispatchers.IO) {
            val cached = MediaStoreDownloads.copyUriToCache(appContext, uri)
            if (cached == null) {
                scope.launch { publish(feedback = RuntimeCopy.fileUnreadable(strings)) }
                return@launch
            }
            sendCachedFile(cached, appContext.contentResolver.getType(uri))
        }
    }

    fun sendSharedFile(uri: Uri) {
        sendFile(uri)
    }

    suspend fun acceptIncomingFileDrop() {
        try {
            val accept = fileDropEngine.acceptPending()
            stateHolder.setPendingFileDrop(null)
            FileDropNotifier.clear(appContext)
            fileDropHandler.sendAccept(accept)
            publishFileDropProgress()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            publish(feedback = RuntimeCopy.fileAcceptFailed(strings))
        }
    }

    suspend fun declineIncomingFileDrop() {
        try {
            val filename = fileDropEngine.pendingIncoming?.sanitizedFilename
            val decline = fileDropEngine.decline()
            stateHolder.setPendingFileDrop(null)
            FileDropNotifier.clear(appContext)
            fileDropHandler.sendAccept(decline)
            if (filename != null) {
                recordFileHistory(filename, FileTransferHistoryEntry.Kind.DECLINED)
            }
            publish(feedback = RuntimeCopy.fileDeclined(strings))
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            publish(feedback = RuntimeCopy.fileDeclineFailed(strings))
        }
    }

    suspend fun cancelFileDrop() {
        val filename = fileDropEngine.outboundOffer?.filename
            ?: fileDropEngine.inboundProgress?.filename
            ?: fileDropEngine.pendingIncoming?.sanitizedFilename
        val cancel = fileDropEngine.cancelOutbound() ?: fileDropEngine.cancelInbound()
        if (cancel != null) {
            fileDropHandler.sendCancel(cancel)
            if (filename != null) {
                recordFileHistory(filename, FileTransferHistoryEntry.Kind.CANCELLED)
            }
        }
        deleteOutboundCache()
        stateHolder.setPendingFileDrop(null)
        stateHolder.setFileDropProgress(null)
        FileDropNotifier.clear(appContext)
        publish(feedback = RuntimeCopy.fileTransferCancelled(strings))
    }

    private suspend fun sendCachedFile(file: File, mimeType: String?) {
        try {
            if (orchestrator.session == null) {
                file.delete()
                scope.launch { publish(feedback = RuntimeCopy.pairBeforeSendingFile(strings)) }
                return
            }
            outboundCacheFile = file
            val offer = fileDropEngine.beginSend(file, mimeType)
            fileDropHandler.sendOffer(offer)
            scope.launch {
                publishFileDropProgress()
                publish(feedback = RuntimeCopy.fileOffered(strings, offer.filename))
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            deleteOutboundCache()
            scope.launch { publish(feedback = RuntimeCopy.fileTransferStartFailed(strings)) }
        }
    }

    private fun publishFileDropProgress() {
        val progress = fileDropEngine.inboundProgress ?: fileDropEngine.outboundProgress
        stateHolder.setFileDropProgress(
            progress?.let {
                FileDropProgressUi(it.filename, it.bytesTransferred, it.byteLength, it.direction)
            }
        )
        publish()
    }

    fun invokeQuickAction(action: String, url: String? = null) {
        if (!initialized) return
        scope.launch { invokeQuickActionNow(action, url) }
    }

    suspend fun invokeQuickActionNow(action: String, url: String? = null): String {
        if (!initialized) {
            return if (::strings.isInitialized) {
                QuickActionFeedback.disconnected(strings)
            } else {
                ""
            }
        }
        if (orchestrator.session == null) {
            val message = RuntimeCopy.pairBeforeQuickActions(strings)
            publish(feedback = message)
            return message
        }
        if (!stateHolder.state.value.syncEnabled || stateHolder.state.value.paused) {
            val message = QuickActionFeedback.disconnected(strings)
            publish(feedback = message)
            return message
        }
        publish(feedback = QuickActionFeedback.sending(strings, action))
        if (orchestrator.status.value != ConnectionStatus.CONNECTED) {
            orchestrator.connect()
        }
        val outcome = quickActionClient.invoke(action, url)
        val message = when (outcome) {
            is QuickActionOutcome.Completed -> QuickActionFeedback.fromResult(strings, outcome.result)
            is QuickActionOutcome.LocalReject -> QuickActionFeedback.localReject(strings, outcome.action, outcome.reason)
            QuickActionOutcome.Disconnected -> QuickActionFeedback.disconnected(strings)
            QuickActionOutcome.TimedOut -> RuntimeCopy.quickActionTimedOut(strings)
        }
        publish(feedback = message)
        return message
    }

    private fun deleteOutboundCache() {
        outboundCacheFile?.delete()
        outboundCacheFile = null
    }

    private fun recordInboundRecent(update: ClipboardUpdate) {
        stateHolder.addRecent(
            SyncedClipboardItem(
                text = update.text,
                sha256 = update.sha256,
                direction = "in"
            )
        )
        publish()
    }

    fun onServiceTimeout() {
        scope.launch {
            orchestrator.disconnect()
            publish(feedback = RuntimeCopy.serviceTimedOut(strings))
        }
    }

    fun notificationStatusText(): String {
        if (!::strings.isInitialized) return ""
        return RuntimeCopy.notificationStatusText(strings, stateHolder.state.value)
    }

    private fun localCapabilities(): List<String> =
        RuntimeSessionCleanup.localCapabilities(stateHolder.state.value.syncMedia)

    private fun peerSupportsImage(): Boolean =
        stateHolder.state.value.syncMedia &&
            ClipboardCapabilities.imageEnabled(localCapabilities(), peerCapabilities.toList())

    private fun peerSupportsHtml(): Boolean =
        stateHolder.state.value.syncMedia &&
            ClipboardCapabilities.htmlEnabled(localCapabilities(), peerCapabilities.toList())

    private fun localHello(): DeviceHello = DeviceHello(
        deviceId = localDeviceId,
        deviceName = "Android",
        platform = "android",
        appVersion = BuildConfig.VERSION_NAME.removeSuffix("-debug"),
        capabilities = RuntimeSessionCleanup.localCapabilities(stateHolder.state.value.syncMedia)
    )

    /** Why nothing can be sent right now, or null when it can. */
    private fun outboundBlocker(): String? = when {
        orchestrator.session == null -> RuntimeCopy.pairBeforePush(strings)
        !stateHolder.state.value.syncEnabled -> RuntimeCopy.syncOff(strings)
        stateHolder.state.value.paused -> RuntimeCopy.syncPaused(strings)
        else -> null
    }

    /** Sends text and returns what happened, in words for the user. */
    private suspend fun send(decision: PushDecision.Send, sensitive: Boolean, quiet: Boolean = false): String {
        val blocked = outboundBlocker()
        if (blocked != null) {
            if (!quiet) publish(feedback = blocked)
            return blocked
        }
        val outbound = stampOutbound(decision, sensitive)
        val html = if (peerSupportsHtml()) outbound?.update?.html else null
        val rtf = if (peerSupportsHtml()) outbound?.update?.rtf else null
        val sent = orchestrator.push(
            snapshot = decision.snapshot,
            reason = decision.reason,
            timestamp = outbound?.stamp?.timestamp,
            sensitive = outbound?.update?.sensitive,
            originApp = outbound?.update?.originApp,
            html = html,
            rtf = rtf,
        )
        if (sent) {
            stateHolder.addRecent(
                SyncedClipboardItem(
                    text = decision.snapshot.text,
                    sha256 = decision.snapshot.sha256,
                    direction = "out"
                )
            )
        }
        val message = if (sent) RuntimeCopy.clipboardPushed(strings) else RuntimeCopy.peerUnreachable(strings)
        if (!quiet) publish(feedback = message) else if (sent) publish()
        return message
    }

    /**
     * Mint or reuse the engine LWW stamp so the wire timestamp matches
     * [ClipboardEngine.lastOutbound] / [ClipboardEngine.currentStamp].
     */
    private fun stampOutbound(decision: PushDecision.Send, sensitive: Boolean): ClipboardOutbound? {
        val existing = clipboardEngine.lastOutbound
        if (existing != null &&
            existing.update.sha256 == decision.snapshot.sha256 &&
            clipboardEngine.currentStamp?.timestamp == existing.stamp.timestamp
        ) {
            return existing
        }
        clipboardEngine.tryAcceptCapturedText(
            text = decision.snapshot.text,
            reason = decision.reason,
            sensitive = sensitive,
        )
        return clipboardEngine.lastOutbound?.takeIf { it.update.sha256 == decision.snapshot.sha256 }
    }

    private fun restoreSession() {
        val syncEnabled = prefs.getBoolean(KEY_SYNC_ENABLED, true)
        val autoSync = prefs.getBoolean(KEY_AUTO_SYNC, true)
        val syncSensitive = prefs.getBoolean(KEY_SYNC_SENSITIVE, false)
        val syncMedia = prefs.getBoolean(KEY_SYNC_MEDIA, true)
        val maxImageBytes = prefs.getInt(KEY_MAX_IMAGE_BYTES, 8_388_608)
        val maxImageDimension = prefs.getInt(KEY_MAX_IMAGE_DIMENSION, 4096)
        val shizukuAutoSync = prefs.getBoolean(KEY_SHIZUKU_AUTO_SYNC, false)
        val notificationMirroring = prefs.getBoolean(KEY_NOTIFICATION_MIRRORING, false)
        val notificationFullText = prefs.getBoolean(KEY_NOTIFICATION_FULL_TEXT, false)
        stateHolder.setSyncEnabled(syncEnabled)
        stateHolder.setAutoSyncOnFocus(autoSync)
        stateHolder.setSyncSensitive(syncSensitive)
        stateHolder.setSyncMedia(syncMedia)
        stateHolder.setMaxImageBytes(maxImageBytes)
        stateHolder.setMaxImageDimension(maxImageDimension)
        stateHolder.setShizukuAutoSync(shizukuAutoSync)
        stateHolder.setNotificationMirroring(notificationMirroring)
        stateHolder.setNotificationFullText(notificationFullText)
        if (::clipboardEngine.isInitialized) {
            clipboardEngine.syncSensitive = syncSensitive
        }

        val host = prefs.getString(KEY_HOST, null) ?: return
        val token = tokenStore.load()?.raw ?: return
        val port = prefs.getInt(KEY_PORT, DEFAULT_PORT)
        val tls = prefs.getBoolean(KEY_TLS, false)
        val peerId = prefs.getString(KEY_PEER_ID, "") ?: ""
        val peerName = prefs.getString(KEY_PEER_NAME, host) ?: host
        peerCapabilities = DeviceHello.V1_CAPABILITIES.toSet()
        peerHelloSeen.value = false
        orchestrator.restore(
            PairedSession(
                endpoint = PeerEndpoint(host, port),
                token = DeviceToken(token),
                peerDeviceId = peerId,
                peerDeviceName = peerName,
                useTls = tls
            )
        )
        stateHolder.restore(
            host = host,
            peerName = peerName,
            syncEnabled = syncEnabled,
            autoSyncOnFocus = autoSync,
            connection = orchestrator.status.value
        )
        scope.launch { orchestrator.setSyncEnabled(syncEnabled) }
    }

    private fun persistSession(
        endpoint: PeerEndpoint,
        useTls: Boolean,
        token: String,
        peerId: String,
        peerName: String
    ) {
        tokenStore.save(DeviceToken(token))
        prefs.edit()
            .putString(KEY_HOST, endpoint.host)
            .putInt(KEY_PORT, endpoint.port)
            .putBoolean(KEY_TLS, useTls)
            .remove(KEY_TOKEN)
            .putString(KEY_PEER_ID, peerId)
            .putString(KEY_PEER_NAME, peerName)
            .apply()
    }

    private fun publish() {
        publishInternal(feedback = stateHolder.state.value.feedback, bumpNonce = false)
    }

    private fun publish(feedback: String?) {
        publishInternal(feedback = feedback, bumpNonce = !feedback.isNullOrBlank())
    }

    fun clearFeedback() {
        stateHolder.clearFeedback()
        _uiState.value = stateHolder.state.value
    }

    private fun publishInternal(feedback: String?, bumpNonce: Boolean) {
        val current = stateHolder.state.value
        val paired = orchestrator.session
        val nonce = if (bumpNonce) current.feedbackNonce + 1 else current.feedbackNonce
        stateHolder.replace(
            current.copy(
                connection = orchestrator.status.value,
                pairedHost = paired?.endpoint?.host ?: current.pairedHost,
                peerName = paired?.peerDeviceName ?: current.peerName,
                paused = orchestrator.paused,
                syncEnabled = current.syncEnabled,
                tailscaleHint = tailscaleHint(orchestrator.status.value),
                feedback = feedback,
                feedbackNonce = nonce
            )
        )
        _uiState.value = stateHolder.state.value
    }

    private fun tailscaleHint(status: ConnectionStatus): String {
        val link = runCatching { TailscaleInterfaces.detectLocal() }.getOrNull()
        val tailscaleUp = link?.active == true
        return TailscaleHint.message(strings, tailscaleUp, status)
    }

    private fun skipMessage(reason: SkipReason): String? = RuntimeCopy.skipMessage(strings, reason)

    private fun mapPairingFailure(error: Exception): PairingError =
        PairingErrorMapper.map(error)

    private const val PREFS = "macroid.session"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_HOST = "host"
    private const val KEY_PORT = "port"
    private const val KEY_TLS = "tls"
    private const val KEY_TOKEN = "token"
    private const val KEY_PEER_ID = "peer_id"
    private const val KEY_PEER_NAME = "peer_name"
    private const val KEY_SYNC_ENABLED = "sync_enabled"
    private const val KEY_AUTO_SYNC = "auto_sync_on_focus"
    private const val KEY_SYNC_SENSITIVE = "sync_sensitive"
    private const val KEY_SHIZUKU_AUTO_SYNC = "shizuku_auto_sync"
    private const val KEY_SYNC_MEDIA = "sync_media"
    private const val KEY_MAX_IMAGE_BYTES = "max_image_bytes"
    private const val KEY_MAX_IMAGE_DIMENSION = "max_image_dimension"
    private const val KEY_NOTIFICATION_MIRRORING = "notification_mirroring"
    private const val KEY_NOTIFICATION_FULL_TEXT = "notification_full_text"

    /** Sends an image and returns what happened, in words for the user. */
    private suspend fun sendImage(image: PreparedClipboardImage, quiet: Boolean): String {
        imageInFlight = image.sha256
        var sent = false
        val message = try {
            val problem = outboundBlocker() ?: imageBlocker()
            if (problem == null) sent = uploadImage(image)
            when {
                problem != null -> problem
                sent -> RuntimeCopy.clipboardImagePushed(strings)
                mediaCancelled -> RuntimeCopy.mediaTransferCancelled(strings)
                else -> RuntimeCopy.peerUnreachable(strings)
            }
        } finally {
            imageInFlight = null
            stateHolder.setMediaProgress(null, null)
        }
        if (sent) {
            stateHolder.addRecent(
                SyncedClipboardItem(
                    text = RuntimeCopy.clipboardImageRecent(strings, image.mimeType, image.width, image.height),
                    sha256 = image.sha256,
                    direction = "out"
                )
            )
        } else if (!mediaCancelled) {
            clipboardEngine.forgetUnsentImage(image.sha256)
        }
        if (!quiet) publish(feedback = message) else publish()
        return message
    }

    /**
     * Connects first when needed: right after a start the Mac has not said yet that it takes images,
     * and guessing no would drop the image.
     */
    private suspend fun imageBlocker(): String? {
        if (!stateHolder.state.value.syncMedia) return RuntimeCopy.imageSyncOff(strings)
        if (peerSupportsImage()) return null
        if (orchestrator.status.value != ConnectionStatus.CONNECTED) orchestrator.connect()
        if (orchestrator.status.value != ConnectionStatus.CONNECTED) return RuntimeCopy.peerUnreachable(strings)
        withTimeoutOrNull(PEER_HELLO_TIMEOUT_MS) { peerHelloSeen.first { it } }
        return if (peerSupportsImage()) null else RuntimeCopy.peerMissingImageCapability(strings)
    }

    private suspend fun uploadImage(image: PreparedClipboardImage): Boolean {
        mediaCancelled = false
        stateHolder.setMediaProgress(0f, RuntimeCopy.sendingImage(strings))
        publish()
        return orchestrator.pushImage(
            image = image,
            cancelled = { mediaCancelled },
            onProgress = { progress ->
                stateHolder.setMediaProgress(progress.toFloat(), RuntimeCopy.sendingImage(strings))
                publish()
            },
        )
    }

    private const val PEER_HELLO_TIMEOUT_MS = 5_000L
}

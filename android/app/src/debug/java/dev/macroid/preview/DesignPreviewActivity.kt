package dev.macroid.preview

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.macroid.filedrop.FileTransferHistoryEntry
import dev.macroid.filedrop.FileTransferHistoryEntry.Kind
import dev.macroid.protocol.ScreenControlStatus
import dev.macroid.protocol.ScreenStatus
import dev.macroid.service.ConnectionStatus
import dev.macroid.shizuku.ShizukuAutoSyncStatus
import dev.macroid.ui.FileDropProgressUi
import dev.macroid.ui.IncomingFileDropUi
import dev.macroid.ui.MacroidStateHolder
import dev.macroid.ui.MacroidUiState
import dev.macroid.ui.PairingFormState
import dev.macroid.ui.SyncedClipboardItem
import dev.macroid.ui.screens.ActivityTab
import dev.macroid.ui.screens.PairingScreen
import dev.macroid.ui.screens.ScreenScreen
import dev.macroid.ui.screens.SettingsScreen
import dev.macroid.ui.screens.StatusScreen
import dev.macroid.ui.screens.TerminalScreen
import dev.macroid.ui.theme.MacroidTheme
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Renders any screen with fake data for design review, the Android counterpart
 * of DesignSnapshotTests on the Mac. Debug builds only; never touches the
 * runtime. Open `macroid-preview://<scene>` with one of the names in [Scene].
 */
class DesignPreviewActivity : ComponentActivity() {
    private var scene by mutableStateOf("home")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scene = intent.sceneName()
        enableEdgeToEdge()
        setContent {
            MacroidTheme {
                key(scene) { Scene(scene) }
            }
        }
        allowCapture()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        scene = intent.sceneName()
        allowCapture()
    }

    private fun Intent?.sceneName(): String = this?.data?.host ?: "home"

    /** Terminal and screen view block screenshots; the data here is fake. */
    private fun allowCapture() {
        window.decorView.postDelayed(
            { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) },
            600
        )
    }
}

private val paired = MacroidUiState(
    connection = ConnectionStatus.CONNECTED,
    pairedHost = "my-mac.tailnet.ts.net",
    peerName = "Studio MacBook Pro",
    recentItems = listOf(
        clip("https://example.com/release-notes", "in"),
        clip("Meeting moved to 15:30, same room", "out"),
        clip("ssh build@100.64.0.10", "in")
    ),
    fileHistory = listOf(
        file("design-notes.md", Kind.DELIVERED, 2),
        file("IMG_2041.jpg", Kind.RECEIVED, 15),
        file("invoice-march.pdf", Kind.DECLINED, 90)
    )
)

private fun clip(text: String, direction: String) = SyncedClipboardItem(text, text, direction)

private fun file(name: String, kind: Kind, minutesAgo: Int) =
    FileTransferHistoryEntry(name, kind, System.currentTimeMillis() - minutesAgo * 60_000L)

@Composable
private fun Scene(name: String) {
    when (name) {
        "files" -> Home(paired, ActivityTab.FILES)
        "transfer" -> Home(
            paired.copy(
                pendingFileDrop = IncomingFileDropUi("quarterly-report.pdf", 2_400_000, "Studio MacBook Pro"),
                fileDropProgress = FileDropProgressUi("holiday-video.mov", 31_000_000, 48_000_000, "out"),
                lastReceivedFile = "IMG_2041.jpg"
            )
        )
        "offline" -> Home(
            paired.copy(
                connection = ConnectionStatus.UNREACHABLE,
                tailscaleHint = "Tailscale is up, but MagicDNS did not resolve or the Mac did not answer. " +
                    "Confirm Macroid is running on the Mac."
            )
        )
        "unpaired" -> Home(MacroidUiState())
        "settings" -> Settings(paired)
        "settings-setup" -> Settings(
            paired.copy(
                syncMedia = false,
                notificationMirroring = true,
                shizukuAutoSync = true,
                shizukuStatus = ShizukuAutoSyncStatus.PERMISSION_REQUIRED
            )
        )
        "pairing" -> Pairing()
        "terminal" -> Terminal()
        "screen" -> Screen(
            paired.copy(screenStatus = ScreenStatus.STREAMING, screenFrameWidth = 1600, screenFrameHeight = 1000),
            frame = true
        )
        "control" -> Screen(
            paired.copy(
                screenStatus = ScreenStatus.STREAMING,
                screenFrameWidth = 1600,
                screenFrameHeight = 1000,
                screenControlRequested = true,
                screenControlStatus = ScreenControlStatus.READY
            ),
            frame = true
        )
        "screen-waiting" -> Screen(
            paired.copy(screenStatus = ScreenStatus.PERMISSION_REQUIRED),
            frame = false
        )
        else -> Home(paired)
    }
}

@Composable
private fun Home(initial: MacroidUiState, tab: ActivityTab = ActivityTab.CLIPBOARD) {
    var state by remember { mutableStateOf(initial) }
    StatusScreen(
        state = state,
        onPair = {},
        onSettings = {},
        onPushClipboard = {},
        onSyncEnabledChange = { state = state.copy(syncEnabled = it) },
        onCopyRecent = {},
        onClearRecent = { state = state.copy(recentItems = emptyList()) },
        onClearFileHistory = { state = state.copy(fileHistory = emptyList()) },
        onQuickAction = {},
        onOpenUrl = {},
        initialTab = tab
    )
}

@Composable
private fun Settings(initial: MacroidUiState) {
    var state by remember { mutableStateOf(initial) }
    SettingsScreen(
        state = state,
        onBack = {},
        onAutoSyncChange = { state = state.copy(autoSyncOnFocus = it) },
        onSyncSensitiveChange = { state = state.copy(syncSensitive = it) },
        onSyncMediaChange = { state = state.copy(syncMedia = it) },
        onMaxImageBytesChange = { state = state.copy(maxImageBytes = it) },
        onMaxImageDimensionChange = { state = state.copy(maxImageDimension = it) },
        onShizukuAutoSyncChange = { state = state.copy(shizukuAutoSync = it) },
        onRequestShizukuPermission = {},
        onOpenShizuku = {},
        onNotificationMirroringChange = { state = state.copy(notificationMirroring = it) },
        onNotificationFullTextChange = { state = state.copy(notificationFullText = it) },
        onOpenNotificationAccess = {},
        onPairAnother = {},
        onUnpair = {}
    )
}

@Composable
private fun Pairing() {
    var form by remember { mutableStateOf(PairingFormState()) }
    PairingScreen(
        state = MacroidUiState(pairing = form),
        onBack = {},
        onHostChange = { form = form.copy(host = it) },
        onPortChange = { form = form.copy(port = it) },
        onCodeChange = { form = form.copy(pairingCode = it.filter(Char::isDigit).take(6)) },
        onTlsChange = { form = form.copy(useTls = it) },
        onQrPayloadChange = { form = form.copy(qrPayload = it) },
        onFillFromPaste = {},
        onScannedPayload = {},
        onSubmit = {}
    )
}

/** Commands really run through the state holder. `stream` prints slowly and `fail` fails. */
@Composable
private fun Terminal() {
    val holder = remember {
        MacroidStateHolder(paired).apply {
            fun ran(id: String, command: String, output: String) {
                beginTerminalCommand(id, command)
                appendTerminalOutput(output)
                setTerminalStatus("finished", exitCode = 0, cwd = "/Users/alice/projects/macroid")
            }
            ran("1", "ls", "CONTRIBUTING.md\nREADME.md\nandroid\ndocs\nmacos\nprotocol\n")
            ran(
                "2",
                "git log --oneline -3",
                "18f627e style: carry the theme to transfers\n" +
                    "6738437 revert: drop the device hero card\n" +
                    "4c62326 style: fit the popup with action tiles\n"
            )
            setTerminalDraft("git status")
        }
    }
    val scope = rememberCoroutineScope()
    val state by holder.state.collectAsState()
    TerminalScreen(
        state = state,
        onBack = {},
        onCommandChange = holder::setTerminalDraft,
        onRun = {
            val command = state.terminalCommandDraft.trim()
            holder.beginTerminalCommand(command, command)
            scope.launch {
                repeat(if (command == "stream") 60 else 3) { line ->
                    delay(if (command == "stream") 150 else 30)
                    if (holder.state.value.terminalStatus != "running") return@launch
                    holder.appendTerminalOutput("line ${line + 1} of $command, long enough to need a second row on a phone\n")
                }
                if (command == "fail") {
                    holder.appendTerminalOutput("\u001B[31mfail: something went wrong\u001B[0m\n", stderr = true)
                    holder.setTerminalStatus("failed", exitCode = 2)
                } else {
                    holder.setTerminalStatus("finished", exitCode = 0)
                }
            }
        },
        onStop = { holder.setTerminalStatus("stopped") },
        onHistoryOlder = { holder.recallTerminalHistory(older = true) },
        onHistoryNewer = { holder.recallTerminalHistory(older = false) },
        onHistorySelect = holder::recallTerminalHistoryEntry,
        onHistoryClear = holder::clearTerminalHistory,
        onClearOutput = holder::clearTerminalOutput
    )
}

@Composable
private fun Screen(initial: MacroidUiState, frame: Boolean) {
    var state by remember { mutableStateOf(initial) }
    ScreenScreen(
        state = state,
        frameBytes = remember { if (frame) fakeDesktop() else null },
        onBack = {},
        // Nothing receives these in a preview, so log them to check gestures by hand.
        onPointer = { action, x, y, button, clicks, dx, dy ->
            Log.d("MacroidPreview", "pointer $action %.3f %.3f $button x$clicks $dx $dy".format(x, y))
        },
        onKey = { key, text, modifiers -> Log.d("MacroidPreview", "key $key text=$text $modifiers") },
        onControlEnabledChange = {
            state = state.copy(
                screenControlRequested = it,
                screenControlStatus = if (it) ScreenControlStatus.READY else ScreenControlStatus.STOPPED
            )
        }
    )
}

/** A made-up desktop: a menu bar, one notes window and a dock. */
private fun fakeDesktop(): ByteArray {
    val bitmap = Bitmap.createBitmap(1600, 1000, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun box(left: Float, top: Float, right: Float, bottom: Float, radius: Float, color: Long) {
        paint.color = color.toInt()
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
    }
    fun text(value: String, x: Float, y: Float, size: Float, color: Long, bold: Boolean = false) {
        paint.color = color.toInt()
        paint.textSize = size
        paint.isFakeBoldText = bold
        canvas.drawText(value, x, y, paint)
    }
    paint.shader = LinearGradient(
        0f, 0f, 1600f, 1000f, 0xFF2B3440.toInt(), 0xFF8E8078.toInt(), Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, 1600f, 1000f, paint)
    paint.shader = null

    box(0f, 0f, 1600f, 34f, 0f, 0x99101214)
    listOf("Notes" to 28f, "File" to 104f, "Edit" to 160f, "Format" to 218f, "View" to 304f, "Window" to 368f)
        .forEach { (label, x) -> text(label, x, 24f, 19f, 0xFFF2F2F2, bold = label == "Notes") }
    text("Thu 9:41", 1500f, 24f, 19f, 0xFFF2F2F2)

    box(250f, 110f, 1350f, 830f, 20f, 0xFFFBFBFB)
    box(250f, 110f, 560f, 830f, 20f, 0xFFEDEDEE)
    listOf(0xFFFF5F57, 0xFFFEBC2E, 0xFF28C840).forEachIndexed { index, color ->
        paint.color = color.toInt()
        canvas.drawCircle(284f + index * 26f, 144f, 8f, paint)
    }
    box(264f, 184f, 546f, 252f, 12f, 0xFFDADADC)
    listOf("Release checklist", "Reading list", "Workshop ideas", "Packing").forEachIndexed { index, note ->
        text(note, 284f, 214f + index * 76f, 21f, 0xFF1D1D1F, bold = true)
        text("Updated today", 284f, 240f + index * 76f, 17f, 0xFF7A7A7E)
    }
    text("Release checklist", 610f, 214f, 38f, 0xFF1D1D1F, bold = true)
    listOf(
        "Check pairing on a fresh install",
        "Send a file each way",
        "Copy text, a link and a screenshot",
        "Try the terminal over cellular",
        "Update the screenshots"
    ).forEachIndexed { index, line ->
        val y = 284f + index * 52f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f
        paint.color = 0xFF8E8E93.toInt()
        canvas.drawCircle(624f, y - 8f, 11f, paint)
        paint.style = Paint.Style.FILL
        if (index < 3) canvas.drawCircle(624f, y - 8f, 6f, paint)
        text(line, 652f, y, 25f, 0xFF2C2C2E)
    }

    box(500f, 900f, 1100f, 984f, 24f, 0x66F2F2F2)
    listOf(0xFF4B8DF8, 0xFFF2F2F2, 0xFF3DD68C, 0xFFF5A524, 0xFF171717, 0xFFE5695E, 0xFF8E8E93)
        .forEachIndexed { index, color ->
            box(520f + index * 82f, 914f, 576f + index * 82f, 970f, 14f, color)
        }
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

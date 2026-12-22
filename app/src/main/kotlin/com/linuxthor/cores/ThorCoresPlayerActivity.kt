package com.linuxthor.cores

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.ShaderConfig
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.launch

/**
 * Companion LibretroDroid player packaged with independently updatable arm64-v8a cores.
 * Launched by LinuxThor via com.linuxthor.cores.ACTION_PLAY with a granted content:// ROM URI.
 */
class ThorCoresPlayerActivity : ComponentActivity() {

    private var retroView: GLRetroView? = null
    private var gameTitle by mutableStateOf("")
    private var menuVisible by mutableStateOf(false)
    private var fastForward by mutableStateOf(false)
    private var swapAbxy by mutableStateOf(true)
    private var errorMessage by mutableStateOf<String?>(null)

    private var l2AnalogDown = false
    private var r2AnalogDown = false
    private var analogToDpad = true

    private lateinit var sramFile: File
    private lateinit var stateFile: File
    private var extractedTempRom: File? = null
    private var receiverRegistered = false

    // Receives Now Playing bottom-screen actions (Quick Save, Quick Load, Menu, Close) from LinuxThor
    private val commandReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_PLAYER_COMMAND) return
            when (intent.getStringExtra(EXTRA_COMMAND)) {
                CMD_MENU -> if (errorMessage == null) menuVisible = !menuVisible
                CMD_QUICK_SAVE -> if (errorMessage == null) saveQuickState()
                CMD_QUICK_LOAD -> if (errorMessage == null) loadQuickState()
                CMD_CLOSE -> exitGame()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullScreen()

        val romPath = intent.getStringExtra(EXTRA_ROM_PATH).orEmpty()
        val romUri = intent.data
        val romFileName = intent.getStringExtra(EXTRA_ROM_NAME).orEmpty()
            .ifBlank { File(romPath).name.ifBlank { "game.rom" } }
        val coreFileName = intent.getStringExtra(EXTRA_CORE_NAME).orEmpty()
        val gameId = intent.getStringExtra(EXTRA_GAME_ID).orEmpty().ifBlank { "default" }
        gameTitle = intent.getStringExtra(EXTRA_GAME_TITLE).orEmpty().ifBlank { "Thor Engine" }
        swapAbxy = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getBoolean(KEY_SWAP_ABXY, true)

        val savesDir = File(filesDir, "thor_saves").apply { mkdirs() }
        val systemDir = File(filesDir, "thor_system").apply { mkdirs() }
        val safeKey = gameId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        sramFile = File(savesDir, "$safeKey.srm")
        stateFile = File(savesDir, "$safeKey.state")

        val coreFile = resolveSafeCoreFile(coreFileName)
        val isArcadeCore = coreFileName.contains("mame") || coreFileName.contains("fbneo")
        analogToDpad = !coreFileName.contains("mupen64")

        val sourceFile = resolveAccessibleSourceFile(romPath, romUri, romFileName, safeKey)
        val playableRom = sourceFile?.let { resolvePlayableRom(it, extractZip = !isArcadeCore) }

        if (coreFile == null || !coreFile.exists()) {
            errorMessage = "Missing or invalid core in LinuxThor Cores pack: $coreFileName"
        } else if (playableRom == null || !playableRom.exists()) {
            errorMessage = "Could not open ROM file."
        } else {
            val viewData = GLRetroViewData(this).apply {
                coreFilePath = coreFile.absolutePath
                gameFilePath = playableRom.absolutePath
                systemDirectory = systemDir.absolutePath
                savesDirectory = savesDir.absolutePath
                shader = ShaderConfig.Default
                preferLowLatencyAudio = true
                rumbleEventsEnabled = false
                if (sramFile.exists() && sramFile.length() > 0L) {
                    saveRAMState = runCatching { sramFile.readBytes() }.getOrNull()
                }
            }
            val view = GLRetroView(this, viewData)
            retroView = view
            lifecycle.addObserver(view)

            lifecycleScope.launch {
                view.getGLRetroErrors().collect { code ->
                    errorMessage = "Engine error ($code) while loading $gameTitle"
                }
            }
        }

        registerCommandReceiver()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (errorMessage != null) {
                    finish()
                } else {
                    menuVisible = !menuVisible
                }
            }
        })

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CorePackPlayerScreen(
                    retroView = retroView,
                    title = gameTitle,
                    menuVisible = menuVisible,
                    fastForward = fastForward,
                    swapAbxy = swapAbxy,
                    hasQuickState = stateFile.exists(),
                    errorMessage = errorMessage,
                    onResume = { menuVisible = false },
                    onQuickSave = { saveQuickState() },
                    onQuickLoad = { loadQuickState() },
                    onToggleFastForward = { toggleFastForward() },
                    onToggleAbxyLayout = { toggleAbxyLayout() },
                    onExit = { exitGame() }
                )
            }
        }
    }

    override fun onPause() {
        persistSram()
        super.onPause()
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            runCatching { unregisterReceiver(commandReceiver) }
            receiverRegistered = false
        }
        extractedTempRom?.delete()
        super.onDestroy()
    }

    private fun registerCommandReceiver() {
        runCatching {
            ContextCompat.registerReceiver(
                this,
                commandReceiver,
                IntentFilter(ACTION_PLAYER_COMMAND),
                ContextCompat.RECEIVER_EXPORTED
            )
            receiverRegistered = true
        }
    }

    /**
     * Strictly validates that [coreFileName] is a plain libretro core filename located inside
     * this APK's own nativeLibraryDir (blocking path traversal from external intents).
     */
    private fun resolveSafeCoreFile(coreFileName: String): File? {
        if (!SAFE_CORE_NAME_REGEX.matches(coreFileName)) return null
        val nativeDir = runCatching { File(applicationInfo.nativeLibraryDir).canonicalFile }.getOrNull()
            ?: return null
        val candidate = runCatching { File(nativeDir, coreFileName).canonicalFile }.getOrNull()
            ?: return null
        return candidate.takeIf { it.parentFile == nativeDir && it.isFile }
    }

    /**
     * Reads directly from disk if readable; otherwise copies the granted content:// URI
     * from LinuxThor's FileProvider into private cache so zero extra storage permissions are needed.
     */
    private fun resolveAccessibleSourceFile(
        romPath: String,
        romUri: Uri?,
        romFileName: String,
        safeKey: String
    ): File? {
        if (romPath.isNotBlank()) {
            val direct = File(romPath)
            if (direct.exists() && direct.isFile && direct.canRead()) {
                return direct
            }
        }
        if (romUri == null) return null
        return runCatching {
            val romCache = File(cacheDir, "rom_stream_cache").apply { mkdirs() }
            // Keep cache bounded by clearing older streamed ROMs before caching a new one
            romCache.listFiles()?.forEach { old ->
                if (old.isFile && !old.name.startsWith("${safeKey}_")) old.delete()
            }
            val cleanName = File(romFileName).name.replace(Regex("[^a-zA-Z0-9._\\- ()\\[\\]]"), "_")
            val cached = File(romCache, "${safeKey}_$cleanName")
            contentResolver.openInputStream(romUri)?.use { input ->
                cached.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            if (cached.exists() && cached.length() > 0L) cached else null
        }.getOrNull()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_MENU) {
            return super.dispatchKeyEvent(event)
        }
        if (menuVisible || errorMessage != null) {
            return super.dispatchKeyEvent(event)
        }
        val view = retroView ?: return super.dispatchKeyEvent(event)
        if (isRetroButton(code)) {
            if (event.repeatCount == 0 &&
                (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP)
            ) {
                view.sendKeyEvent(event.action, mapFaceButton(code), 0)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (menuVisible || errorMessage != null) {
            return super.dispatchGenericMotionEvent(event)
        }
        val view = retroView ?: return super.dispatchGenericMotionEvent(event)
        if ((event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK &&
            event.action == MotionEvent.ACTION_MOVE
        ) {
            val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            val lx = event.getAxisValue(MotionEvent.AXIS_X)
            val ly = event.getAxisValue(MotionEvent.AXIS_Y)

            val dpadX = if (abs(hatX) > 0.3f) hatX else if (analogToDpad && abs(lx) > 0.45f) sign(lx) else 0f
            val dpadY = if (abs(hatY) > 0.3f) hatY else if (analogToDpad && abs(ly) > 0.45f) sign(ly) else 0f
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, dpadX, dpadY, 0)
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, lx, ly, 0)
            view.sendMotionEvent(
                GLRetroView.MOTION_SOURCE_ANALOG_RIGHT,
                event.getAxisValue(MotionEvent.AXIS_Z),
                event.getAxisValue(MotionEvent.AXIS_RZ),
                0
            )

            val l2Pressed = maxOf(
                event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
                event.getAxisValue(MotionEvent.AXIS_BRAKE)
            ) > 0.5f
            if (l2Pressed != l2AnalogDown) {
                l2AnalogDown = l2Pressed
                view.sendKeyEvent(
                    if (l2Pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
                    KeyEvent.KEYCODE_BUTTON_L2,
                    0
                )
            }
            val r2Pressed = maxOf(
                event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
                event.getAxisValue(MotionEvent.AXIS_GAS)
            ) > 0.5f
            if (r2Pressed != r2AnalogDown) {
                r2AnalogDown = r2Pressed
                view.sendKeyEvent(
                    if (r2Pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
                    KeyEvent.KEYCODE_BUTTON_R2,
                    0
                )
            }
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun mapFaceButton(code: Int): Int {
        if (!swapAbxy) return code
        return when (code) {
            KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_BUTTON_B
            KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BUTTON_A
            KeyEvent.KEYCODE_BUTTON_X -> KeyEvent.KEYCODE_BUTTON_Y
            KeyEvent.KEYCODE_BUTTON_Y -> KeyEvent.KEYCODE_BUTTON_X
            else -> code
        }
    }

    private fun toggleAbxyLayout() {
        swapAbxy = !swapAbxy
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .putBoolean(KEY_SWAP_ABXY, swapAbxy)
            .apply()
    }

    private fun isRetroButton(code: Int): Boolean =
        KeyEvent.isGamepadButton(code) ||
            code == KeyEvent.KEYCODE_DPAD_UP ||
            code == KeyEvent.KEYCODE_DPAD_DOWN ||
            code == KeyEvent.KEYCODE_DPAD_LEFT ||
            code == KeyEvent.KEYCODE_DPAD_RIGHT

    private fun resolvePlayableRom(source: File, extractZip: Boolean): File? {
        if (!source.exists()) return null
        if (!extractZip || !source.extension.equals("zip", ignoreCase = true)) return source
        return runCatching {
            val cacheDir = File(cacheDir, "thor_rom_cache").apply { mkdirs() }
            ZipFile(source).use { zip ->
                val files = zip.entries().asSequence().filter { !it.isDirectory }.toList()
                val entry = files.firstOrNull {
                    it.name.substringAfterLast('.', "").lowercase() in ROM_EXTENSIONS
                } ?: files.firstOrNull() ?: return null
                val outFile = File(cacheDir, File(entry.name).name)
                zip.getInputStream(entry).use { input ->
                    outFile.outputStream().use { output -> input.copyTo(output) }
                }
                extractedTempRom = outFile
                outFile
            }
        }.getOrNull()
    }

    private fun persistSram() {
        val view = retroView ?: return
        runCatching {
            val bytes = view.serializeSRAM()
            if (bytes.isNotEmpty()) sramFile.writeBytes(bytes)
        }
    }

    private fun saveQuickState() {
        val view = retroView ?: return
        val ok = runCatching {
            val bytes = view.serializeState()
            if (bytes.isNotEmpty()) {
                stateFile.writeBytes(bytes)
                true
            } else {
                false
            }
        }.getOrDefault(false)
        Toast.makeText(this, if (ok) "Quick save stored" else "Save failed", Toast.LENGTH_SHORT).show()
        if (ok) menuVisible = false
    }

    private fun loadQuickState() {
        val view = retroView ?: return
        val ok = stateFile.exists() && runCatching {
            view.unserializeState(stateFile.readBytes())
        }.getOrDefault(false)
        Toast.makeText(this, if (ok) "Quick state loaded" else "No quick save found", Toast.LENGTH_SHORT).show()
        if (ok) menuVisible = false
    }

    private fun toggleFastForward() {
        val view = retroView ?: return
        fastForward = !fastForward
        view.frameSpeed = if (fastForward) 2 else 1
        menuVisible = false
    }

    private fun exitGame() {
        persistSram()
        finish()
    }

    private fun enableFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    companion object {
        const val ACTION_PLAY = "com.linuxthor.cores.ACTION_PLAY"
        const val ACTION_PLAYER_COMMAND = "com.linuxthor.cores.ACTION_PLAYER_COMMAND"
        const val EXTRA_COMMAND = "command"
        const val CMD_MENU = "MENU"
        const val CMD_QUICK_SAVE = "QUICK_SAVE"
        const val CMD_QUICK_LOAD = "QUICK_LOAD"
        const val CMD_CLOSE = "CLOSE"

        private const val PREFS_NAME = "thor_cores_prefs"
        private const val KEY_SWAP_ABXY = "swap_abxy"
        private const val EXTRA_ROM_PATH = "rom_path"
        private const val EXTRA_ROM_NAME = "rom_name"
        private const val EXTRA_CORE_NAME = "core_name"
        private const val EXTRA_GAME_ID = "game_id"
        private const val EXTRA_GAME_TITLE = "game_title"

        private val SAFE_CORE_NAME_REGEX = Regex("^lib[a-z0-9_]+_libretro_android\\.so$")

        private val ROM_EXTENSIONS = setOf(
            "gba", "sfc", "smc", "nes", "unf", "fds", "gb", "gbc", "md", "gen", "smd", "bin",
            "z64", "n64", "v64"
        )
    }
}

@Composable
private fun CorePackPlayerScreen(
    retroView: GLRetroView?,
    title: String,
    menuVisible: Boolean,
    fastForward: Boolean,
    swapAbxy: Boolean,
    hasQuickState: Boolean,
    errorMessage: String?,
    onResume: () -> Unit,
    onQuickSave: () -> Unit,
    onQuickLoad: () -> Unit,
    onToggleFastForward: () -> Unit,
    onToggleAbxyLayout: () -> Unit,
    onExit: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (retroView != null) {
            AndroidView(
                factory = { retroView },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (errorMessage != null) {
            Surface(
                color = Color(0xEE111827),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .widthIn(max = 420.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("LinuxThor Cores", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                    Text(errorMessage, color = Color.White)
                    Button(onClick = onExit, modifier = Modifier.fillMaxWidth()) {
                        Text("Back to LinuxThor")
                    }
                }
            }
        } else if (menuVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xAA000000)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    color = Color(0xF00F172A),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .padding(24.dp)
                        .widthIn(max = 360.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(text = title, color = Color.White, fontWeight = FontWeight.Bold)
                        Text(text = "Thor Engine (Core Pack) • Tap Back to resume", color = Color(0xFF94A3B8))
                        Button(onClick = onResume, modifier = Modifier.fillMaxWidth()) {
                            Text("Resume")
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = onQuickSave,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Quick Save")
                            }
                            OutlinedButton(
                                onClick = onQuickLoad,
                                enabled = hasQuickState,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color.White,
                                    disabledContentColor = Color(0xFF64748B)
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Quick Load")
                            }
                        }
                        OutlinedButton(
                            onClick = onToggleFastForward,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (fastForward) "Speed: 2x (On)" else "Speed: 1x (Normal)")
                        }
                        OutlinedButton(
                            onClick = onToggleAbxyLayout,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (swapAbxy) "Buttons: Xbox / Android" else "Buttons: Nintendo / Odin")
                        }
                        Button(
                            onClick = onExit,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFDC2626),
                                contentColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Save & Exit")
                        }
                    }
                }
            }
        }
    }
}

package com.osiris.emu.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import com.osiris.emu.core.StringUtils
import com.osiris.emu.i18n.Text
import com.osiris.emu.nativeport.NativePort
import com.osiris.emu.nativeport.NativePortActivity
import com.osiris.emu.nativeport.NativePortImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What an import of a port's zip is doing right now. */
private class ImportState {
    var running by mutableStateOf(false)
    var percent by mutableIntStateOf(0)
    var detail by mutableStateOf("")
    var message by mutableStateOf<String?>(null)
    var importer: NativePortImporter? = null
}

private val RESOLUTIONS = listOf("540", "720", "900", "1080", "native")
private val PRESETS = listOf("low", "balanced", "high")
private val FPS = listOf(30, 60)
private val TOUCH = listOf("auto", "on", "off")

/**
 * Games that run as native Android ports (no Wine): import the game's zip into Android/data, play it, and find its saves in
 * Android/media. The layout of those folders follows Re:3 Recom.
 */
@Composable
fun NativePortsScreen(model: LibraryViewModel, host: Host) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val screen = LocalScreenful.current
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val direction = LocalLayoutDirection.current
    val page = PaddingValues(
        start = safe.calculateStartPadding(direction) + screen.gutter, end = safe.calculateEndPadding(direction) + screen.gutter,
        top = safe.calculateTopPadding() + 10.dp, bottom = safe.calculateBottomPadding() + 16.dp,
    )
    val wide = Modifier.widthIn(max = 620.dp)
    val prefs = remember { context.getSharedPreferences(NativePortActivity.PREFS, android.content.Context.MODE_PRIVATE) }
    val states = remember { NativePort.ALL.associate { it.id to ImportState() } }
    val anyState = remember { ImportState() }
    // bumped after an import or a removal, so that what the page says about the folders is read again
    var revision by remember { mutableIntStateOf(0) }
    // a running import stops when the page is left; what was unpacked is kept and the next import carries on from it
    DisposableEffect(Unit) { onDispose { states.values.forEach { it.importer?.cancel() }; anyState.importer?.cancel() } }

    val runtime = remember { NativePort.runtimeAvailable(context) }
    val supported = Build.VERSION.SDK_INT >= 29

    PinnedPage(page, scrolled = { list.canScrollBackward }, header = { ScreenTitle("Native Android", "Games ported to run on Android itself", modifier = wide, onBack = { model.back() }) }) { inner ->
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = inner, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (!runtime || !supported) item {
                SettingsGroup(null, wide) {
                    SettingRow(
                        if (!supported) "Needs Android 10 or newer" else "The native runtime is not in this build",
                        detail = if (!supported) "Native ports use features of Android 10 (API 29) and up. You can still import the game here."
                        else "Build Osiris after preparing the runtime (app/src/main/cpp/re3/CMakeLists.txt). You can still import the game now.",
                        icon = Icons.Gamepad, trailing = {},
                    )
                }
            }
            item(key = "any-game") { Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val imported by androidx.compose.runtime.produceState<List<NativePort>>(emptyList(), revision) {
                    value = withContext(Dispatchers.IO) { NativePort.importedGames(context) }
                }
                SettingsGroup("Any PC game", wide) {
                    SettingRow(
                        if (anyState.running) "Importing… ${anyState.percent}%" else "Import a game from zip",
                        detail = if (anyState.running) anyState.detail.ifEmpty { "Reading the zip" }
                        else anyState.message ?: "Any PC game: it is unpacked into Android/data, its saves are kept in Android/media",
                        icon = Icons.Download,
                        onClick = if (anyState.running) ({ anyState.importer?.cancel() }) else ({
                            host.pickFile { uri: Uri ->
                                if (!anyState.running) {
                                    val name = displayName(context, uri)
                                    val game = NativePort.custom(NativePort.slugOf(name), NativePort.slugOf(name))
                                    importZip(context, scope, game, uri, anyState) { revision++ }
                                }
                            }
                        }),
                        value = if (anyState.running) "Cancel" else null,
                    )
                    SettingRow(
                        "Where they go", icon = Icons.Folder, trailing = {},
                        detail = "Games: Android/data/${context.packageName}/files/games · Saves: Android/media/${context.packageName}/saves",
                    )
                }
                for (game in imported) {
                    var removeAsked by remember(game.id) { mutableStateOf(false) }
                    val dir = remember(game.id, revision) { game.gameDir(context) }
                    val saves = remember(game.id, revision) { game.saveDir(context) }
                    val size by androidx.compose.runtime.produceState(0L, game.id, revision) { value = withContext(Dispatchers.IO) { NativePort.sizeOf(dir) } }
                    if (removeAsked) {
                        GlassDialog("Remove ${game.title}?", { removeAsked = false }, actions = {
                            ButtonRow {
                                GlassButton("Keep it") { removeAsked = false }
                                AccentButton("Remove") {
                                    removeAsked = false
                                    scope.launch { withContext(Dispatchers.IO) { game.deleteGame(context) }; revision++ }
                                }
                            }
                        }) { Text("The game's files are deleted. Saves in ${NativePort.shortPath(saves)} stay.", Modifier.padding(6.dp), color = Ink) }
                    }
                    Spacer(Modifier.height(14.dp))
                    SettingsGroup(game.title, wide) {
                        SettingRow(
                            "Add to the library", icon = Icons.Add, value = "Choose program",
                            detail = "Opens the game's folder; pick the exe that starts it · ${StringUtils.formatBytes(size)}",
                            onClick = { model.browsing = dir; model.open(Screen.Add) },
                        )
                        SettingRow("Saves", icon = Icons.Save, trailing = {}, detail = NativePort.shortPath(saves))
                        SettingRow("Remove the game files", icon = Icons.Trash, detail = "Frees ${StringUtils.formatBytes(size)}; saves are kept", onClick = { removeAsked = true })
                    }
                }
            } }
            for (port in NativePort.ALL) {
                val state = states.getValue(port.id)
                item(key = port.id) {
                    val gameDir = remember(revision) { port.gameDir(context) }
                    val installed = remember(revision) { port.installed(gameDir) }
                    val saves = remember(revision) { port.saveDir(context) }
                    val gameSize by androidx.compose.runtime.produceState(0L, revision, installed) {
                        value = withContext(Dispatchers.IO) { if (installed) NativePort.sizeOf(gameDir) else 0L }
                    }
                    val saveSize by androidx.compose.runtime.produceState(0L, revision) {
                        value = withContext(Dispatchers.IO) { NativePort.sizeOf(saves) }
                    }
                    var removeAsked by remember { mutableStateOf(false) }
                    if (removeAsked) {
                        GlassDialog("Remove ${port.title}?", { removeAsked = false }, actions = {
                            ButtonRow {
                                GlassButton("Keep it") { removeAsked = false }
                                AccentButton("Remove") {
                                    removeAsked = false
                                    scope.launch {
                                        withContext(Dispatchers.IO) { port.deleteGame(context) }
                                        revision++
                                    }
                                }
                            }
                        }) {
                            Text("The imported game files are deleted. Your saves in ${NativePort.shortPath(saves)} stay where they are.", Modifier.padding(6.dp), color = Ink)
                        }
                    }

                    SettingsGroup(port.title, wide) {
                        SettingRow(
                            if (installed) "Play" else "Not imported yet",
                            detail = if (installed) "Starts ${port.title} natively" else "Import the game's .zip below",
                            icon = Icons.Play,
                            onClick = if (installed && runtime && supported && !state.running) ({
                                context.startActivity(
                                    Intent(context, NativePortActivity::class.java)
                                        .putExtra(NativePortActivity.EXTRA_PORT, port.id)
                                        .putExtra("game_dir", gameDir.absolutePath)
                                        .putExtra("user_dir", port.userDir(context).absolutePath)
                                        .putExtra("save_dir", saves.absolutePath),
                                )
                            }) else null,
                            value = if (installed && runtime && supported) "Start" else null,
                        )
                        SettingRow(
                            if (state.running) "Importing… ${state.percent}%" else "Import from zip",
                            detail = if (state.running) state.detail.ifEmpty { "Reading the zip" }
                            else state.message ?: "Choose the zip of your own copy of the game (${port.mainExe} and ${port.mainPak})",
                            icon = Icons.Download,
                            onClick = if (state.running) ({ state.importer?.cancel() }) else ({
                                host.pickFile { uri: Uri ->
                                    if (!state.running) importZip(context, scope, port, uri, state) { revision++ }
                                }
                            }),
                            value = if (state.running) "Cancel" else null,
                        )
                        SettingRow(
                            "Game files", icon = Icons.Folder, trailing = {},
                            detail = NativePort.shortPath(gameDir) + if (installed) " · ${StringUtils.formatBytes(gameSize)}" else "",
                        )
                        SettingRow(
                            "Saves", icon = Icons.Save, trailing = {},
                            detail = NativePort.shortPath(saves) + " · ${StringUtils.formatBytes(saveSize)}",
                        )
                        if (installed) SettingRow(
                            "Remove the game files", icon = Icons.Trash, detail = "Frees ${StringUtils.formatBytes(gameSize)}; saves are kept",
                            onClick = { removeAsked = true },
                        )
                    }
                }
                item(key = port.id + ":settings") {
                    SettingsGroup("${port.title} settings", wide) {
                        CycleSetting(prefs, "Resolution", NativePortActivity.PREF_RES, "720", RESOLUTIONS, { if (it == "native") "Native" else "${it}p" },
                            "The size the game draws at; it is scaled to the screen")
                        CycleSetting(prefs, "Graphics", NativePortActivity.PREF_PRESET, "balanced", PRESETS, { it.replaceFirstChar(Char::uppercase) },
                            "Lower is faster, higher looks better")
                        CycleSetting(prefs, "Frame rate cap", NativePortActivity.PREF_FPS, "60", FPS.map { it.toString() }, { "$it FPS" },
                            "30 FPS saves battery on phones that run hot")
                        CycleSetting(prefs, "Touch controls", NativePortActivity.PREF_TOUCH, "auto", TOUCH, { it.replaceFirstChar(Char::uppercase) },
                            "Auto hides them when a controller is used")
                    }
                }
            }
        }
    }
}

/** One setting that steps through [options] when tapped, kept in [prefs] (the activity reads it when the game starts). */
@Composable
private fun CycleSetting(
    prefs: android.content.SharedPreferences, title: String, key: String, default: String, options: List<String>,
    label: (String) -> String, detail: String,
) {
    var value by remember { mutableStateOf(readString(prefs, key, default)) }
    SettingRow(title, detail = detail, value = label(value), icon = Icons.Gamepad, onClick = {
        val next = options[(options.indexOf(value).coerceAtLeast(0) + 1) % options.size]
        value = next
        if (key == NativePortActivity.PREF_FPS) prefs.edit().putInt(key, next.toInt()).apply() else prefs.edit().putString(key, next).apply()
    })
}

/** The fps cap is stored as a number (as the game's activity reads it), the others as text. */
private fun readString(prefs: android.content.SharedPreferences, key: String, default: String): String =
    if (key == NativePortActivity.PREF_FPS) prefs.getInt(key, default.toInt()).toString() else prefs.getString(key, default) ?: default

private fun importZip(
    context: android.content.Context, scope: kotlinx.coroutines.CoroutineScope, port: NativePort, zip: Uri,
    state: ImportState, finished: () -> Unit,
) {
    state.running = true
    state.percent = 0
    state.message = null
    state.detail = ""
    val dest = port.bestImportDir(context)
    val importer = NativePortImporter(context, port, dest) { file, done, total, speed ->
        state.percent = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
        state.detail = file.substringAfterLast('/') + " · ${StringUtils.formatBytes(done)} of ${StringUtils.formatBytes(total)}" +
            if (speed > 0) " · ${StringUtils.formatBytes(speed)}/s" else ""
    }
    state.importer = importer
    scope.launch {
        val result = withContext(Dispatchers.IO) { importer.importZip(zip) }
        state.running = false
        state.importer = null
        state.message = result.message
        finished()
    }
}

/** The name of the file the player picked, as its provider says it. */
private fun displayName(context: android.content.Context, uri: Uri): String =
    runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "game"

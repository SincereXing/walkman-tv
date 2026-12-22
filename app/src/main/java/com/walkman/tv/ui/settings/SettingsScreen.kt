package com.walkman.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.SurroundSound
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.walkman.tv.ui.components.FolderBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.walkman.tv.data.model.Quality
import com.walkman.tv.di.getLanIp
import com.walkman.tv.ui.appContainer
import com.walkman.tv.ui.components.QrDialog
import com.walkman.tv.ui.components.TvFocusable
import com.walkman.tv.ui.components.TvPill
import com.walkman.tv.ui.components.TvTextFieldHost
import com.walkman.tv.ui.theme.AppColors
import com.walkman.tv.playback.update.UpdateState
import kotlinx.coroutines.launch

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val importFocus = remember { FocusRequester() }
    val settings by appContainer.settingsStore.settings.collectAsState()
    val scripts by appContainer.scriptStore.scripts.collectAsState()
    var url by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var showQr by remember { mutableStateOf(false) }
    var showDonate by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<com.walkman.tv.data.model.UserScript?>(null) }
    var updatingId by remember { mutableStateOf<String?>(null) }

    // System file picker (SAF) for .js scripts.
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                status = "正在读取文件…"
                val raw = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use {
                            it.readBytes().toString(Charsets.UTF_8)
                        }
                    }.getOrNull()
                }
                if (raw.isNullOrEmpty()) {
                    status = "读取文件失败"
                } else {
                    status = "正在导入文件…"
                    val r = appContainer.scriptStore.import(raw)
                    status = r.fold({ it.message }, { "导入失败：${it.message}" })
                }
            }
        }
    }

    // In-app File browser for the download folder (TVs often lack a SAF picker). Writing needs
    // WRITE_EXTERNAL_STORAGE on API ≤ 29, or All-files access on 30+.
    var showDownloadBrowser by remember { mutableStateOf(false) }
    var dlPermHint by remember { mutableStateOf(false) }
    val dlPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) showDownloadBrowser = true else dlPermHint = true }

    fun openDownloadPicker() {
        if (hasStorageWriteAccess(context)) {
            showDownloadBrowser = true
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            dlPermHint = true
            runCatching {
                context.startActivity(
                    android.content.Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.onFailure {
                runCatching {
                    context.startActivity(
                        android.content.Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        } else {
            dlPermLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    // Receive script payloads from the phone-to-TV QR flow.
    LaunchedEffect(Unit) {
        appContainer.events.qrScriptUrl.collect { u ->
            showQr = false
            importFromUrl(scope, u) { status = it }
        }
    }
    LaunchedEffect(Unit) {
        appContainer.events.qrScriptText.collect { raw ->
            showQr = false
            status = "正在导入上传的脚本…"
            val r = appContainer.scriptStore.import(raw)
            status = r.fold({ it.message }, { "导入失败：${it.message}" })
        }
    }

    // 首尾两块获得焦点时直接滚到顶 / 底：系统只保证焦点控件本身可见，不管它上面的分区标题，
    // 也不算放大后的选中框，结果顶部「播放音质」标题被遮、底部更新按钮露出屏幕一点。
    val scrollState = rememberScrollState()
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Section(
            "播放音质",
            modifier = Modifier.onFocusChanged { if (it.hasFocus) scope.launch { scrollState.animateScrollTo(0) } },
        ) {
            // 8 tiers including extended (hires/atmos/master) — wrap so they fit on any TV width.
            // Each pill carries a small icon to make the tier intent scannable in one glance.
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Quality.orderedHighToLow.reversed().forEach { q ->
                    TvPill(
                        onClick = { scope.launch { appContainer.settingsStore.update { it.copy(preferredQuality = q) } } },
                        selected = settings.preferredQuality == q,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.tv.material3.Icon(
                                imageVector = qualityIcon(q),
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(q.displayName, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        Section("发现页音源") {
            // Toggle each source in/out. The discover (home) page subtitle and section
            // contents track this list in real time — see HomeStore.loadIfNeeded.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.walkman.tv.data.model.SourceID.homePageOrder.forEach { src ->
                    val active = src in settings.homeSources
                    TvPill(
                        onClick = {
                            scope.launch {
                                appContainer.settingsStore.update { s ->
                                    val next = if (active) s.homeSources - src else s.homeSources + src
                                    // Spec §8: never let the set collapse to empty — keep at least
                                    // one source so the discover page stays usable.
                                    s.copy(homeSources = if (next.isEmpty()) s.homeSources else next)
                                }
                            }
                        },
                        selected = active,
                    ) {
                        Text(src.displayName, fontSize = 13.sp)
                    }
                }
            }
        }

        Section("内置直连兜底") {
            ToggleRow("脚本失败时尝试内置直连（kw/wy）", settings.fallbackEnabled) {
                scope.launch { appContainer.settingsStore.update { it.copy(fallbackEnabled = !it.fallbackEnabled) } }
            }
        }

        Section("音频解码") {
            ToggleRow("Hi-Res 硬件直通（播放无损闪退时请关闭）", settings.audioOffloadEnabled) {
                scope.launch { appContainer.settingsStore.update { it.copy(audioOffloadEnabled = !it.audioOffloadEnabled) } }
            }
            ToggleRow("强制软件解码（播放闪退或没声音时请开启，下一首起生效）", settings.forceSoftwareDecoding) {
                scope.launch { appContainer.settingsStore.update { it.copy(forceSoftwareDecoding = !it.forceSoftwareDecoding) } }
            }
        }

        Section("歌词翻译") {
            ToggleRow("显示歌词翻译（外语歌有翻译时在每句下方显示）", settings.showLyricTranslation) {
                scope.launch { appContainer.settingsStore.update { it.copy(showLyricTranslation = !it.showLyricTranslation) } }
            }
        }

        Section("歌词大小") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.walkman.tv.data.store.LyricSize.entries.forEach { size ->
                    TvPill(
                        onClick = { scope.launch { appContainer.settingsStore.update { it.copy(lyricSize = size) } } },
                        selected = settings.lyricSize == size,
                    ) {
                        Text(size.label, fontSize = 13.sp)
                    }
                }
            }
        }

        Section("歌词显示时机") {
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LYRIC_OFFSETS_MS.forEach { ms ->
                    TvPill(
                        onClick = { scope.launch { appContainer.settingsStore.update { it.copy(lyricOffsetMs = ms) } } },
                        selected = settings.lyricOffsetMs == ms,
                    ) {
                        Text(lyricOffsetLabel(ms), fontSize = 13.sp)
                    }
                }
            }
            Text(
                "「提前」先看到歌词再听到歌声，「延后」先听到歌声再看到歌词。对所有歌曲生效，默认同步。",
                color = AppColors.TextMuted,
                fontSize = 11.sp,
            )
        }

        Section("黑胶颜色") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.walkman.tv.data.store.VinylColor.entries.forEach { color ->
                    TvPill(
                        onClick = { scope.launch { appContainer.settingsStore.update { it.copy(vinylColor = color) } } },
                        selected = settings.vinylColor == color,
                    ) {
                        Text(color.label, fontSize = 13.sp)
                    }
                }
            }
        }

        Section("播放界面") {
            ToggleRow("播放控件自动隐藏", settings.autoHidePlayerControls) {
                scope.launch { appContainer.settingsStore.update { it.copy(autoHidePlayerControls = !it.autoHidePlayerControls) } }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "开启后，播放页 5 秒无操作自动隐藏进度条和播放按钮，按方向键或确认键重新显示。",
                color = AppColors.TextMuted,
                fontSize = 11.sp,
            )
        }

        Section("下载目录") {
            val roots = remember { appContainer.downloadStore.availableRoots() }
            val treeUriStr = settings.customDownloadTreeUri
            val usingTree = treeUriStr != null
            // A folder picked via the in-app browser is a customDownloadDir that isn't one of the
            // app-scoped volume roots.
            val usingCustomFolder = settings.customDownloadDir != null &&
                roots.none { it.dir.absolutePath == settings.customDownloadDir }
            // Current volume = configured path, or the first volume (default) when unset. Only
            // highlighted when a SAF folder is NOT in use.
            val currentPath = settings.customDownloadDir
                ?: roots.firstOrNull()?.dir?.absolutePath
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                roots.forEachIndexed { index, opt ->
                    val path = opt.dir.absolutePath
                    TvPill(
                        onClick = {
                            scope.launch {
                                appContainer.settingsStore.update {
                                    // Picking a volume clears any SAF folder. Store null for the
                                    // default (first) volume so it keeps following the system default.
                                    it.copy(
                                        customDownloadDir = if (index == 0) null else path,
                                        customDownloadTreeUri = null,
                                    )
                                }
                            }
                        },
                        selected = !usingTree && path == currentPath,
                    ) {
                        Text(opt.label, fontSize = 13.sp)
                    }
                }
                // Pick any folder via the in-app browser (incl. USB/SD) — no SAF needed.
                TvPill(
                    onClick = { openDownloadPicker() },
                    selected = usingTree || usingCustomFolder,
                ) {
                    Text("选择其他文件夹…", fontSize = 13.sp)
                }
            }
            if (dlPermHint) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "需要存储写入权限：请在系统设置里为「随便听」开启文件访问（或允许存储权限），返回后再点选择。",
                    color = AppColors.Warning,
                    fontSize = 11.sp,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    usingTree -> "已选文件夹：" + (
                        treeUriStr?.let { runCatching { appContainer.downloadStore.treeDisplayName(Uri.parse(it)) }.getOrNull() }
                            ?: "自定义文件夹"
                        )
                    usingCustomFolder -> "已选文件夹：" + (settings.customDownloadDir ?: "")
                    else -> currentPath ?: "（应用默认音乐目录）"
                },
                color = AppColors.TextMuted,
                fontSize = 11.sp,
            )
            Text(
                if (usingTree || usingCustomFolder) {
                    "下载会保存到你选的文件夹（可被文件管理器/其它应用浏览）。切换目录只影响之后的下载。"
                } else {
                    "存储卷目录在应用专属空间（卸载会清除、不易在文件管理器看到）；想存到可见位置请点「选择其他文件夹」。切换只影响之后的下载，已下载的仍可正常播放。"
                },
                color = AppColors.TextMuted,
                fontSize = 11.sp,
            )
        }

        Section("下载并发数") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..6).forEach { n ->
                    TvPill(
                        onClick = { scope.launch { appContainer.settingsStore.update { it.copy(maxConcurrentDownloads = n) } } },
                        selected = settings.maxConcurrentDownloads == n,
                    ) {
                        Text("$n", fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "同时下载的最大歌曲数（批量下载时排队，越大越快但越占带宽）。默认 3。",
                color = AppColors.TextMuted,
                fontSize = 11.sp,
            )
        }

        Section("批量下载") {
            ToggleRow("已下载的也按新音质重下", settings.redownloadOnQualityChange) {
                scope.launch { appContainer.settingsStore.update { it.copy(redownloadOnQualityChange = !it.redownloadOnQualityChange) } }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "开启后，对歌单「下载全部」时，已下载但音质与所选不同的歌会按新音质重新下载（如 128k 升级到 FLAC）；关闭则一律跳过已下载。默认开启。",
                color = AppColors.TextMuted,
                fontSize = 11.sp,
            )
        }

        Section("自定义音源") {
            Text(
                "粘贴 URL 自动远程拉取；直接粘贴脚本则按 JS 代码导入；或上传 .js 文件；扫码可在手机/电脑操作。",
                color = AppColors.TextMuted,
                fontSize = 12.sp,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TvTextFieldHost(modifier = Modifier.weight(1f), shape = RoundedCornerShape(4.dp)) { fieldModifier ->
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(fieldModifier),
                        placeholder = { Text("URL（http://...）或直接粘贴 JS 代码", color = AppColors.TextMuted) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { importInput(scope, url) { status = it } }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = AppColors.TextPrimary,
                            unfocusedTextColor = AppColors.TextPrimary,
                            focusedBorderColor = AppColors.AccentGreen,
                            unfocusedBorderColor = AppColors.Card,
                            cursorColor = AppColors.AccentGreen,
                        ),
                    )
                }
                Spacer(Modifier.width(8.dp))
                TvPill(
                    onClick = { importInput(scope, url) { status = it } },
                    selected = true,
                    focusRequester = importFocus,
                ) {
                    Text("导入", fontSize = 14.sp)
                }
                Spacer(Modifier.width(8.dp))
                TvPill(
                    onClick = {
                        runCatching {
                            filePicker.launch(arrayOf("application/javascript", "text/javascript", "application/x-javascript", "text/plain", "*/*"))
                        }.onFailure { status = "未找到可用的文件选择器" }
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("上传文件", fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.width(8.dp))
                TvPill(
                    onClick = { showQr = true },
                    shape = CircleShape,
                    contentPadding = PaddingValues(10.dp),
                ) {
                    Icon(Icons.Filled.QrCode2, contentDescription = "扫码导入", modifier = Modifier.size(22.dp))
                }
            }
            status?.let { Text(it, color = AppColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }

            Spacer(Modifier.padding(top = 6.dp))
            if (scripts.isEmpty()) {
                Text("尚未导入任何脚本", color = AppColors.TextMuted, fontSize = 13.sp)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    scripts.forEach { s ->
                        // Two side-by-side focusables (toggle area + delete pill). The delete
                        // path used to live on the UI's rememberCoroutineScope, which gets
                        // cancelled when the user navigates away mid-click; route through
                        // appContainer.appScope so the unload + filter + persist sequence
                        // can't be interrupted between steps.
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TvFocusable(
                                onClick = { scope.launch { appContainer.scriptStore.setEnabled(s.id, !s.enabled) } },
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(s.name, color = AppColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                        Text("v${s.version}  ${s.author}", color = AppColors.TextMuted, fontSize = 12.sp)
                                    }
                                    Text(
                                        if (s.enabled) "已启用" else "已停用",
                                        color = if (s.enabled) AppColors.AccentGreen else AppColors.TextMuted,
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            // 只有从链接导入的音源能更新（重新下载同一链接）；粘贴代码 / 上传文件导入的不显示。
                            s.sourceUrl?.let { link ->
                                TvPill(
                                    onClick = {
                                        if (updatingId != null) return@TvPill
                                        updatingId = s.id
                                        status = "正在更新「${s.name}」…"
                                        appContainer.appScope.launch {
                                            val r = runCatching {
                                                val raw = appContainer.fetchText(link)
                                                appContainer.scriptStore.import(raw, sourceUrl = link, replaceId = s.id).getOrThrow()
                                            }
                                            val msg = r.fold({ it.message }, { "更新失败：${it.message}" })
                                            status = msg
                                            updatingId = null
                                            // 状态行在输入框下方，列表长时看不到，再弹个提示。
                                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                                ) {
                                    Text(if (updatingId == s.id) "更新中…" else "更新", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.width(8.dp))
                            }
                            TvPill(
                                onClick = { pendingDelete = s },
                                accent = AppColors.Danger,
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                            ) { Text("删除", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }

        Section("支持作者") {
            Text(
                "随便听永久免费、没有广告。觉得好用的话，欢迎扫码打赏支持后续开发。",
                color = AppColors.TextMuted,
                fontSize = 11.sp,
            )
            TvPill(onClick = { showDonate = true }, selected = true) {
                Text("打赏作者", fontSize = 14.sp)
            }
        }

        Section("调试") {
            ToggleRow("显示调试信息", settings.showDebugInfo) {
                scope.launch { appContainer.settingsStore.update { it.copy(showDebugInfo = !it.showDebugInfo) } }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "排查音源等问题时开启，平时不需要。目前包括：播放页歌手名下方显示获取播放地址、播放失败自动跳过、换音源等状态。",
                color = AppColors.TextMuted,
                fontSize = 11.sp,
            )
        }

        Box(Modifier.onFocusChanged { if (it.hasFocus) scope.launch { scrollState.animateScrollTo(scrollState.maxValue) } }) {
            UpdateSection()
        }
    }

    pendingDelete?.let { target ->
        DeleteScriptConfirmDialog(
            scriptName = target.name,
            onCancel = { pendingDelete = null },
            onConfirm = {
                // Use the appScope (process-lived) so the unload + filter + persist sequence
                // can't be cancelled by leaving Settings mid-delete.
                pendingDelete = null
                appContainer.appScope.launch {
                    appContainer.scriptStore.remove(target.id)
                    status = "已删除：${target.name}"
                }
            },
        )
    }

    if (showDonate) {
        com.walkman.tv.ui.components.DonateDialog(onDismiss = { showDonate = false })
    }

    if (showQr) {
        val ip = remember { getLanIp() }
        val port = appContainer.localServer?.boundPort
        if (ip != null && port != null) {
            QrDialog(
                url = "http://$ip:$port/script",
                title = "扫码导入音源",
                subtitle = "手机扫码、电脑打开地址都可以，可粘贴脚本 URL 或上传 .js 文件",
                onDismiss = { showQr = false },
            )
        } else {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { showQr = false },
                title = { Text("无法启动扫码") },
                text = { Text("请确认电视已连接 Wi-Fi 且本地服务已启动后再试。") },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { showQr = false }) {
                        Text("好", color = AppColors.AccentGreen)
                    }
                },
                containerColor = AppColors.BgPanel,
                titleContentColor = AppColors.TextPrimary,
                textContentColor = AppColors.TextSecondary,
            )
        }
    }

    if (showDownloadBrowser) {
        FolderBrowser(
            onPick = { dir ->
                dlPermHint = false
                showDownloadBrowser = false
                scope.launch {
                    appContainer.settingsStore.update {
                        it.copy(customDownloadDir = dir.absolutePath, customDownloadTreeUri = null)
                    }
                }
            },
            onCancel = { showDownloadBrowser = false },
        )
    }
}

/** Whether we can write to arbitrary folders with java.io.File right now. */
private fun hasStorageWriteAccess(ctx: android.content.Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(
            ctx,
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

/**
 * Auto-detects the input: if it looks like an http(s) URL, fetches the URL and imports the
 * body; otherwise treats the input as raw JS code and imports it directly. Used by both the
 * "导入" button and the IME "完成" action.
 */
private fun importInput(scope: kotlinx.coroutines.CoroutineScope, input: String, onStatus: (String) -> Unit) {
    if (input.isBlank()) return
    val trimmed = input.trim()
    val isUrl = trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    scope.launch {
        onStatus(if (isUrl) "正在下载脚本…" else "正在导入脚本…")
        val result = runCatching {
            val raw = if (isUrl) appContainer.fetchText(trimmed) else trimmed
            appContainer.scriptStore.import(raw, sourceUrl = trimmed.takeIf { isUrl }).getOrThrow()
        }
        onStatus(result.fold({ it.message }, { "导入失败：${it.message}" }))
    }
}

// Kept for backwards-compat callers that already exist; just delegates.
private fun importFromUrl(scope: kotlinx.coroutines.CoroutineScope, url: String, onStatus: (String) -> Unit) {
    if (url.isBlank()) return
    scope.launch {
        onStatus("正在导入…")
        val result = runCatching {
            val raw = appContainer.fetchText(url.trim())
            appContainer.scriptStore.import(raw, sourceUrl = url.trim()).getOrThrow()
        }
        onStatus(result.fold({ it.message }, { "导入失败：${it.message}" }))
    }
}

/**
 * 检查更新: auto-checks GitHub once on open, then drives the whole download → install flow
 * inline. State lives in [com.walkman.tv.playback.update.UpdateManager] so leaving and
 * re-entering Settings resumes wherever it was (e.g. keeps a "有新版本" result).
 */
@Composable
private fun UpdateSection() {
    val ctx = LocalContext.current
    val mgr = appContainer.updateManager
    val state by mgr.state.collectAsState()
    var permHint by remember { mutableStateOf(false) }

    // Check + download run on the process-lived appScope (not a composable scope) so leaving
    // Settings mid-flight doesn't cancel them — the StateFlow keeps progressing and the UI
    // re-attaches to wherever it got to when the user comes back.
    // Auto-check once — only from a clean Idle so re-entering Settings doesn't re-hit GitHub.
    LaunchedEffect(Unit) {
        if (mgr.state.value is UpdateState.Idle) appContainer.appScope.launch { mgr.check() }
    }
    // Note: auto-launching the installer on download-complete is handled globally in RootScreen.

    Section("检查更新") {
        Text("当前版本 v${mgr.currentVersion}", color = AppColors.TextSecondary, fontSize = 13.sp)

        // Status line — plain text, no focusable, so it can freely swap per state.
        when (val s = state) {
            is UpdateState.Checking ->
                Text("正在检查更新…", color = AppColors.TextMuted, fontSize = 13.sp)
            is UpdateState.UpToDate ->
                Text("已是最新版本", color = AppColors.AccentGreen, fontSize = 13.sp)
            is UpdateState.Failed ->
                Text("检查失败：${s.message}", color = AppColors.Danger, fontSize = 12.sp)
            is UpdateState.Available -> {
                Text("发现新版本 v${s.release.versionName}", color = AppColors.AccentGreen, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                if (s.release.notes.isNotBlank()) {
                    Text(s.release.notes, color = AppColors.TextMuted, fontSize = 12.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
                }
            }
            is UpdateState.Downloaded -> {
                Text("下载完成", color = AppColors.AccentGreen, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (permHint) {
                    Text(
                        "请在系统弹出的设置里允许「随便听」安装未知应用，返回后再点「立即安装」。",
                        color = AppColors.Warning, fontSize = 12.sp,
                    )
                }
            }
            else -> {} // Idle / Downloading — the button label carries the state
        }

        // ONE stable button: its label + action follow the state, but the composable node never
        // leaves the tree — so remote focus stays put across 检查→检查中→有更新 transitions
        // instead of drifting to some other control on the page.
        val actionLabel = when (val s = state) {
            is UpdateState.Checking -> "检查中…"
            is UpdateState.UpToDate -> "重新检查"
            is UpdateState.Failed -> "重试"
            is UpdateState.Available -> "下载并安装"
            is UpdateState.Downloading -> "正在下载 ${(s.progress * 100).toInt()}%…"
            is UpdateState.Downloaded -> "立即安装"
            is UpdateState.Idle -> "检查更新"
        }
        TvPill(
            onClick = {
                when (val s = state) {
                    is UpdateState.Idle, is UpdateState.UpToDate, is UpdateState.Failed ->
                        appContainer.appScope.launch { mgr.check() }
                    is UpdateState.Available ->
                        appContainer.appScope.launch { mgr.download(s.release) }
                    is UpdateState.Downloaded ->
                        permHint = !mgr.install(ctx, s.file)
                    else -> {} // Checking / Downloading — busy, no-op
                }
            },
            selected = true,
        ) { Text(actionLabel, fontSize = 14.sp) }
    }
}

@Composable
private fun Section(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = AppColors.AccentGreen, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun ToggleRow(label: String, on: Boolean, onToggle: () -> Unit) {
    TvFocusable(onClick = onToggle, modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = AppColors.TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(if (on) "开" else "关", color = if (on) AppColors.AccentGreen else AppColors.TextMuted, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** 歌词显示时机 choices, earliest to latest. */
private val LYRIC_OFFSETS_MS = listOf(3000, 2000, 1000, 500, 0, -500, -1000, -2000, -3000)

private fun lyricOffsetLabel(ms: Int): String {
    if (ms == 0) return "同步"
    val abs = kotlin.math.abs(ms)
    val secs = if (abs % 1000 == 0) "${abs / 1000}" else "${abs / 1000.0}"
    return (if (ms > 0) "提前" else "延后") + " $secs 秒"
}

/** Per-tier Material icon — small visual cue alongside the displayName in the picker.
 *  Matches iOS's per-tier symbol convention (spec §4) using Material's closest analogues. */
private fun qualityIcon(q: Quality): androidx.compose.ui.graphics.vector.ImageVector = when (q) {
    Quality.K128 -> Icons.Filled.MusicNote
    Quality.K320 -> Icons.Filled.GraphicEq
    Quality.FLAC -> Icons.Filled.HighQuality
    Quality.FLAC24, Quality.HIRES -> Icons.Filled.AutoAwesome
    Quality.ATMOS, Quality.ATMOS_PLUS -> Icons.Filled.SurroundSound
    Quality.MASTER -> Icons.Filled.Diamond
}

@Composable
private fun DeleteScriptConfirmDialog(
    scriptName: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onCancel,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .width(360.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.BgPanel)
                .padding(horizontal = 24.dp, vertical = 22.dp),
        ) {
            Text("删除自定义音源", color = AppColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(
                "确定要删除「$scriptName」吗？删除后需要重新导入才能使用。",
                color = AppColors.TextSecondary,
                fontSize = 14.sp,
            )
            Spacer(Modifier.height(22.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            ) {
                TvPill(
                    onClick = onCancel,
                    focusRequester = cancelFocus,
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp),
                ) {
                    Text("取消", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                TvPill(
                    onClick = onConfirm,
                    selected = true,
                    accent = AppColors.Danger,
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp),
                ) {
                    Text("确定", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

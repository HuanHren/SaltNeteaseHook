@file:OptIn(com.moriafly.salt.ui.UnstableSaltUiApi::class)

package local.salt.netease.ui.screen

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import local.salt.netease.ncmapi.session.SessionInfo
import androidx.compose.ui.Modifier
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.Item
import com.moriafly.salt.ui.ItemArrowType
import com.moriafly.salt.ui.ItemCheck
import com.moriafly.salt.ui.ItemEdit
import com.moriafly.salt.ui.ItemValue
import com.moriafly.salt.ui.RoundedColumn
import com.moriafly.salt.ui.sheet.Sheet
import com.moriafly.salt.ui.sheet.SheetDetent
import com.moriafly.salt.ui.sheet.SheetProperties
import local.salt.netease.ui.model.SongUi
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.model.LyricPreviewUi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text

@Composable
fun SongMenuSheet(
    song: SongUi?,
    onDismiss: () -> Unit,
    onFromHere: () -> Unit,
    onLike: () -> Unit,
    onLyrics: () -> Unit,
    onInfo: () -> Unit,
    onManage: () -> Unit,
) {
    Sheet(
        visible = song != null,
        onDismissRequest = onDismiss,
        title = song?.title ?: "歌曲操作",
        properties = SheetProperties(detents = listOf(SheetDetent.Content)),
    ) {
        RoundedColumn {
            Item(onClick = onFromHere, text = "从这首开始播放列表", sub = "交接当前列表的全部队列，从本曲开始")
            Item(onClick = onLike, text = if (song?.liked == true) "取消喜欢" else "喜欢")
            Item(onClick = onLyrics, text = "查看歌词")
            Item(onClick = onManage, text = "加入歌单 / 管理")
            Item(onClick = onInfo, text = "歌曲信息")
        }
    }
}

@Composable
fun PlaylistManagementSheet(
    song: SongUi?,
    playlist: PlaylistUi?,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
    onDelete: () -> Unit,
    onSubscribe: (Boolean) -> Unit,
    onAdd: () -> Unit,
    onRemove: () -> Unit,
) {
    Sheet(
        visible = song != null,
        onDismissRequest = onDismiss,
        title = "歌单管理",
        properties = SheetProperties(detents = listOf(SheetDetent.Medium)),
    ) {
        val (name, setName) = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
        RoundedColumn {
            ItemEdit(text = name, onChange = setName, hint = "新歌单名称")
            Button(onClick = { onCreate(name) }, text = "创建歌单", enabled = name.isNotBlank())
            if (playlist != null && playlist.createdByMe) {
                Item(onClick = onAdd, text = "添加到「${playlist.name}」")
                Item(onClick = onRemove, text = "从「${playlist.name}」移除")
                Item(onClick = { onSubscribe(!playlist.subscribed) },
                    text = if (playlist.subscribed) "取消收藏" else "收藏歌单")
                Item(onClick = onDelete, text = "删除当前歌单")
            } else if (playlist != null) {
                Item(onClick = { onSubscribe(!playlist.subscribed) },
                    text = if (playlist.subscribed) "取消收藏" else "收藏歌单")
                ItemValue(text = "编辑权限", sub = "只能编辑本人创建的歌单")
            } else {
                ItemValue(text = "当前歌单", sub = "先打开一张歌单，再添加或移除歌曲")
            }
        }
    }
}

@Composable
fun QualitySheet(current: String, visible: Boolean, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    val qualities = listOf(
        "standard" to "标准 128K",
        "higher" to "较高 192K",
        "exhigh" to "极高 320K",
        "lossless" to "无损",
        "hires" to "Hi-Res",
        "sky" to "高清臻音",
        "jymaster" to "超清母带",
        "jyeffect" to "沉浸环绕声",
        "dolby" to "杜比全景声",
    )
    Sheet(
        visible = visible,
        onDismissRequest = onDismiss,
        title = "选择请求音质",
        properties = SheetProperties(detents = listOf(SheetDetent.Medium, SheetDetent.Large)),
    ) {
        RoundedColumn {
            qualities.forEach { (level, label) ->
                ItemCheck(
                    state = current == level,
                    onChange = { onSelect(level) },
                    text = when (level) {
                        "standard" -> "$label · 日常在线试听"
                        "higher" -> "$label · 更清晰的流行音乐"
                        "exhigh" -> "$label · 默认推荐"
                        "lossless" -> "$label · FLAC / 无损授权"
                        "hires" -> "$label · 高解析授权"
                        "sky" -> "$label · 高清臻音授权"
                        "jymaster" -> "$label · 超清母带授权"
                        "jyeffect" -> "$label · 沉浸环绕授权"
                        else -> "$label · 杜比授权"
                    },
                )
            }
        }
    }
}

@Composable
fun SongInfoSheet(song: SongUi?, repository: BridgeRepository,
    onDismiss: () -> Unit) {
    val account by repository.account.collectAsState()
    val session by repository.accountSessions.collectAsState()
    val metadataKey = SheetContentKey(song?.songId, account?.userId, session)
    val resultByIdentity by produceState<KeyedSheetContent<Result<local.salt.netease.ui.model.SongMetadataUi>>?>(null, metadataKey) {
        value = null
        if (song != null) {
            val result = try {
                Result.success(repository.songMetadata(song))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            coroutineContext.ensureActive()
            if (metadataKey == SheetContentKey(song.songId, repository.account.value?.userId, repository.accountSessions.value)) {
                value = KeyedSheetContent(metadataKey, result)
            }
        }
    }
    val metadata = resultByIdentity?.visibleFor(metadataKey)
    Sheet(
        visible = song != null,
        onDismissRequest = onDismiss,
        title = "歌曲信息",
        properties = SheetProperties(detents = listOf(SheetDetent.Medium, SheetDetent.Large)),
    ) {
        if (song != null) {
            RoundedColumn {
                ItemValue(text = "歌名", sub = song.title)
                ItemValue(text = "歌手", sub = song.artists)
                ItemValue(text = "专辑", sub = song.album)
                ItemValue(text = "Song ID", sub = song.songId.toString())
                ItemValue(text = "时长", sub = formatDuration(song.durationMs))
                androidx.compose.runtime.key(metadataKey) {
                    SongSupplementPanel(song, repository)
                }
                val result = metadata
                when {
                    result == null -> ItemValue(text = "正在获取详情", sub = "")
                    result.isFailure -> ItemValue(text = "详情暂不可用", sub = "保留已知歌曲信息")
                    else -> result.getOrNull()?.let { data ->
                        ItemValue(text = "当前最高可播放码率",
                            sub = data.maxPlayableBitrate?.let { "${it / 1000} kbps" } ?: "服务未返回")
                        data.similar.take(8).forEach {
                            ItemValue(text = it.title, sub = "相似歌曲 · ${it.artists}")
                        }
                        data.related.take(8).forEach {
                            ItemValue(text = it.name, sub = "相关歌单 · ${it.trackCount} 首")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LyricPreviewSheet(song: SongUi?, repository: BridgeRepository, onDismiss: () -> Unit) {
    val (showTranslation, setTranslation) = androidx.compose.runtime.remember(song?.songId) {
        androidx.compose.runtime.mutableStateOf(true)
    }
    val (showRomanized, setRomanized) = androidx.compose.runtime.remember(song?.songId) {
        androidx.compose.runtime.mutableStateOf(true)
    }
    val account by repository.account.collectAsState()
    val session by repository.accountSessions.collectAsState()
    val lyricKey = SheetContentKey(song?.songId, account?.userId, session)
    var selectedMark by remember(lyricKey) {
        mutableStateOf<local.salt.netease.ui.model.TimedLyricLineUi?>(null)
    }
    var selectedIdentity by remember(lyricKey) {
        mutableStateOf<Pair<Long, Long>?>(null)
    }
    var savingMark by remember(lyricKey) { mutableStateOf(false) }
    var markMessage by remember(lyricKey) { mutableStateOf<String?>(null) }
    val markScope = rememberCoroutineScope()
    val lyricsByIdentity by produceState<KeyedSheetContent<LyricPreviewUi>?>(null, lyricKey) {
        value = null
        val result = song?.let { repository.lyricPreview(it) }
        coroutineContext.ensureActive()
        if (result != null && lyricKey == SheetContentKey(song?.songId, repository.account.value?.userId, repository.accountSessions.value)) {
            value = KeyedSheetContent(lyricKey, result)
        }
    }
    // produceState retains its old value until the new effect runs; never render it under another key.
    val lyric = lyricsByIdentity?.visibleFor(lyricKey)
    Sheet(
        visible = song != null,
        onDismissRequest = onDismiss,
        title = "歌词预览",
        properties = SheetProperties(detents = listOf(SheetDetent.Medium, SheetDetent.Large)),
    ) {
        SelectionContainer(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Column {
                val current = lyric
                if (current != null) {
                    Button(onClick = { setTranslation(!showTranslation) },
                        text = if (showTranslation) "隐藏翻译" else "显示翻译")
                    Button(onClick = { setRomanized(!showRomanized) },
                        text = if (showRomanized) "隐藏罗马音" else "显示罗马音")
                    markMessage?.let { Text(it) }
                    selectedMark?.let { mark ->
                        Text("摘录所选歌词至当前账号？")
                        Text(mark.text)
                        Button(text = if (savingMark) "保存中…" else "确认摘录",
                            enabled = !savingMark && selectedIdentity != null && account != null && song != null,
                            onClick = {
                                val currentSong = song ?: return@Button
                                val identity = selectedIdentity ?: return@Button
                                if (repository.lyricMarkIdentity() != identity) {
                                    markMessage = "账号已变化，请重新选择"
                                    selectedMark = null
                                    selectedIdentity = null
                                    return@Button
                                }
                                savingMark = true
                                markScope.launch {
                                    try {
                                        repository.saveLyricMark(currentSong, mark, identity)
                                        markMessage = "摘录已保存"
                                        selectedMark = null
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        markMessage = "摘录失败，请稍后手动重试"
                                    } finally {
                                        savingMark = false
                                    }
                                }
                            })
                        Button(text = "取消", enabled = !savingMark, onClick = { selectedMark = null })
                    }
                }
                when {
                    current == null -> com.moriafly.salt.ui.Text("正在读取歌词…")
                    current.error != null -> com.moriafly.salt.ui.Text(current.error)
                    current.lines.isNotEmpty() -> LazyColumn {
                        items(current.lines) { line ->
                            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                                Text(
                                    text = "${formatDuration(line.startMs)}  ${line.text}",
                                    fontSize = 16.sp,
                                )
                                if (showTranslation && line.translated.isNotBlank()) {
                                    Text(text = line.translated, color = SaltTheme.colors.subText)
                                }
                                if (showRomanized && line.romanized.isNotBlank()) {
                                    Text(text = line.romanized, color = SaltTheme.colors.subText)
                                }
                                if (account != null && line.text.isNotBlank()) {
                                    Button(onClick = {
                                        val identity = repository.lyricMarkIdentity()
                                        if (identity == null) {
                                            markMessage = "账号尚未确认，暂不可摘录"
                                        } else {
                                            selectedIdentity = identity
                                            selectedMark = line
                                            markMessage = null
                                        }
                                    },
                                        text = "摘录此句", enabled = !savingMark)
                                }
                            }
                        }
                    }
                    !current.yrc.isNullOrBlank() -> Text(current.yrc)
                    !current.original.isNullOrBlank() -> Text(current.original)
                    else -> com.moriafly.salt.ui.Text("暂无歌词")
                }
                if (showTranslation && current?.lines?.any { it.translated.isNotBlank() } != true
                    && !current?.translated.isNullOrBlank()) {
                    com.moriafly.salt.ui.Text("翻译\n${current?.translated}")
                }
                if (showRomanized && current?.lines?.any { it.romanized.isNotBlank() } != true
                    && !current?.romanized.isNullOrBlank()) {
                    com.moriafly.salt.ui.Text("罗马音\n${current?.romanized}")
                }
            }
        }
    }
}

@Composable
fun CreatePlaylistSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    val (name, setName) = androidx.compose.runtime.remember(visible) {
        androidx.compose.runtime.mutableStateOf("")
    }
    Sheet(
        visible = visible,
        onDismissRequest = onDismiss,
        title = "新建歌单",
        properties = SheetProperties(detents = listOf(SheetDetent.Content)),
    ) {
        RoundedColumn {
            ItemEdit(text = name, onChange = setName, hint = "歌单名称")
            Button(
                onClick = { onCreate(name.trim()) },
                text = "创建",
                enabled = name.isNotBlank(),
            )
        }
    }
}


/** Rendered payload must match the exact song and credential-free session generation. */
internal data class SheetContentKey(val songId: Long?, val userId: Long?, val session: SessionInfo)

internal data class KeyedSheetContent<T>(val key: SheetContentKey, val payload: T) {
    fun visibleFor(current: SheetContentKey): T? = payload.takeIf { key == current }
}

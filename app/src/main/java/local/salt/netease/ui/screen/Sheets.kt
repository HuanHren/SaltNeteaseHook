@file:OptIn(com.moriafly.salt.ui.UnstableSaltUiApi::class)

package local.salt.netease.ui.screen

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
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
            Item(onClick = onFromHere, text = "从这首开始", sub = "保留当前歌单顺序")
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
fun SongInfoSheet(song: SongUi?, onDismiss: () -> Unit) {
    Sheet(
        visible = song != null,
        onDismissRequest = onDismiss,
        title = "歌曲信息",
        properties = SheetProperties(detents = listOf(SheetDetent.Content)),
    ) {
        if (song != null) {
            RoundedColumn {
                ItemValue(text = "歌名", sub = song.title)
                ItemValue(text = "歌手", sub = song.artists)
                ItemValue(text = "专辑", sub = song.album)
                ItemValue(text = "Song ID", sub = song.songId.toString())
                ItemValue(text = "时长", sub = formatDuration(song.durationMs))
            }
        }
    }
}

@Composable
fun LyricPreviewSheet(song: SongUi?, repository: BridgeRepository, onDismiss: () -> Unit) {
    val lyric by produceState<LyricPreviewUi?>(initialValue = null, song) {
        // produceState keeps its previous value across key changes; clear stale lyrics now.
        value = null
        value = song?.let { repository.lyricPreview(it) }
    }
    Sheet(
        visible = song != null,
        onDismissRequest = onDismiss,
        title = "歌词预览",
        properties = SheetProperties(detents = listOf(SheetDetent.Medium, SheetDetent.Large)),
    ) {
        SelectionContainer(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Column {
                val current = lyric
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
                                if (line.translated.isNotBlank()) {
                                    Text(text = line.translated, color = SaltTheme.colors.subText)
                                }
                                if (line.romanized.isNotBlank()) {
                                    Text(text = line.romanized, color = SaltTheme.colors.subText)
                                }
                            }
                        }
                    }
                    !current.yrc.isNullOrBlank() -> Text(current.yrc)
                    !current.original.isNullOrBlank() -> Text(current.original)
                    else -> com.moriafly.salt.ui.Text("暂无歌词")
                }
                if (current?.lines?.any { it.translated.isNotBlank() } != true
                    && !current?.translated.isNullOrBlank()) {
                    com.moriafly.salt.ui.Text("翻译\n${current?.translated}")
                }
                if (current?.lines?.any { it.romanized.isNotBlank() } != true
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

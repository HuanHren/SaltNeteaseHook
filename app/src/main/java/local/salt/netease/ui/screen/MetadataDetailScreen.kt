@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package local.salt.netease.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.Text
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.data.ErrorMapper
import local.salt.netease.ui.model.AlbumDetailUi
import local.salt.netease.ui.model.ArtistDetailUi
import local.salt.netease.ui.model.SongUi

@Composable
fun ArtistDetailScreen(id: Long, repository: BridgeRepository, onBack: () -> Unit,
                       onSong: (SongUi) -> Unit, onMore: (SongUi, Int, List<SongUi>) -> Unit) {
    var detail by remember(id) { mutableStateOf<ArtistDetailUi?>(null) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(id) {
        error = null
        detail = runCatching { repository.artistDetail(id) }.getOrElse {
            error = ErrorMapper.message(it)
            null
        }
    }
    val current = detail
    if (current == null) {
        MessageBlock(title = error ?: "正在读取歌手…", action = "返回", onAction = onBack)
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bridgeFooterInset(112.dp)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row {
                Artwork(current.artist.coverUrl, current.artist.name, 112.dp, 16.dp)
                androidx.compose.foundation.layout.Spacer(Modifier.padding(12.dp))
                Text("${current.artist.name}\n${current.artist.musicSize} 首歌曲 · ${current.artist.albumSize} 张专辑")
            }
        }
        item { SectionTitle("热门歌曲", "返回", onBack) }
        items(current.songs, key = { it.entryId }) { song ->
            SongRow(song = song, onClick = { onSong(song) }, onMore = {
                onMore(song, current.songs.indexOf(song), current.songs)
            })
        }
    }
}

@Composable
fun AlbumDetailScreen(id: Long, repository: BridgeRepository, onBack: () -> Unit,
                      onSong: (SongUi) -> Unit, onMore: (SongUi, Int, List<SongUi>) -> Unit) {
    var detail by remember(id) { mutableStateOf<AlbumDetailUi?>(null) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(id) {
        error = null
        detail = runCatching { repository.albumDetail(id) }.getOrElse {
            error = ErrorMapper.message(it)
            null
        }
    }
    val current = detail
    if (current == null) {
        MessageBlock(title = error ?: "正在读取专辑…", action = "返回", onAction = onBack)
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bridgeFooterInset(112.dp)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row {
                Artwork(current.album.coverUrl, current.album.name, 112.dp, 16.dp)
                androidx.compose.foundation.layout.Spacer(Modifier.padding(12.dp))
                Text("${current.album.name}\n${current.album.artist} · ${current.album.size} 首")
            }
        }
        item { SectionTitle("专辑歌曲", "返回", onBack) }
        items(current.songs, key = { it.entryId }) { song ->
            SongRow(song = song, onClick = { onSong(song) }, onMore = {
                onMore(song, current.songs.indexOf(song), current.songs)
            })
        }
    }
}

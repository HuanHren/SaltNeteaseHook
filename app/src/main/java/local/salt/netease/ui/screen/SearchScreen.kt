@file:OptIn(
    com.moriafly.salt.ui.UnstableSaltUiApi::class,
    androidx.compose.animation.ExperimentalSharedTransitionApi::class,
)

package local.salt.netease.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonAppearance
import com.moriafly.salt.ui.ItemEdit
import com.moriafly.salt.ui.Text
import local.salt.netease.ui.model.SearchType
import local.salt.netease.ui.model.SearchUiState
import local.salt.netease.ui.model.SongUi
import local.salt.netease.ui.model.AlbumUi
import local.salt.netease.ui.model.ArtistUi

@Composable
fun SearchScreen(
    state: SearchUiState,
    onQuery: (String) -> Unit,
    onType: (SearchType) -> Unit,
    onSubmit: () -> Unit,
    onLoadMore: () -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenArtist: (Long) -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onSong: (SongUi) -> Unit,
    onMore: (SongUi, Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            ItemEdit(
                text = state.query,
                onChange = onQuery,
                modifier = Modifier.weight(1f),
                hint = state.defaultKeyword ?: "歌曲、歌词、歌手、专辑或歌单",
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            )
            Button(onClick = onSubmit, text = "搜索", enabled = state.query.isNotBlank())
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(SearchType.entries) { type ->
                Button(
                    onClick = { onType(type) },
                    text = type.label,
                    appearance = if (state.type == type) ButtonAppearance.Filled else ButtonAppearance.Subtle,
                )
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bridgeFooterInset(112.dp)),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.suggestions.isNotEmpty()) {
                item { SectionTitle("搜索建议") }
                items(state.suggestions) { suggestion ->
                    Text(
                        text = suggestion.type?.let { "${suggestion.keyword} · ${it.label}" } ?: suggestion.keyword,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onQuery(suggestion.keyword)
                                val type = suggestion.type
                                if (type != null && type != state.type) {
                                    onType(type)
                                    if (state.submittedQuery.isBlank()) onSubmit()
                                } else {
                                    onSubmit()
                                }
                            }
                            .padding(vertical = 10.dp),
                    )
                }
            }
            if (state.loading && state.result == null) {
                item { LoadingBlock("正在搜索…") }
            }
            state.error?.let { error ->
                item { MessageBlock("搜索暂不可用", error, "重试", onSubmit) }
            }
            val result = state.result
            if (result != null) {
                if (result.songs.isEmpty() && result.playlists.isEmpty() && result.titles.isEmpty()
                    && result.artists.isEmpty() && result.albums.isEmpty() && !state.loading) {
                    item { MessageBlock("没找到相关结果", "换个歌名、歌手或关键词试试") }
                }
                items(result.songs, key = { searchResultKey("song", it.songId) }) { song ->
                    SongRow(song = song, onClick = { onSong(song) },
                        onMore = { onMore(song, result.songs.indexOf(song)) })
                }
                items(result.playlists, key = { searchResultKey("playlist", it.id) }) { playlist ->
                    PlaylistListRow(playlist = playlist, onClick = { onOpenPlaylist(playlist.id) })
                }
                items(result.artists, key = { searchResultKey("artist", it.id) }) { artist ->
                    MetadataCard(
                        title = artist.name,
                        subtitle = "${artist.musicSize} 首歌曲 · ${artist.albumSize} 张专辑",
                        url = artist.coverUrl,
                        onClick = { onOpenArtist(artist.id) },
                    )
                }
                items(result.albums, key = { searchResultKey("album", it.id) }) { album ->
                    MetadataCard(
                        title = album.name,
                        subtitle = "${album.artist} · ${album.size} 首",
                        url = album.coverUrl,
                        onClick = { onOpenAlbum(album.id) },
                    )
                }
                items(result.titles) { title ->
                    Text(text = title, modifier = Modifier.padding(vertical = 12.dp))
                }
                if (result.nextOffset >= 0) {
                    item {
                        Button(
                            onClick = onLoadMore,
                            text = if (state.loadingMore) "正在加载…" else "加载更多",
                            enabled = !state.loadingMore,
                            appearance = ButtonAppearance.Subtle,
                        )
                    }
                }
            } else if (!state.loading) {
                if (state.history.isNotEmpty()) {
                    item { SectionTitle("搜索历史", "清空", onClearHistory) }
                    items(state.history) { keyword ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = keyword,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        onQuery(keyword)
                                        onSubmit()
                                    }
                                    .padding(vertical = 10.dp),
                            )
                            Text(
                                text = "删除",
                                modifier = Modifier
                                    .clickable { onRemoveHistory(keyword) }
                                    .padding(10.dp),
                                color = com.moriafly.salt.ui.SaltTheme.colors.subText,
                            )
                        }
                    }
                }
                if (state.hot.isNotEmpty()) {
                    item { SectionTitle("热搜") }
                    items(state.hot) { keyword ->
                        Text(
                            text = keyword,
                            modifier = Modifier
                                .clickable {
                                    onQuery(keyword)
                                    onSubmit()
                                }
                                .padding(vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataCard(title: String, subtitle: String, url: String?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Artwork(url = url, title = title, size = 64.dp)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(text = title)
            Text(text = subtitle, color = com.moriafly.salt.ui.SaltTheme.colors.subText)
        }
        Spacer(Modifier.weight(1f))
        LineIcon(BridgeIcon.Chevron, tint = com.moriafly.salt.ui.SaltTheme.colors.subText)
    }
}

internal fun searchResultKey(kind: String, id: Long): String = "$kind:$id"

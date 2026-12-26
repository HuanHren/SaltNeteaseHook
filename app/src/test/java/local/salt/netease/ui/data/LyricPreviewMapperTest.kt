package local.salt.netease.ui.data

import local.salt.netease.ncmapi.model.Lyric
import local.salt.netease.ui.model.SongUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricPreviewMapperTest {
    private val song = SongUi(
        entryId = "search:293948:0",
        songId = 293948,
        title = "song",
        artists = "artist",
        album = "album",
        coverUrl = null,
        durationMs = 247_000,
        playable = true,
    )

    @Test fun blankWordTrackCannotHideValidTimedLyrics() {
        val preview = toLyricPreviewUi(song, Lyric(
            songId = song.songId, original = "[00:01]fixture", yrc = "[0,100](0,100,0) ",
        ))
        assertEquals("fixture", preview.lines.single().text)
    }

    @Test
    fun validYrcSurvivesMalformedLrc() {
        val preview = toLyricPreviewUi(song, Lyric(
            songId = song.songId,
            original = "[00:99.00]bad",
            yrc = "[0,100](0,50,0)hello(50,50,0) world",
        ))
        assertNull(preview.error)
        assertEquals("hello world", preview.lines.single().text)
        assertEquals("[0,100](0,50,0)hello(50,50,0) world", preview.yrc)
    }

    @Test
    fun malformedTranslationDoesNotEraseOriginalLrc() {
        val preview = toLyricPreviewUi(song, Lyric(
            songId = song.songId,
            original = "[00:01.000]original",
            translated = "[00:99.00]bad",
        ))
        assertEquals("original", preview.lines.single().text)
        assertEquals("", preview.lines.single().translated)
        assertEquals("[00:99.00]bad", preview.translated)
    }

    @Test
    fun malformedRomanizationDoesNotEraseOriginalLrc() {
        val preview = toLyricPreviewUi(song, Lyric(
            songId = song.songId,
            original = "[00:01.00]original",
            romanized = "[00:99.00]bad",
        ))
        assertEquals("original", preview.lines.single().text)
        assertEquals("", preview.lines.single().romanized)
    }

    @Test
    fun yrcTranslationAndRomanizationReachMergedLines() {
        val preview = toLyricPreviewUi(song, Lyric(
            songId = song.songId,
            yrc = "[0,100](0,100,0)hello",
            yrcTranslated = "[00:00.00]你好",
            yrcRomanized = "[00:00.00]ni hao",
        ))
        assertEquals("hello", preview.lines.single().text)
        assertEquals("你好", preview.lines.single().translated)
        assertEquals("ni hao", preview.lines.single().romanized)
        assertEquals("[00:00.00]你好", preview.yrcTranslated)
        assertEquals("[00:00.00]ni hao", preview.yrcRomanized)
    }
}

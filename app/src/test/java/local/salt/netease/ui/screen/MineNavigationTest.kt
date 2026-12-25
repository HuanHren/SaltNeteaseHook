package local.salt.netease.ui.screen

import local.salt.netease.ncmapi.model.ListeningPeriod
import org.junit.Assert.assertEquals
import org.junit.Test

class MineNavigationTest {
    @Test fun reportBackReturnsToPeriodPickerBeforeHome() {
        val report = MineRoute(MinePage.REPORT, 42L, ListeningPeriod.MONTH)
        assertEquals(MineRoute(MinePage.REPORTS, 42L), report.back())
        assertEquals(MineRoute(), report.back().back())
    }

    @Test fun accountBoundRoutesCannotReopenForDifferentAccountOrLogout() {
        for (page in listOf(MinePage.ACCOUNT, MinePage.REPORTS, MinePage.REPORT)) {
            val route = MineRoute(page, 42L, ListeningPeriod.YEAR.takeIf { page == MinePage.REPORT })
            assertEquals(route, route.validFor(42L))
            assertEquals(MineRoute(), route.validFor(43L))
            assertEquals(MineRoute(), route.validFor(null))
        }
    }

    @Test fun generalSettingsSurviveAccountChange() {
        for (page in listOf(MinePage.PLAYBACK, MinePage.CACHE, MinePage.APPEARANCE, MinePage.CONNECTION)) {
            val route = MineRoute(page)
            assertEquals(route, route.validFor(42L))
            assertEquals(route, route.validFor(null))
        }
    }

    @Test fun incompleteRestoredReportReturnsToPicker() {
        assertEquals(MineRoute(MinePage.REPORTS, 42L), MineRoute(MinePage.REPORT, 42L).validFor(42L))
    }

    @Test fun cacheDetailsReturnToPlaybackBeforeHome() {
        assertEquals(MineRoute(MinePage.PLAYBACK), MineRoute(MinePage.CACHE).back())
        assertEquals(MineRoute(), MineRoute(MinePage.CACHE).back().back())
    }
}

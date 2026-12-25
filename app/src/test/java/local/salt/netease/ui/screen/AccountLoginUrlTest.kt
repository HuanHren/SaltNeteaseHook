package local.salt.netease.ui.screen

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountLoginUrlTest {
    @Test fun acceptsOnlyOfficialHttpsLoginPages() {
        assertTrue(isMusicLoginUrl("https://music.163.com/m/login"))
        assertTrue(isMusicLoginUrl("https://y.music.163.com/m/"))
        for (other in listOf(
            "http://music.163.com/", "https://music.163.com.example.org/",
            "https://music.163.com@invalid.example/", "https://music.163.com:8443/",
            "file:///login.html", "intent://music.163.com/", "",
        )) assertFalse(isMusicLoginUrl(other))
    }
}

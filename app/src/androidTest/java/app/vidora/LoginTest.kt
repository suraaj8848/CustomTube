package app.vidora

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.liskovsoft.googlecommon.service.oauth.YouTubeAccount
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The login must survive everything except signing out. Only made-up accounts, and without internet. */
@RunWith(AndroidJUnit4::class)
class LoginTest {
    private val c = InstrumentationRegistry.getInstrumentation().targetContext
    private val p get() = GlobalPreferences.instance(c)
    private val vault = Class.forName("com.liskovsoft.sharedutils.prefs.Vault")
    private fun forget() = vault.getDeclaredField("sKey").apply { isAccessible = true }.set(null, null)
    private val file get() = File(c.filesDir, "global_prefs/media_service_account_data")
    private val spec = com.liskovsoft.sharedutils.helpers.Helpers.mergeData(0, "Test Person", null, true, "made-up-token", "test@example.com", true, null, null)

    /** Leaves a login behind for starting the app by hand: seed, then start, then look at the You page. */
    @Test fun seed() { p.setMediaServiceAccountData(null); p.setMediaServiceAccountData(spec); forget(); assertEquals(spec, p.mediaServiceAccountData); Log.i("VT", "saved ${file.length()} bytes") }
    @Test fun clear() { file.delete(); File(c.filesDir, "global_prefs").listFiles()?.forEach { Log.i("VT", it.name) } }

    /** A damaged key: the saved login may not be read, but it may not be overwritten or made unreadable for good either. */
    @Test fun keyStoreStumbles() {
        val old = p.oAuth2AccountData; val prefs = c.getSharedPreferences("vault", 0)
        p.setOAuth2AccountData("secret-1"); assertEquals("secret-1", p.oAuth2AccountData); val good = prefs.getString("key", null)!!
        try {
            // Not a key at all, like a key store that answers nonsense for a moment.
            forget(); prefs.edit().putString("key", "AAAA").commit(); assertNull(p.oAuth2AccountData)
            p.setOAuth2AccountData("secret-2"); assertEquals("the key must stay", "AAAA", prefs.getString("key", null))
            forget(); prefs.edit().putString("key", good).commit(); assertEquals("the login is back", "secret-1", p.oAuth2AccountData)
        } finally { forget(); prefs.edit().putString("key", good).commit(); p.setOAuth2AccountData(old ?: "") }
    }
    /** Half a file, or a new one that was never finished, must not count. */
    @Test fun stoppedWhileSaving() {
        val f = File(c.filesDir, "global_prefs/oauth2_account_data"); val old = p.oAuth2AccountData
        try { p.setOAuth2AccountData("secret-3"); File(f.path + ".new").writeText("v1:ha"); assertEquals("secret-3", p.oAuth2AccountData)
            p.setOAuth2AccountData("secret-4"); assertEquals("secret-4", p.oAuth2AccountData); assertFalse(File(f.path + ".new").exists())
        } finally { p.setOAuth2AccountData(old ?: "") }
    }
}

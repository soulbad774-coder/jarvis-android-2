package app.jarvis.android.data

import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** A pasted key with a hidden character used to crash the app when it was checked. */
class KeyHeaderTest {
    private val pasted = "AIzaSyA1234567890abcdefghij​klmnopqrstuv"

    @Test fun okHttpRejectsTheHiddenCharacter() {
        assertThrows(IllegalArgumentException::class.java) {
            Request.Builder().url("https://example.com").header("x-goog-api-key", pasted).build()
        }
    }

    @Test fun checkingSuchAKeyNoLongerThrows() =
        assertEquals(LiveModels.Listed.Http(400), LiveModels.refresh(OkHttpClient(), pasted))
}

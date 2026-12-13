package app.jarvis.android.wake

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakePhraseTest {
    @Test
    fun onlyTheNameIsNotARequest() {
        assertTrue(WakePhrase.onlyThePhrase("hey Jarvis"))
        assertTrue(WakePhrase.onlyThePhrase("hey jarv"))
        assertFalse(WakePhrase.onlyThePhrase("Jarvis go back"))
    }
}

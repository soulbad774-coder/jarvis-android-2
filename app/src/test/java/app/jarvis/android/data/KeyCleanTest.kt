package app.jarvis.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyCleanTest {
    private val key = "AIzaSyA1234567890abcdefghijklmnopqrstuv"

    @Test fun plainKeyStaysTheSame() = assertEquals(key, cleanGeminiKey(key))

    @Test fun lineBreaksAndSpacesGo() = assertEquals(key, cleanGeminiKey("  $key\n"))

    @Test fun zeroWidthSpaceInsideGoes() =
        assertEquals(key, cleanGeminiKey(key.substring(0, 10) + "​" + key.substring(10)))

    @Test fun keyInsideLongerTextIsPickedOut() = assertEquals(key, cleanGeminiKey("API key: $key (Gemini)"))

    @Test fun emptyStaysEmpty() = assertEquals("", cleanGeminiKey(" \n "))

    @Test fun nonAsciiIsNotAKey() = assertNull(cleanGeminiKey("मेरी चाबी"))
}

package app.jarvis.android.ui

import app.jarvis.android.Branding
import org.junit.Assert.assertEquals
import org.junit.Test

class SupportTest {
    @Test
    fun upiLinkHasNoAmountAndIsEncoded() {
        assertEquals(
            "upi://pay?pa=dev%40okaxis&pn=Test%20Name&cu=INR&tn=Support%20${Branding.ASSISTANT_NAME}",
            Support.upiLink(" dev@okaxis ", "Test Name"),
        )
    }
}

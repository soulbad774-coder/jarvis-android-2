package app.jarvis.android.notify

import app.jarvis.android.notify.ScamCheck.Level
import app.jarvis.android.notify.Triage.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScamAndPriorityTest {
    private fun seen(title: String, text: String, pkg: String = "com.whatsapp", app: String = "WhatsApp", category: String = "") =
        Seen(pkg, app, title, text, 0L, false, category)

    @Test
    fun commonIndianScamsAreHigh() {
        listOf(
            "Dear customer your SBI account will be blocked today. Update KYC immediately: http://sbi-kyc-update.xyz/login",
            "This is CBI. A parcel in your name was seized by customs with drugs. You are under digital arrest, pay now",
            "Congratulations! You won a lottery of 25 lakh. Pay processing fee Rs 5000 to claim",
            "Work from home, earn Rs 5000 daily, just like and subscribe videos. Download the app",
            "Accept the collect request to receive your refund, enter your UPI PIN",
        ).forEach { assertEquals(it, Level.High, ScamCheck.assess(it).level) }
    }

    @Test
    fun ordinaryMessagesAreNotFlagged() {
        listOf(
            "Your OTP is 482913. Do not share it with anyone.",
            "Kab aa rahe ho? Dinner ready hai",
            "Meeting moved to 4 pm, see the notes at https://docs.google.com/document/d/abc",
            "Your Swiggy order is arriving in 10 minutes",
            "Mom: call me when free",
        ).forEach { assertTrue(it, ScamCheck.assess(it).level <= Level.Low) }
    }

    @Test
    fun lookAlikeLinksAreCaught() {
        assertTrue(ScamCheck.assess("see http://192.168.4.9/pay").score >= 3)
        assertTrue(ScamCheck.assess("login http://hdfc-secure-login.com/x").score >= 4)
        assertEquals(0, ScamCheck.assess("see https://www.hdfcbank.com/personal").score)
    }

    @Test
    fun triageFlagsScamsEvenFromSavedContactsButNeverRepeatsTheLink() {
        val item = Triage.classify(
            seen("Rahul", "I'm in an accident, lost my phone, this is my new number. Send money via UPI urgently http://bit.ly/zz"),
        )
        assertEquals(Kind.Suspicious, item.kind)
        assertFalse(item.line.contains("bit.ly"))
    }

    @Test
    fun urgentMessagesComeFirstAndAreMarked() {
        val items = Triage.sort(
            listOf(
                seen("Colleague", "lunch tomorrow?"),
                seen("Mom", "Papa is in hospital, call me urgently"),
                seen("Friend", "check this meme"),
            ),
            ownPackage = "app.jarvis.android",
        )
        val summary = Triage.summary(items)
        val lines = summary.lines().filter { it.startsWith("- ") }
        assertTrue(lines.first().startsWith("- URGENT: Mom"))
        assertEquals(1, lines.count { it.contains("URGENT") })
    }

    @Test
    fun repeatedMessagesRaiseTheScore() {
        val one = Priority.score(seen("Ravi", "hello"), sameSender = 1)
        val three = Priority.score(seen("Ravi", "hello"), sameSender = 3)
        assertTrue(three > one)
    }
}

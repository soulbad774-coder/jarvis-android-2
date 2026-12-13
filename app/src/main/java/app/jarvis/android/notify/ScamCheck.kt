package app.jarvis.android.notify

/**
 * Scores a message for the tricks common in India (fake KYC and bank alerts, "digital arrest"
 * calls from "police/CBI/customs", lottery and job lures, UPI "collect" tricks, look-alike
 * links). Each trick adds points; [Result.level] says how loud to be. It reads only the text
 * it is given and never opens a link. Pure and unit-tested.
 */
object ScamCheck {
    enum class Level { None, Low, Medium, High }

    data class Result(val score: Int, val reasons: List<String>) {
        val level: Level get() = when {
            score >= 5 -> Level.High
            score >= 3 -> Level.Medium
            score >= 1 -> Level.Low
            else -> Level.None
        }
    }

    private class Rule(val points: Int, val reason: String, val regex: Regex)

    private fun rule(points: Int, reason: String, pattern: String) = Rule(points, reason, Regex(pattern, RegexOption.IGNORE_CASE))

    private val RULES = listOf(
        rule(2, "pushes you to hurry", """\b(immediately|urgent(ly)?|within \d+ ?(hours?|hrs|minutes?|mins)|last warning|final notice|today only|turant|abhi turant|jaldi)\b"""),
        rule(2, "threatens your account or SIM", """\b(account|a/c|sim|card|upi|wallet)\b.{0,30}\b(blocked|suspended|deactivated|closed|freeze|frozen|expire[sd]?|band ho)\b"""),
        rule(2, "asks for KYC or PAN update", """\b(kyc|pan card|aadhaar|aadhar)\b.{0,40}\b(update|verify|expire|pending|link|suspend)"""),
        rule(2, "claims a prize or lottery", """\b(you (have )?won|lottery|lucky draw|prize|gift card|congratulations)\b"""),
        rule(3, "claims to be police, a court or customs", """\b(cbi|police|customs|narcotics|cyber ?crime|court|rbi|trai|ed officer|digital arrest|arrest warrant)\b"""),
        rule(2, "mentions a held parcel", """\b(parcel|courier|fedex|dhl)\b.{0,40}\b(held|seized|illegal|drugs|customs|returned)"""),
        rule(3, "asks you to send or pay money first", """\b(processing fee|registration fee|refundable|pay (rs|₹|inr)|send (rs|₹|money)|transfer (rs|₹)|advance payment)"""),
        rule(5, "asks you to approve a UPI request to receive money", """\b(collect request|enter (your )?upi pin|accept (the )?request to (receive|get))"""),
        rule(3, "asks for your OTP, PIN or password", """\b(share|send|tell|give|forward)\b.{0,20}\b(otp|pin|cvv|password)\b"""),
        rule(3, "offers easy money for little work", """\b(work from home|part[- ]time job|earn (rs|₹)? ?\d+[,\d]* ?(daily|per day|a day|weekly)|like (and )?subscribe|task based)\b"""),
        rule(2, "wants an app installed", """\b(install|download)\b.{0,30}\b(apk|app|anydesk|teamviewer|quicksupport)\b|\.apk\b"""),
        rule(2, "says a relative is in trouble and needs money", """\b(i'?m|i am) in (trouble|an accident|hospital|jail)\b|\b(new number|lost my phone)\b.{0,60}\b(send|transfer|pay|upi)"""),
    )

    private val SHORTENER = Regex("""https?://(bit\.ly|tinyurl\.com|t\.co|goo\.gl|cutt\.ly|rb\.gy|is\.gd|shorturl\.at|wa\.me/message)/""", RegexOption.IGNORE_CASE)
    private val ODD_TLD = Regex("""https?://[^\s/]+\.(xyz|top|click|icu|cc|vip|buzz|monster|loan|work|support|cfd|sbs)\b""", RegexOption.IGNORE_CASE)
    private val IP_URL = Regex("""https?://\d{1,3}(\.\d{1,3}){3}""")
    private val PUNYCODE = Regex("""xn--""", RegexOption.IGNORE_CASE)
    private val BRAND_IN_ODD_DOMAIN = Regex(
        """https?://[^\s/]*(sbi|hdfc|icici|axis|paytm|phonepe|gpay|npci|incometax|uidai|amazon|flipkart)[^\s/]*[-.](kyc|verify|update|secure|login|claim|reward|offer)[^\s/]*""",
        RegexOption.IGNORE_CASE,
    )
    private val DO_NOT_SHARE = Regex("""\b(do not|don'?t|never) (share|disclose|give)\b""", RegexOption.IGNORE_CASE)

    fun assess(text: String): Result {
        val reasons = mutableListOf<String>()
        var score = 0
        // Genuine bank texts say "do not share your OTP": that sentence is a warning, not a request.
        val body = DO_NOT_SHARE.replace(text, " ")
        for (r in RULES) if (r.regex.containsMatchIn(body)) { score += r.points; reasons += r.reason }
        fun link(points: Int, reason: String, re: Regex) { if (re.containsMatchIn(text)) { score += points; reasons += reason } }
        link(1, "uses a shortened link", SHORTENER)
        link(2, "links to an unusual website ending", ODD_TLD)
        link(3, "links to a bare IP address", IP_URL)
        link(3, "uses a look-alike web address", PUNYCODE)
        link(4, "looks like a fake copy of a bank or brand site", BRAND_IN_ODD_DOMAIN)
        return Result(score, reasons.distinct())
    }
}

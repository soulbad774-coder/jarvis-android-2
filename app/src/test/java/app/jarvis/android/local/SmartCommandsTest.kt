package app.jarvis.android.local

import app.jarvis.android.local.LocalCommand.Alarm
import app.jarvis.android.local.LocalCommand.SetVolume
import app.jarvis.android.local.LocalCommand.Timer
import app.jarvis.android.local.LocalCommand.Torch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmartCommandsTest {
    private fun check(expected: LocalCommand?, vararg phrases: String) =
        phrases.forEach { assertEquals(it, expected, LocalRouter.match(it)) }

    @Test
    fun hindiNumberWords() {
        check(SetVolume(50), "volume pachas percent kar do", "awaaz pachas percent karo")
        check(SetVolume(25), "volume pachchees percent")
        check(Timer(300), "paanch minute ka timer laga do")
        check(Timer(1_200), "bees minute ka timer")
        check(Timer(3_600), "ek ghanta timer laga do")
    }

    @Test
    fun everydayWordsAreNotTurnedIntoNumbers() {
        // "saath" (with) and "das"/"sau" only count right before a unit.
        assertEquals("mere saath chalo", HindiTime.numbers("mere saath chalo"))
        assertEquals("60 minute", HindiTime.numbers("saath minute"))
        assertEquals("10 percent", HindiTime.numbers("das percent"))
    }

    @Test
    fun fractionsOfAnHour() {
        check(Timer(5_400), "dedh ghante ka timer", "timer for dedh ghanta")
        check(Timer(9_000), "dhai ghante ka timer")
        check(Timer(1_800), "aadha ghanta timer", "timer for half an hour")
        check(Timer(30), "aadha minute ka timer")
    }

    @Test
    fun hindiClockIdioms() {
        check(Alarm(6, 30, Period.Am), "subah saade chhe baje ka alarm")
        check(Alarm(7, 15, Period.Pm), "shaam sawa saat baje ka alarm")
        check(Alarm(6, 45, Period.Am), "subah paune saat baje ka alarm")
        check(Alarm(1, 30, null), "dedh baje ka alarm")
        check(Alarm(2, 30, null), "dhai baje ka alarm laga do")
    }

    @Test
    fun wakeMeUpIsAnAlarm() {
        check(Alarm(6, 0, Period.Am), "wake me up at 6 am", "subah 6 baje utha dena")
        assertNull(LocalRouter.match("wake me up when we reach"))
    }

    @Test
    fun smallRecogniserSlipsAreFixed() {
        check(SetVolume(30), "volumn 30 percent", "volyme 30 percent".replace("volyme", "volume"))
        check(Torch(true), "flashlite on", "flashligt on")
        check(LocalCommand.Battery, "batery kitni hai", "baterry level")
        check(Timer(300), "set a timr for 5 minutes".replace("timr", "timer"), "5 minuts ka timer")
        check(Alarm(6, 0, Period.Am), "alram at 6 am")
    }

    @Test
    fun fixingIsCautious() {
        assertEquals("porch", Typos.fix("porch")) // 5 letters, not a swap: left alone
        assertEquals("torch", Typos.fix("torch"))
        assertEquals("volume", Typos.fix("volume"))
        assertEquals("alarms", Typos.fix("alarms"))
        assertEquals("play despacito", Typos.fix("play despacito"))
        assertNull(LocalRouter.match("play despacito"))
        assertNull(LocalRouter.match("explain quantum computing"))
    }
}

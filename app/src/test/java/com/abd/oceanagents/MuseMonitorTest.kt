package com.abd.oceanagents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** منطق v2.1 النقي: تصنيف فحص التسرب وتجدد عدّاد الاستعمال. */
class MuseMonitorTest {

    @Test
    fun classifyOkWhenMatchesBaseline() {
        assertEquals(
            IpCheckResult.OK,
            MuseMonitor.classify("1.2.3.4", "NL", "1.2.3.4", "NL", "9.9.9.9")
        )
    }

    @Test
    fun classifyLeakWhenExitEqualsDirect() {
        assertEquals(
            IpCheckResult.LEAK,
            MuseMonitor.classify("1.2.3.4", "NL", "9.9.9.9", "JO", "9.9.9.9")
        )
    }

    @Test
    fun classifyChangedOnIpOrCountry() {
        assertEquals(
            IpCheckResult.CHANGED,
            MuseMonitor.classify("1.2.3.4", "NL", "5.6.7.8", "NL", "9.9.9.9")
        )
        assertEquals(
            IpCheckResult.CHANGED,
            MuseMonitor.classify("1.2.3.4", "NL", "1.2.3.4", "DE", "9.9.9.9")
        )
    }

    @Test
    fun classifyFailedOnBlankIpAndOkWithoutBaseline() {
        assertEquals(
            IpCheckResult.FAILED,
            MuseMonitor.classify("1.2.3.4", "NL", "", "", "9.9.9.9")
        )
        assertEquals(
            IpCheckResult.OK,
            MuseMonitor.classify("", "", "1.2.3.4", "NL", "9.9.9.9")
        )
    }

    private fun account(
        percent: Int,
        resetAt: Long,
        period: UsagePeriod
    ) = MuseAccount(
        slot = 1, name = "t", useProxy = false, proxyId = "",
        inlineHost = "", inlinePort = 0, inlineUser = "", inlinePass = "",
        lastOpened = 0L, createdAt = 0L,
        usagePercent = percent, usageResetAt = resetAt, usagePeriod = period
    )

    @Test
    fun resetOnceClearsPercentAndTime() {
        val now = 1_000_000L
        val acc = account(90, now - 1, UsagePeriod.ONCE)
        assertTrue(MuseMonitor.applyUsageResetIfDue(acc, now))
        assertEquals(0, acc.usagePercent)
        assertEquals(0L, acc.usageResetAt)
    }

    @Test
    fun resetDailyAdvancesPastNow() {
        val day = 24L * 60L * 60L * 1000L
        val now = 10L * day
        val acc = account(50, now - 3L * day, UsagePeriod.DAILY)
        assertTrue(MuseMonitor.applyUsageResetIfDue(acc, now))
        assertEquals(0, acc.usagePercent)
        assertTrue(acc.usageResetAt > now)
        assertTrue(acc.usageResetAt <= now + day)
    }

    @Test
    fun resetNotDueDoesNothing() {
        val now = 1_000_000L
        val acc = account(50, now + 1000L, UsagePeriod.WEEKLY)
        assertFalse(MuseMonitor.applyUsageResetIfDue(acc, now))
        assertEquals(50, acc.usagePercent)
    }
}

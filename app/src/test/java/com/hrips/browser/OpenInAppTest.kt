package com.hrips.browser

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OpenInAppTest {
    private val url = "https://bank.example/app"
    private val pm = mockk<PackageManager>()
    private val context = mockk<Context>(relaxed = true) {
        every { packageName } returns "com.hrips.browser"
        every { packageManager } returns pm
    }

    private fun handler(pkg: String, host: String? = "bank.example", exported: Boolean = true) = ResolveInfo().apply {
        activityInfo = ActivityInfo().also { it.packageName = pkg; it.exported = exported }
        nonLocalizedLabel = pkg
        filter = IntentFilter(Intent.ACTION_VIEW).apply { host?.let { addDataAuthority(it, null) } }
    }

    @Test fun manualOpenTargetsTheAppThatTheMenuNames() {
        val query = slot<Intent>()
        val flags = slot<PackageManager.ResolveInfoFlags>()
        every { pm.queryIntentActivities(capture(query), capture(flags)) } returns
            listOf(handler("browser", null), handler("com.hrips.browser"), handler("hidden", exported = false), handler("bank.app"))
        val app = PageActions.appFor(context, url)
        assertEquals("bank.app", app?.label)
        assertEquals(url, query.captured.dataString)
        assertTrue(query.captured.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertTrue(flags.captured.value and PackageManager.MATCH_ALL.toLong() != 0L)
        assertTrue(flags.captured.value and PackageManager.MATCH_DEFAULT_ONLY.toLong() != 0L)
        val sent = slot<Intent>()
        every { context.startActivity(capture(sent)) } returns Unit
        PageActions.openInApp(context, url, app)
        assertEquals("bank.app", sent.captured.`package`)
        assertEquals(url, sent.captured.dataString)
        assertNull(sent.captured.component)
    }

    @Test fun staleTargetDoesNotReceiveAnotherPageUrl() {
        val sent = slot<Intent>()
        every { context.startActivity(capture(sent)) } returns Unit
        PageActions.openInApp(context, "https://other.example/", PageActions.AppTarget(url, "bank.app", "Bank", null))
        assertNull(sent.captured.`package`)
        assertTrue(sent.captured.flags and Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER != 0)
    }

    @Test fun uninstalledAppFallsBackToNonBrowserSystemResolution() {
        every { context.startActivity(match { it.`package` == "bank.app" }) } throws ActivityNotFoundException()
        PageActions.openInApp(context, url, PageActions.AppTarget(url, "bank.app", "Bank", null))
        verify(exactly = 1) { context.startActivity(match { it.`package` == null && it.flags and Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER != 0 }) }
    }

    @Test fun doesNotGuessBetweenTwoApps() {
        every { pm.queryIntentActivities(any(), any<PackageManager.ResolveInfoFlags>()) } returns listOf(handler("bank.one"), handler("bank.two"))
        every { pm.resolveActivity(any(), any<Int>()) } returns handler("browser", null)
        assertNull(PageActions.appFor(context, url))
    }

    @Test fun sameSiteClickCanOpenAnAppSpecificRoute() {
        every { pm.queryIntentActivities(any(), any<PackageManager.ResolveInfoFlags>()) } answers {
            if (firstArg<Intent>().dataString == url) listOf(handler("bank.app")) else emptyList()
        }
        val links = ExternalLinks(context)
        assertFalse(links.handle(url, false, "https://bank.example/"))
        assertFalse(links.handle(url, true, null))
        assertTrue(links.handle(url, true, "https://bank.example/"))
        assertEquals("bank.app", links.pending?.intent?.`package`)
        assertEquals(url, links.pending?.fallback)
    }

    @Test fun staysInBrowserIfBothSameSitePagesMatchTheSameApp() {
        every { pm.queryIntentActivities(any(), any<PackageManager.ResolveInfoFlags>()) } returns listOf(handler("bank.app"))
        val links = ExternalLinks(context)
        assertFalse(links.handle(url, true, "https://bank.example/"))
        assertNull(links.pending)
    }
}

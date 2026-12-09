package org.blaykie.nativeapp.update

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class UpdateClientTest {
    private fun release(tag: String = "v1.4.0", draft: Boolean = false, prerelease: Boolean = false) =
        """{"tag_name":"$tag","html_url":"https://github.com/avinashverse6/Blaykie/releases/tag/$tag","name":"Release","published_at":"2026-11-01T00:00:00Z","draft":$draft,"prerelease":$prerelease}"""
    @Test fun numericVersionsAndMalformedTags() {
        assertTrue(isNewer("1.4.0", "1.3.0"))
        assertTrue(isNewer("1.10.0", "1.9.0"))
        assertTrue(isNewer("v1.4.0", "1.3.0"))
        assertTrue(isNewer("1.4.0-beta", "1.3.0"))
        assertFalse(isNewer("1.3.0+build", "1.3.0"))
        assertFalse(isNewer("1.2.9", "1.3.0"))
        for (tag in listOf("v1.4", "1.4.x", "", "1.2.3.4", "v-1.2.3", "999999999999999999999.0.0")) assertNull(parseVersion(tag))
    }
    @Test fun throttleAndSkip() {
        assertTrue(automaticCheckDue(true, 0, 100))
        assertFalse(automaticCheckDue(false, 0, 100))
        assertFalse(automaticCheckDue(true, 100, 100 + UPDATE_INTERVAL - 1))
        assertTrue(automaticCheckDue(true, 100, 100 + UPDATE_INTERVAL))
        assertFalse(shouldShowVersion("1.4.0", "1.3.0", "1.4.0"))
        assertFalse(shouldShowVersion("1.3.9", "1.3.0", "1.4.0"))
        assertTrue(shouldShowVersion("1.5.0", "1.3.0", "1.4.0"))
    }
    @Test fun releaseValidationAndUrls() {
        assertEquals("1.4.0", parseRelease(release())?.version)
        assertNull(parseRelease(release(draft = true)))
        assertNull(parseRelease(release(prerelease = true)))
        assertNull(parseRelease("{bad"))
        assertEquals(RELEASES_URL, safeReleaseUrl("https://evil.example/"))
        assertEquals(RELEASES_URL, safeReleaseUrl("https://github.com/avinashverse6/Blaykie/releases.evil"))
        assertEquals("${RELEASE_URL_PREFIX}tag/v1.4.0", safeReleaseUrl("${RELEASE_URL_PREFIX}tag/v1.4.0"))
    }
    @Test fun requestsContainOnlyRequiredHeadersAndErrorsAreSilent() {
        MockWebServer().use { server ->
            server.start()
            val logged = mutableListOf<Int>()
            val client = UpdateClient(server.url("/latest").toString(), statusLog = { logged.add(it) })
            server.enqueue(MockResponse().setBody(release()))
            assertEquals("1.4.0", client.fetch()?.version)
            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("application/vnd.github+json", request.getHeader("Accept"))
            assertEquals("2022-11-28", request.getHeader("X-GitHub-Api-Version"))
            assertNull(request.getHeader("Cookie")); assertNull(request.getHeader("Authorization"))
            for (code in listOf(404, 403, 429, 500)) {
                server.enqueue(MockResponse().setResponseCode(code))
                assertNull(client.fetch()); server.takeRequest()
            }
            assertEquals(listOf(200, 404, 403, 429, 500), logged)
        }
    }
    @Test fun checkNowIgnoresThrottleAndReportsResults() {
        assertTrue(shouldStartCheck(true, false, 100, 101))
        assertFalse(shouldStartCheck(false, false, 0, 100))
        assertFalse(shouldStartCheck(false, true, 100, 101))
        assertEquals("Couldn't check right now", checkNowMessage(null, "1.3.0"))
        assertEquals("You're up to date", checkNowMessage(parseRelease(release("v1.3.0")), "1.3.0"))
        assertEquals("Update available: 1.4.0", checkNowMessage(parseRelease(release()), "1.3.0"))
    }
    @Test fun disabledAutomaticCheckSendsNoRequest() {
        MockWebServer().use { server ->
            server.start()
            val client = UpdateClient(server.url("/").toString())
            if (shouldStartCheck(false, false, 0, 100)) client.fetch()
            assertEquals(0, server.requestCount)
        }
    }
    @Test fun timeoutShowsNothing() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody(release()).setBodyDelay(500, TimeUnit.MILLISECONDS))
            val client = OkHttpClient.Builder().readTimeout(50, TimeUnit.MILLISECONDS).build()
            assertNull(UpdateClient(server.url("/").toString(), client).fetch())
        }
    }
}

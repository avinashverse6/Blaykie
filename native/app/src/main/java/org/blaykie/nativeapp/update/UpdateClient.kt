package org.blaykie.nativeapp.update

import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.io.IOException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import org.blaykie.nativeapp.zotero.blaykieUserAgent

internal const val LATEST_RELEASE_URL = "https://api.github.com/repos/avinashverse6/Blaykie/releases/latest"
internal const val RELEASES_URL = "https://github.com/avinashverse6/Blaykie/releases"
internal const val RELEASE_URL_PREFIX = "$RELEASES_URL/"
internal const val UPDATE_INTERVAL = 24L * 60 * 60 * 1000

internal data class Version(val major: Long, val minor: Long, val patch: Long) : Comparable<Version> {
    override fun compareTo(other: Version): Int = compareValuesBy(this, other, Version::major, Version::minor, Version::patch)
    override fun toString(): String = "$major.$minor.$patch"
}
internal fun parseVersion(value: String): Version? {
    val core = value.removePrefix("v").substringBefore('-').substringBefore('+')
    val match = Regex("^([0-9]+)\\.([0-9]+)\\.([0-9]+)$").matchEntire(core) ?: return null
    val parts = match.groupValues.drop(1).map { it.toLongOrNull() ?: return null }
    return Version(parts[0], parts[1], parts[2])
}
internal fun isNewer(candidate: String, current: String): Boolean =
    parseVersion(candidate)?.let { a -> parseVersion(current)?.let { a > it } } ?: false
internal fun shouldShowVersion(candidate: String?, current: String, skipped: String?): Boolean =
    candidate != null && isNewer(candidate, current) && (skipped == null || isNewer(candidate, skipped) || parseVersion(skipped) == null)
internal fun automaticCheckDue(enabled: Boolean, lastCheck: Long, now: Long): Boolean =
    enabled && (lastCheck <= 0 || (now >= lastCheck && now - lastCheck >= UPDATE_INTERVAL))
internal fun safeReleaseUrl(value: String?): String = if (value != null && value.startsWith(RELEASE_URL_PREFIX)) value else RELEASES_URL

internal data class ReleaseInfo(val version: String, val url: String, val name: String, val publishedAt: String)
internal data class UpdatePreferences(
    val automatic: Boolean = true, val lastCheck: Long = 0, val version: String? = null,
    val url: String? = null, val skippedVersion: String? = null, val laterAt: Long = 0,
)
internal fun parseRelease(body: String): ReleaseInfo? { return try {
    val json = Json.parseToJsonElement(body) as? JsonObject ?: return null
    fun string(key: String) = (json[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    if ((json["draft"] as? JsonPrimitive)?.booleanOrNull != false || (json["prerelease"] as? JsonPrimitive)?.booleanOrNull != false) return null
    val version = parseVersion(string("tag_name") ?: return null) ?: return null
    val name = if (json["name"] == JsonNull) "" else string("name") ?: return null
    ReleaseInfo(version.toString(), string("html_url") ?: return null, name, string("published_at") ?: return null)
} catch (_: Exception) { null } }
internal fun shouldStartCheck(manual: Boolean, enabled: Boolean, last: Long, now: Long): Boolean =
    manual || automaticCheckDue(enabled, last, now)
internal fun checkNowMessage(release: ReleaseInfo?, current: String): String = when {
    release == null -> "Couldn't check right now"
    isNewer(release.version, current) -> "Update available: ${release.version}"
    else -> "You're up to date"
}

internal class UpdateClient(
    private val url: String = LATEST_RELEASE_URL,
    private val client: OkHttpClient = OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS).build(),
    private val statusLog: (Int) -> Unit = {},
) {
    @Volatile private var active: Call? = null
    fun cancel() { active?.cancel() }
    private fun request(): Request = Request.Builder().url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", blaykieUserAgent()).get().build()
    fun fetch(): ReleaseInfo? {
        val call = client.newCall(request())
        active = call
        return try {
            call.execute().use { response ->
                statusLog(response.code)
                if (!response.isSuccessful) null else response.body?.string()?.let(::parseRelease)
            }
        } catch (_: Exception) { null } finally { if (active === call) active = null }
    }
    suspend fun fetchCancellable(): ReleaseInfo? = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (continuation.isActive) continuation.resume(null) }
            override fun onResponse(call: Call, response: Response) {
                val result = response.use {
                    statusLog(it.code)
                    if (!it.isSuccessful) null else runCatching { it.body?.string()?.let(::parseRelease) }.getOrNull()
                }
                if (continuation.isActive) continuation.resume(result)
            }
        })
    }
}

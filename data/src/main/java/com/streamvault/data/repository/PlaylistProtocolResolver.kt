package com.streamvault.data.repository

import com.streamvault.data.remote.http.buildCatalogRequestProfile
import com.streamvault.data.remote.http.buildGenericProviderRequestProfile
import com.streamvault.data.remote.http.useCancellableResponse
import com.streamvault.data.remote.http.withRequestProfile
import com.streamvault.data.util.UrlSecurityPolicy
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** Resolves the one explicit playlist refusal before any provider or catalog is committed. */
class PlaylistProtocolResolver @Inject constructor(client: OkHttpClient) {
    private val probeClient = client.newBuilder()
        .followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(20, TimeUnit.SECONDS).build()

    data class Credentials(val serverUrl: String, val username: String, val password: String) {
        // Credentials must never enter diagnostic output.
        override fun toString() = "Credentials(<redacted>)"
    }

    suspend fun resolve(url: String, userAgent: String, headers: String): Credentials? {
        val candidate = parse(url) ?: return null
        val profile = buildGenericProviderRequestProfile("playlist-protocol", userAgent, headers)
            .mergedWithDefaults(buildCatalogRequestProfile("playlist-protocol"))
        val request = Request.Builder().url(url).build().withRequestProfile(profile)
        return try {
            probeClient.newCall(request).useCancellableResponse { response ->
                if (response.code == 884 && response.request.url == request.url) candidate else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Ordinary import owns error reporting; never infer a protocol from a network error.
            null
        }
    }

    companion object {
        internal fun parse(source: String): Credentials? {
            if (UrlSecurityPolicy.validatePlaylistSourceUrl(source) != null) return null
            val url = source.toHttpUrlOrNull() ?: return null
            if (!url.encodedPath.endsWith("/get.php") || url.fragment != null ||
                url.username.isNotEmpty() || url.password.isNotEmpty()) return null
            val username = url.queryParameterValues("username").singleOrNull()?.takeIf { it.isNotBlank() } ?: return null
            val password = url.queryParameterValues("password").singleOrNull()?.takeIf { it.isNotBlank() } ?: return null
            val server = url.newBuilder().encodedPath(url.encodedPath.removeSuffix("/get.php").ifEmpty { "/" })
                .query(null).fragment(null).build().toString().removeSuffix("/")
            if (UrlSecurityPolicy.validateXtreamServerUrl(server) != null) return null
            return Credentials(server, username, password)
        }
    }
}

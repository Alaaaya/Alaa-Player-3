package com.streamvault.feature.provider.panel

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Raw RPC reply: HTTP status plus body text. */
data class PanelHttpReply(val httpStatus: Int, val body: String, val retryAfterSeconds: Long? = null)

interface PanelTransport {
    fun call(function: String, body: String): PanelHttpReply
}

/** Fixed HTTPS origin, two allowlisted RPCs, no redirects, bounded request and response. */
class HttpsPanelTransport(
    private val baseUrl: String,
    private val anonKey: String
) : PanelTransport {
    override fun call(function: String, body: String): PanelHttpReply {
        require(function in ALLOWED) { "RPC not allowed" }
        require(baseUrl == PanelDefaults.BASE_URL) { "Unexpected panel origin" }
        require(body.length <= MAX_REQUEST) { "Request too large" }
        val conn = URL("$baseUrl/rest/v1/rpc/$function").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.doOutput = true
            conn.setRequestProperty("apikey", anonKey)
            conn.setRequestProperty("Authorization", "Bearer $anonKey")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { readBounded(it) }.orEmpty()
            val retry = conn.getHeaderField("Retry-After")?.toLongOrNull()
            return PanelHttpReply(code, text, retry)
        } finally {
            conn.disconnect()
        }
    }

    private fun readBounded(input: java.io.InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_RESPONSE) throw java.io.IOException("Response too large")
        }
        return out.toString(Charsets.UTF_8.name())
    }

    companion object {
        const val MAX_REQUEST = 4096
        const val MAX_RESPONSE = 512 * 1024
        val ALLOWED = setOf("register_device_v2", "get_device_config_v2")
    }
}

sealed class PanelResult {
    data class Config(val config: PanelConfig) : PanelResult()
    /** Network or server trouble. Never a reason to touch local providers. */
    data class Unavailable(val retryAfterSeconds: Long? = null) : PanelResult()
}

/** Talks the secure device protocol (v2). Blocking: call off the UI thread. */
class PanelClient(private val transport: PanelTransport, private val model: String) {

    fun register(identity: PanelIdentity): PanelResult {
        val body = buildJsonObject {
            put("p_device_code", identity.code)
            put("p_device_token", identity.token)
            put("p_app_type", APP_TYPE)
            put("p_model", model.take(120))
        }.toString()
        return run("register_device_v2", body)
    }

    fun fetchConfig(identity: PanelIdentity): PanelResult {
        val body = buildJsonObject {
            put("p_device_code", identity.code)
            put("p_device_token", identity.token)
        }.toString()
        return run("get_device_config_v2", body)
    }

    private fun run(function: String, body: String): PanelResult {
        val reply = try {
            transport.call(function, body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return PanelResult.Unavailable()
        }
        return when {
            reply.httpStatus == 401 || reply.httpStatus == 403 ->
                PanelResult.Config(PanelConfig(PanelStatus.UNAUTHORIZED, null, null, null, emptyList()))
            reply.httpStatus == 429 -> PanelResult.Unavailable(reply.retryAfterSeconds?.coerceIn(5, 86400))
            reply.httpStatus !in 200..299 -> PanelResult.Unavailable()
            else -> try {
                val cfg = PanelConfigParser.parse(reply.body)
                if (cfg.status == PanelStatus.RATE_LIMITED || cfg.status == PanelStatus.UNKNOWN) {
                    PanelResult.Unavailable(cfg.retryAfterSeconds?.coerceIn(5, 86400))
                } else {
                    PanelResult.Config(cfg)
                }
            } catch (e: PanelParseException) {
                PanelResult.Unavailable()
            }
        }
    }

    companion object {
        /** Existing backend app type; the backend is not modified by this app. */
        const val APP_TYPE = "alaa_player"
    }
}

package com.streamvault.feature.provider.panel

import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class PanelProtocolTest {
    private val identity = PanelIdentity.fromAndroidId("1234567890abcdef")!!

    @Test fun stableIdentityNormalizesAndroidIdAndIsAppScoped() {
        val second = PanelIdentity.fromAndroidId(" 1234567890ABCDEF ")!!
        assertEquals(identity.code, second.code)
        assertEquals(identity.token, second.token)
        assertTrue(PanelIdentity.isValid(identity.code, identity.token))
        assertNotEquals(identity.code, PanelIdentity.fromAndroidId("2234567890abcdef")!!.code)
        fun hash(domain: String) = MessageDigest.getInstance("SHA-256")
            .digest("$domain\u00001234567890abcdef".toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        assertEquals(hash("com.alaa.player3.panel.code.v1").take(12).uppercase(), identity.code)
        assertEquals(hash("com.alaa.player3.panel.token.v1"), identity.token)
        assertNotEquals(hash("com.alaa.player2.panel.token.v1"), identity.token)
        assertNotEquals(hash("com.alaa.universe.panel.token.v1"), identity.token)
        assertFalse(identity.toString().contains(identity.token))
        assertEquals(14, identity.displayCode().length)
    }

    @Test fun invalidAndroidIdsRequireInstallationLocalFallback() {
        listOf(null, "", " ", "9774d56d682e549c", "0000000000000000", "hello", "1234567890abcdef0")
            .forEach { assertNull(PanelIdentity.fromAndroidId(it)) }
        val a = PanelIdentity.random()
        val b = PanelIdentity.random()
        assertTrue(PanelIdentity.isValid(a.code, a.token))
        assertNotEquals(a.token, b.token)
        assertFalse(PanelIdentity.isValid(a.code.lowercase(), a.token))
        assertFalse(PanelIdentity.isValid(a.code, "bad"))
        assertFalse(PanelState(code = a.code, token = a.token).toString().contains(a.token))
    }

    @Test fun v2RequestsUseOnlyAllowedAppTypeAndSameIdentity() {
        val calls = mutableListOf<Pair<String, String>>()
        val client = PanelClient(object : PanelTransport {
            override fun call(function: String, body: String): PanelHttpReply {
                calls += function to body
                return PanelHttpReply(200, """{"status":"registered","device_code":"${identity.code}","app_type":"alaa_player"}""")
            }
        }, "Alaa Player 3 / Model")
        val registered = client.register(identity) as PanelResult.Config
        assertEquals(PanelStatus.REGISTERED, registered.config.status)
        assertTrue(registered.config.matches(identity))
        client.fetchConfig(identity)
        assertEquals(listOf("register_device_v2", "get_device_config_v2"), calls.map { it.first })
        val register = Json.parseToJsonElement(calls[0].second).jsonObject
        val fetch = Json.parseToJsonElement(calls[1].second).jsonObject
        assertEquals(setOf("p_device_code", "p_device_token", "p_app_type", "p_model"), register.keys)
        assertEquals("alaa_player", register["p_app_type"]!!.jsonPrimitive.content)
        assertEquals("Alaa Player 3 / Model", register["p_model"]!!.jsonPrimitive.content)
        assertEquals(setOf("p_device_code", "p_device_token"), fetch.keys)
        for (key in fetch.keys) assertEquals(register[key], fetch[key])
        assertEquals(identity.token, fetch["p_device_token"]!!.jsonPrimitive.content)
    }

    @Test fun deniedHttpStatusIsAuthoritativeButErrorsAndLimitsAreNot() {
        fun result(reply: PanelHttpReply) = PanelClient(object : PanelTransport {
            override fun call(function: String, body: String) = reply
        }, "Alaa Player 3").fetchConfig(identity)
        for (code in listOf(401, 403)) {
            assertEquals(PanelStatus.UNAUTHORIZED, (result(PanelHttpReply(code, "")) as PanelResult.Config).config.status)
        }
        for (reply in listOf(PanelHttpReply(500, ""), PanelHttpReply(302, ""),
                PanelHttpReply(200, "[]"), PanelHttpReply(200, "{}"))) {
            assertTrue(result(reply) is PanelResult.Unavailable)
        }
        assertEquals(86400L, (result(PanelHttpReply(429, "", Long.MAX_VALUE)) as PanelResult.Unavailable).retryAfterSeconds)
        assertEquals(5L, (result(PanelHttpReply(429, "", -20)) as PanelResult.Unavailable).retryAfterSeconds)
        assertEquals(3600L, (result(PanelHttpReply(429, "", 3600)) as PanelResult.Unavailable).retryAfterSeconds)
        assertEquals(3600L, (result(PanelHttpReply(200, """{"status":"rate_limited","retry_after":3600}""")) as PanelResult.Unavailable).retryAfterSeconds)
        assertEquals(86400L, (result(PanelHttpReply(200, """{"status":"rate_limited","retry_after":999999}""")) as PanelResult.Unavailable).retryAfterSeconds)
    }

    @Test fun transportFailureIsRetryableAndCancellationPropagates() {
        val unavailable = PanelClient(object : PanelTransport {
            override fun call(function: String, body: String): PanelHttpReply = throw java.io.IOException()
        }, "model").register(identity)
        assertTrue(unavailable is PanelResult.Unavailable)
        try {
            PanelClient(object : PanelTransport {
                override fun call(function: String, body: String): PanelHttpReply = throw CancellationException()
            }, "model").register(identity)
            fail("Cancellation swallowed")
        } catch (_: CancellationException) { }
    }

    @Test fun fixedOriginAndRpcAllowlistRejectBeforeNetwork() {
        for (function in listOf("register_device", "bind_device_recovery_v1", "../../anything")) {
            try { HttpsPanelTransport(PanelDefaults.BASE_URL, "public").call(function, "{}"); fail() }
            catch (_: IllegalArgumentException) { }
        }
        for (origin in listOf("http://example.invalid", "https://example.invalid", PanelDefaults.BASE_URL + "/")) {
            try { HttpsPanelTransport(origin, "public").call("register_device_v2", "{}"); fail() }
            catch (_: IllegalArgumentException) { }
        }
        try {
            HttpsPanelTransport(PanelDefaults.BASE_URL, "public").call("register_device_v2", "x".repeat(4097)); fail()
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun parserRecognizesAllStatesAndRequiresActiveArray() {
        for (status in PanelStatus.entries.filter { it != PanelStatus.UNKNOWN }) {
            val parsed = PanelConfigParser.parse("""{"status":"${status.name.lowercase()}","playlists":[]}""")
            assertEquals(status, parsed.status)
        }
        for (bad in listOf("", "[]", "null", """{"status":"active"}""", """{"status":"active","playlists":{}}""")) {
            try { PanelConfigParser.parse(bad); fail("Accepted malformed response") }
            catch (_: PanelParseException) { }
        }
    }

    @Test fun malformedAssignmentsProtectPreviouslyMappedIdsWithoutImportingThem() {
        val config = PanelConfigParser.parse("""{"status":"active","playlists":[
            {"id":"unknown","type":"new-format"}, {"id":"broken","type":"m3u"},
            {"id":"good","type":"m3u","url":"https://example.invalid/list"},
            {"id":"good","type":"m3u","url":"https://example.invalid/other"}, null, {}]}""")
        assertEquals(setOf("unknown", "broken", "good"), config.assignedPlaylistIds)
        assertEquals(2, config.playlists.size)
        assertFalse(config.playlists.first().isUsable)
        val actions = planPanelSync(config.playlists, listOf(PanelMapping("unknown", 7, "old")), setOf(7), config.assignedPlaylistIds)
        assertEquals(1, actions.size)
        assertTrue(actions.single() is PanelSyncAction.Add)
    }

    @Test fun expiryParsesOffsetsFractionsAndRejectsMalformed() {
        fun cfg(expiry: String?) = PanelConfig(PanelStatus.ACTIVE, identity.code, expiry, null, emptyList(), "alaa_player")
        val now = java.time.Instant.parse("2026-12-06T05:00:00Z").toEpochMilli()
        assertFalse(cfg(null).expired(now))
        assertFalse(cfg("2026-12-06T06:01:00+01:00").expired(now))
        assertTrue(cfg("2026-12-06T06:00:00+01:00").expired(now))
        assertTrue(cfg("2026-12-06T04:59:59.999Z").expired(now))
        assertTrue(cfg("garbage").expired(now))
        assertTrue(PanelConfigParser.parse("""{"status":"active","expires_at":{},"playlists":[]}""").expired(now))
    }
}

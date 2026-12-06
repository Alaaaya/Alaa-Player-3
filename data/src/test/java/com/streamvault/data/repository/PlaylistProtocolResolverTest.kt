package com.streamvault.data.repository

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Test

class PlaylistProtocolResolverTest {
    @Test fun `parses unique encoded credentials and retains nested origin path`() {
        val parsed = PlaylistProtocolResolver.parse("https://example.test:8443/iptv/get.php?username=a%2Bb&password=c%26d")
        assertThat(parsed?.serverUrl).isEqualTo("https://example.test:8443/iptv")
        assertThat(parsed?.username).isEqualTo("a+b")
        assertThat(parsed?.password).isEqualTo("c&d")
        assertThat(parsed.toString()).doesNotContain("c&d")
    }

    @Test fun `rejects ambiguous blank missing and unrelated sources`() {
        listOf(
            "get.php?username=a&username=b&password=c",
            "get.php?username=a&%75sername=b&password=c",
            "get.php?username=&password=c",
            "get.php?username=a&password=%20",
            "get.php?username=a",
            "playlist.m3u?username=a&password=b",
            "get.php/extra?username=a&password=b",
            "get.php?username=a&password=b#fragment"
        ).forEach { suffix ->
            assertThat(PlaylistProtocolResolver.parse("https://example.test/$suffix")).isNull()
        }
        assertThat(PlaylistProtocolResolver.parse("https://user:pass@example.test/get.php?username=a&password=b")).isNull()
    }

    @Test fun `only 884 resolves and probe uses catalog identity`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val resolver = PlaylistProtocolResolver(OkHttpClient())
            for (status in listOf(884, 401, 403, 404, 500, 200)) {
                server.enqueue(MockResponse().setResponseCode(status).setBody("not consumed"))
                val result = resolver.resolve(server.url("/get.php?username=a&password=b").toString(), "", "")
                assertThat(result != null).isEqualTo(status == 884)
                assertThat(server.takeRequest().getHeader("User-Agent")).isEqualTo("VLC/3.0.21 LibVLC/3.0.21")
            }
            assertThat(server.requestCount).isEqualTo(6)
        } finally { server.shutdown() }
    }

    @Test fun `redirect never forwards credentials or triggers fallback`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "https://other.test/get.php?username=a&password=b"))
            val result = PlaylistProtocolResolver(OkHttpClient()).resolve(
                server.url("/get.php?username=a&password=b").toString(), "", ""
            )
            assertThat(result).isNull()
            assertThat(server.requestCount).isEqualTo(1)
        } finally { server.shutdown() }
    }

    @Test fun `ordinary playlists are not probed`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val result = PlaylistProtocolResolver(OkHttpClient()).resolve(server.url("/list.m3u").toString(), "", "")
            assertThat(result).isNull()
            assertThat(server.requestCount).isEqualTo(0)
        } finally { server.shutdown() }
    }
}

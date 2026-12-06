package com.streamvault.app.update

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@RunWith(RobolectricTestRunner::class)
class GitHubReleaseCheckerTest {
    @Test
    fun parseReleaseAssetSha256DigestAcceptsGitHubDigestShape() {
        val digest = "sha256:ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789"

        assertThat(parseReleaseAssetSha256Digest(digest))
            .isEqualTo("abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789")
    }

    @Test
    fun parseReleaseAssetSha256DigestRejectsUnsupportedDigest() {
        assertThat(parseReleaseAssetSha256Digest("sha1:abcdef")).isNull()
        assertThat(parseReleaseAssetSha256Digest("sha256:not-a-hash")).isNull()
        assertThat(parseReleaseAssetSha256Digest("")).isNull()
    }

    @Test
    fun `http failures are returned as errors`() = kotlinx.coroutines.test.runTest {
        val client = mock<OkHttpClient>()
        val call = mock<Call>()
        val response = mock<Response>()
        whenever(client.newCall(any())).thenReturn(call)
        whenever(call.execute()).thenReturn(response)
        whenever(response.isSuccessful).thenReturn(false)
        whenever(response.code).thenReturn(429)

        val result = officialChecker(client).fetchLatestRelease()

        assertThat(result).isInstanceOf(com.streamvault.domain.model.Result.Error::class.java)
        assertThat((result as com.streamvault.domain.model.Result.Error).message).contains("429")
    }

    @Test
    fun `malformed successful response is returned as an error`() = kotlinx.coroutines.test.runTest {
        val client = mock<OkHttpClient>()
        val call = mock<Call>()
        val response = mock<Response>()
        val body = mock<ResponseBody>()
        whenever(client.newCall(any())).thenReturn(call)
        whenever(call.execute()).thenReturn(response)
        whenever(response.isSuccessful).thenReturn(true)
        whenever(response.body).thenReturn(body)
        whenever(body.contentLength()).thenReturn(-1L)
        whenever(body.contentType()).thenReturn(null)
        whenever(body.byteStream()).thenReturn(ByteArrayInputStream("{not-json".toByteArray()))

        val result = officialChecker(client).fetchLatestRelease()

        assertThat(result).isInstanceOf(com.streamvault.domain.model.Result.Error::class.java)
        assertThat((result as com.streamvault.domain.model.Result.Error).message)
            .contains("Update check failed")
    }

    private fun officialChecker(client: OkHttpClient) =
        GitHubReleaseChecker(client, RuntimeEnvironment.getApplication()).also {
            it.applicationIdOverride = "com.streamvault.app"
        }

    @Test
    fun `upstream eligibility accepts official ids and variants only`() {
        val official = "com.streamvault.app"
        assertThat(isUpstreamUpdateEligible("com.streamvault.app", official)).isTrue()
        assertThat(isUpstreamUpdateEligible("com.streamvault.app.debug", official)).isTrue()
        assertThat(isUpstreamUpdateEligible("com.streamvault.app.beta", official)).isTrue()
        assertThat(isUpstreamUpdateEligible("com.alaa.player3", official)).isFalse()
        assertThat(isUpstreamUpdateEligible("com.alaa.player3.debug", official)).isFalse()
    }

    @Test
    fun `fork build makes no http calls and returns an error`() = kotlinx.coroutines.test.runTest {
        val client = mock<OkHttpClient>()
        val checker = GitHubReleaseChecker(client, RuntimeEnvironment.getApplication())
        checker.applicationIdOverride = "com.alaa.player3"

        val result = checker.fetchLatestRelease()

        assertThat(result).isInstanceOf(com.streamvault.domain.model.Result.Error::class.java)
        org.mockito.kotlin.verifyNoInteractions(client)
    }
}

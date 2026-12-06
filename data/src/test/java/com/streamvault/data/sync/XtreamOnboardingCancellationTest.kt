package com.streamvault.data.sync

import com.google.common.truth.Truth.assertThat
import com.streamvault.data.local.entity.XtreamLiveOnboardingStateEntity
import org.junit.Test

class XtreamOnboardingCancellationTest {
    @Test fun `cancel after live completion preserves usable live state`() {
        val state = XtreamLiveOnboardingStateEntity(1, phase = "COMPLETED", acceptedRowCount = 927, completedAt = 8)
        assertThat(onboardingAfterCancellation(state, 927, 10)).isEqualTo(state)
    }
    @Test fun `cancel during fetching clears unfinished staging not ready channels`() {
        val state = XtreamLiveOnboardingStateEntity(1, phase = "FETCHING", acceptedRowCount = 100, stagedFlushCount = 1, stagedSessionId = 4, sealedSessionId = 4)
        val result = onboardingAfterCancellation(state, 0, 10)
        assertThat(result.phase).isEqualTo("CANCELLED")
        assertThat(result.acceptedRowCount).isEqualTo(0)
        assertThat(result.stagedSessionId).isNull()
        assertThat(result.sealedSessionId).isNull()
        assertThat(result.completedAt).isEqualTo(10)
    }
    @Test fun `cancel immediately after activation records committed live completion`() {
        val state = XtreamLiveOnboardingStateEntity(1, phase = "COMMITTING", acceptedRowCount = 927, stagedFlushCount = 10, stagedSessionId = 4)
        val result = onboardingAfterCancellation(state, 927, 10)
        assertThat(result.phase).isEqualTo("COMPLETED")
        assertThat(result.acceptedRowCount).isEqualTo(927)
        assertThat(result.lastError).isNull()
        assertThat(result.stagedSessionId).isNull()
    }
}

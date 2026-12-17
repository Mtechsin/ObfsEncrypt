package com.obfs.encrypt.services

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BatchProgressTest {
    @Test fun tenThousandCompletionsPublishOnlyVisibleChanges() {
        var previous = 0f
        var published = 0
        for (index in 1..10_000) {
            val next = index / 10_000f
            if (shouldPublishProgress(previous, next)) {
                previous = next
                published++
            }
        }
        assertEquals(100, published)
        assertEquals(1f, previous, 0f)
        assertFalse(shouldPublishProgress(previous, 1f))
        assertFalse(shouldPublishProgress(previous, 0.9f))
    }
}

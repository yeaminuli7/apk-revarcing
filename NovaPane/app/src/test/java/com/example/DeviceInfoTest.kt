package com.example

import com.example.data.HeapUsage
import com.example.data.MemoryUsage
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceInfoTest {
    @Test
    fun memoryUsageDerivesUsedFreeAndPercentage() {
        val usage = MemoryUsage(totalBytes = 8_000L, availableBytes = 3_000L)

        assertEquals(5_000L, usage.usedBytes)
        assertEquals(3_000L, usage.freeBytes)
        assertEquals(62.5f, usage.usedPercent, 0.001f)
    }

    @Test
    fun memoryUsageDoesNotReportNegativeValues() {
        val usage = MemoryUsage(totalBytes = 1_000L, availableBytes = 1_500L)

        assertEquals(0L, usage.usedBytes)
        assertEquals(1_500L, usage.freeBytes)
        assertEquals(0f, usage.usedPercent, 0.001f)
    }

    @Test
    fun heapUsageSeparatesAllocatedFreeAndUsed() {
        val usage = HeapUsage(allocatedBytes = 4_000L, freeBytes = 1_000L, maxBytes = 8_000L)

        assertEquals(3_000L, usage.usedBytes)
        assertEquals(1_000L, usage.freeBytes)
        assertEquals(8_000L, usage.maxBytes)
    }
}

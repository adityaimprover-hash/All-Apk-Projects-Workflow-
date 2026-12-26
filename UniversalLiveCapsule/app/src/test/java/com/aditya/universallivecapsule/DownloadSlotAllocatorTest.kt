package com.aditya.universallivecapsule

import com.aditya.universallivecapsule.engine.DownloadSlotAllocator
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadSlotAllocatorTest {

    @Test
    fun assignsStableNumbersToSimultaneousDownloadsWithoutMixing() {
        val allocator = DownloadSlotAllocator()
        val s1 = allocator.getOrAssignSlot("chrome:1")
        val s2 = allocator.getOrAssignSlot("telegram:2")
        val s3 = allocator.getOrAssignSlot("playstore:3")

        assertEquals(1, s1)
        assertEquals(2, s2)
        assertEquals(3, s3)
        assertEquals(2, allocator.getOrAssignSlot("telegram:2"))

        allocator.releaseSlot("telegram:2")
        assertEquals(2, allocator.getOrAssignSlot("browser:4"))
        assertEquals(1, allocator.getOrAssignSlot("chrome:1"))
        assertEquals(3, allocator.getOrAssignSlot("playstore:3"))
        assertEquals(3, allocator.activeCount())
    }
}

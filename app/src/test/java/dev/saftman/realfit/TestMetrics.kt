package dev.saftman.realfit

import org.junit.Assert.*
import org.junit.Test
import org.bouncycastle.crypto.InvalidCipherTextException

class TestMetrics {
    @Test fun eightBit() = assertEquals(Pulse(77, emptyList()),parsePulse(byteArrayOf(0,77)))
    @Test fun unsigned() = assertEquals(190,parsePulse(byteArrayOf(0,-66))?.bpm)
    @Test fun contactMissing() = assertNull(parsePulse(byteArrayOf(4,77)))
    @Test fun multipleRrWithEnergyAndWideBpm() {
        assertEquals(Pulse(75,listOf(1000.0,750.0)),
            parsePulse(byteArrayOf(31,75,0,9,0,0,4,0,3)))
    }
    @Test fun truncatedFrames() {
        for (frame in listOf(byteArrayOf(),byteArrayOf(1,70),byteArrayOf(16,80,2),
            byteArrayOf(8,70),byteArrayOf(16,60))) assertNull(parsePulse(frame))
    }
    @Test fun qualityGate() {
        val window = RrWindow()
        assertNull(window.update(List(29) { 800.0 }))
        assertEquals(2,window.update(listOf(810.0)))
        assertNull(window.update(listOf(1500.0)))
        assertNull(window.update(listOf(800.0)))
    }
    @Test fun levels() {
        assertEquals(listOf(1,1,2,2,3,3,4,4),
            listOf(0L,1799,1800,7199,7200,17999,18000,90000).map { level(it).number })
        assertEquals(.5f,level(900).fraction)
    }
    @Test fun noTransientWeights() {
        assertNull(finalWeight(byteArrayOf(2,48,1,20),1800000000000L))
        assertNull(finalWeight(byteArrayOf(20,-96,49),1800000000000L))
    }
    @Test fun finalRecord() {
        val value = "0,0,6543,2,1700000000".toByteArray()
        val bytes = byteArrayOf(value.size.toByte(),-96) + value
        assertEquals(Weight(1700000000000L,6543,1800000000000L),finalWeight(bytes,1800000000000L))
        assertNull(finalWeight(bytes,1600000000000L))
    }
    @Test(expected=InvalidCipherTextException::class)
    fun rejectsInvalidAuthenticationTag() {
        openRecord(ByteArray(16),ByteArray(4),ByteArray(32))
    }
}

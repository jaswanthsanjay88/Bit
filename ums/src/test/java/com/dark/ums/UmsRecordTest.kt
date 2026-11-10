package com.dark.ums

import org.junit.Assert.*
import org.junit.Test

class UmsRecordTest {

    @Test
    fun roundtrip_preservesExactBytes() {
        val original = UmsRecord.create()
            .id(42)
            .putString(1, "First value")
            .putInt(2, 12345)
            .putLong(3, 9876543210L)
            .putTimestamp(4, 1700000000000L)
            .putString(5, "Another field")
            .build()

        assertTrue(original.isParseable)
        val rebuilt = original.toBuilder().build()

        assertEquals(original.id, rebuilt.id)
        assertArrayEquals(original.data, rebuilt.data)
        assertEquals("First value", rebuilt.getString(1))
        assertEquals(12345, rebuilt.getInt(2))
        assertEquals(9876543210L, rebuilt.getLong(3))
        assertEquals(1700000000000L, rebuilt.getTimestamp(4))
        assertEquals("Another field", rebuilt.getString(5))
    }

    @Test
    fun repeatedTags_preservedInOrder() {
        val original = UmsRecord.create()
            .id(101)
            .putString(10, "tagA")
            .putString(20, "repeat1")
            .putString(30, "tagB")
            .putString(20, "repeat2")
            .putString(20, "repeat3")
            .build()

        assertTrue(original.isParseable)
        assertEquals(5, original.allFields.size)

        val repeatedValues = original.allFields
            .filter { it.tag == 20 }
            .map { String(it.bytes, Charsets.UTF_8) }
        assertEquals(listOf("repeat1", "repeat2", "repeat3"), repeatedValues)

        val rebuilt = original.toBuilder().build()
        assertTrue(rebuilt.isParseable)
        assertArrayEquals(original.data, rebuilt.data)

        val rebuiltRepeated = rebuilt.allFields
            .filter { it.tag == 20 }
            .map { String(it.bytes, Charsets.UTF_8) }
        assertEquals(listOf("repeat1", "repeat2", "repeat3"), rebuiltRepeated)
    }

    @Test
    fun replaceStringTag_updatesTargetAndPreservesOthers() {
        val original = UmsRecord.create()
            .id(202)
            .putString(1, "preserve1")
            .putString(2, "to_be_replaced")
            .putString(3, "preserve2")
            .build()

        val updated = original.toBuilder()
            .replaceStringTag(2, "new_value")
            .build()

        assertTrue(updated.isParseable)
        assertEquals("preserve1", updated.getString(1))
        assertEquals("new_value", updated.getString(2))
        assertEquals("preserve2", updated.getString(3))
    }

    @Test
    fun truncatedRecord_markedUnparseable() {
        val valid = UmsRecord.create()
            .id(1)
            .putString(1, "A reasonably long string field")
            .build()

        // Truncate data by 5 bytes
        val truncatedBytes = valid.data.copyOf(valid.data.size - 5)
        val truncatedRecord = UmsRecord(truncatedBytes)

        assertFalse(truncatedRecord.isParseable)
        assertTrue(truncatedRecord.allFields.isEmpty())
    }

    @Test
    fun corruptedMagic_markedUnparseable() {
        val valid = UmsRecord.create()
            .id(1)
            .putString(1, "hello")
            .build()

        val corruptedBytes = valid.data.clone()
        corruptedBytes[0] = 0x00 // Corrupt magic
        val corruptedRecord = UmsRecord(corruptedBytes)

        assertFalse(corruptedRecord.isParseable)
        assertTrue(corruptedRecord.allFields.isEmpty())
    }

    @Test
    fun unknownWireType_markedUnparseable() {
        val valid = UmsRecord.create()
            .id(1)
            .putString(1, "hello")
            .build()

        val corruptedBytes = valid.data.clone()
        // Wire type is at byte HEADER_SIZE + 2 (16 + 2 = 18)
        corruptedBytes[18] = 99 // Wire type 99 does not exist (0..3 valid)
        val corruptedRecord = UmsRecord(corruptedBytes)

        assertFalse(corruptedRecord.isParseable)
        assertTrue(corruptedRecord.allFields.isEmpty())
    }
}

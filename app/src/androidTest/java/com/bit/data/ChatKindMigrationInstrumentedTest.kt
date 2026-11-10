package com.bit.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dark.ums.UnifiedMemorySystem
import com.dark.ums.UmsRecord
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Instrumented test executing ChatKindMigrationJob against the real native UMS (libums.so)
 * in an Android runtime environment.
 *
 * NOTE: This test requires an Android device or emulator to execute.
 */
@RunWith(AndroidJUnit4::class)
class ChatKindMigrationInstrumentedTest {

    private lateinit var tempDir: File
    private lateinit var ums: UnifiedMemorySystem
    private lateinit var settings: AppSettingsDataStore

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        tempDir = File(context.cacheDir, "test_ums_${System.currentTimeMillis()}").apply { mkdirs() }
        ums = UnifiedMemorySystem(tempDir.absolutePath)
        settings = AppSettingsDataStore(context)
        runBlocking {
            settings.setChatKindMigrationCompleted(false)
            settings.setChatKindMigrationFailed(false)
        }

        ums.ensureCollection(UmsCollections.CHATS)
        ums.ensureCollection(UmsCollections.MESSAGES)
        ums.addIndex(UmsCollections.CHATS, Tags.Chat.CHAT_ID, UnifiedMemorySystem.WIRE_BYTES)
        ums.addIndex(UmsCollections.MESSAGES, Tags.Message.CHAT_ID, UnifiedMemorySystem.WIRE_BYTES)
    }

    @After
    fun tearDown() {
        ums.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun testNativeUmsMigration_preservesRecordsAndInfersAgent() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        // 1. Insert Legacy Chat with tools
        val chat1 = UmsRecord.create()
            .putString(Tags.Chat.CHAT_ID, "chat_with_tools")
            .putString(Tags.Chat.TITLE, "Agent conversation")
            .putTimestamp(Tags.Chat.CREATED_AT, 123456789L)
            .putInt(Tags.Chat.MESSAGE_COUNT, 1)
            .build()
        val chat1Id = ums.put(UmsCollections.CHATS, chat1)

        val msg1 = UmsRecord.create()
            .putString(Tags.Message.CHAT_ID, "chat_with_tools")
            .putString(Tags.Message.MSG_ID, "msg_1")
            .putString(Tags.Message.CONTENT, "Run shell command")
            .putString(Tags.Message.TOOL_CHAIN_STEPS, "[{\"name\":\"workspace_shell\"}]")
            .build()
        ums.put(UmsCollections.MESSAGES, msg1)

        // 2. Insert Plain Chat without tools
        val chat2 = UmsRecord.create()
            .putString(Tags.Chat.CHAT_ID, "chat_plain")
            .putString(Tags.Chat.TITLE, "Plain conversation")
            .putTimestamp(Tags.Chat.CREATED_AT, 987654321L)
            .putInt(Tags.Chat.MESSAGE_COUNT, 1)
            .build()
        val chat2Id = ums.put(UmsCollections.CHATS, chat2)

        val msg2 = UmsRecord.create()
            .putString(Tags.Message.CHAT_ID, "chat_plain")
            .putString(Tags.Message.MSG_ID, "msg_2")
            .putString(Tags.Message.CONTENT, "Just saying hi")
            .build()
        ums.put(UmsCollections.MESSAGES, msg2)

        // Verify initial state
        assertEquals(2, ums.count(UmsCollections.CHATS))
        assertEquals(2, ums.count(UmsCollections.MESSAGES))
        assertNull(ums.get(UmsCollections.CHATS, chat1Id).getString(Tags.Chat.KIND))
        assertNull(ums.get(UmsCollections.CHATS, chat2Id).getString(Tags.Chat.KIND))

        // 3. Run migration
        val ok = ChatKindMigrationJob.run(context, ums, settings)
        assertTrue("Migration must report success", ok)
        assertTrue("Settings flag must be completed", settings.chatKindMigrationCompleted.first())
        assertFalse("Settings flag must not be failed", settings.chatKindMigrationFailed.first())

        // 4. Invariant checks on real native storage
        assertEquals(2, ums.count(UmsCollections.CHATS))
        assertEquals(2, ums.count(UmsCollections.MESSAGES))

        val updatedChat1 = ums.get(UmsCollections.CHATS, chat1Id)
        assertEquals("AGENT", updatedChat1.getString(Tags.Chat.KIND))
        assertEquals("chat_with_tools", updatedChat1.getString(Tags.Chat.CHAT_ID))
        assertEquals("Agent conversation", updatedChat1.getString(Tags.Chat.TITLE))
        assertEquals(123456789L, updatedChat1.getTimestamp(Tags.Chat.CREATED_AT))

        val updatedChat2 = ums.get(UmsCollections.CHATS, chat2Id)
        assertNull("Plain chat must remain unwritten on disk", updatedChat2.getString(Tags.Chat.KIND))
        assertEquals("chat_plain", updatedChat2.getString(Tags.Chat.CHAT_ID))
        assertEquals("Plain conversation", updatedChat2.getString(Tags.Chat.TITLE))
    }
}

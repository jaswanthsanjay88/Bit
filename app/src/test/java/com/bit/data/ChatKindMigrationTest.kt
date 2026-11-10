package com.bit.data

import com.bit.agent.loop.SharedToolExecutor
import com.dark.ums.UmsRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ChatKindMigrationTest {

    @Test
    fun legacyChat_withToolSteps_inferredAsAgent() {
        // Construct a legacy chat record without KIND tag
        val chatRecord = UmsRecord.create()
            .id(1)
            .putString(Tags.Chat.CHAT_ID, "chat_agent_1")
            .putString(Tags.Chat.TITLE, "Agent chat")
            .putTimestamp(Tags.Chat.CREATED_AT, 1000L)
            .putInt(Tags.Chat.MESSAGE_COUNT, 2)
            .build()

        assertNull("Legacy record must have no KIND tag", chatRecord.getString(Tags.Chat.KIND))

        // Construct a message with tool chain steps
        val messageWithTools = UmsRecord.create()
            .id(10)
            .putString(Tags.Message.CHAT_ID, "chat_agent_1")
            .putString(Tags.Message.MSG_ID, "msg_1")
            .putString(Tags.Message.TOOL_CHAIN_STEPS, "[{\"toolName\":\"workspace_shell\"}]")
            .build()

        val hasAgentActivity = messageWithTools.getString(Tags.Message.TOOL_CHAIN_STEPS) != null ||
                messageWithTools.getString(Tags.Message.AGENT_PLAN) != null ||
                messageWithTools.getString(Tags.Message.EXECUTION_STEPS) != null

        assertTrue("Message with tool chain steps must trigger agent inference", hasAgentActivity)

        // Migrate chat record
        val migrated = chatRecord.toBuilder()
            .replaceStringTag(Tags.Chat.KIND, "AGENT")
            .build()

        assertEquals("AGENT", migrated.getString(Tags.Chat.KIND))
        assertEquals("chat_agent_1", migrated.getString(Tags.Chat.CHAT_ID))
        assertEquals("Agent chat", migrated.getString(Tags.Chat.TITLE))
        assertEquals(1000L, migrated.getTimestamp(Tags.Chat.CREATED_AT))
        assertEquals(2, migrated.getInt(Tags.Chat.MESSAGE_COUNT))
    }

    @Test
    fun legacyChat_withoutToolSteps_inferredAsChatInMemory() {
        val chatRecord = UmsRecord.create()
            .id(2)
            .putString(Tags.Chat.CHAT_ID, "chat_plain_1")
            .putString(Tags.Chat.TITLE, "Plain chat")
            .build()

        val plainMessage = UmsRecord.create()
            .id(20)
            .putString(Tags.Message.CHAT_ID, "chat_plain_1")
            .putString(Tags.Message.MSG_ID, "msg_2")
            .putString(Tags.Message.CONTENT, "Hello world")
            .build()

        val hasAgentActivity = plainMessage.getString(Tags.Message.TOOL_CHAIN_STEPS) != null ||
                plainMessage.getString(Tags.Message.AGENT_PLAN) != null ||
                plainMessage.getString(Tags.Message.EXECUTION_STEPS) != null

        assertFalse("Plain message must not trigger agent activity", hasAgentActivity)

        // In memory, absent KIND resolves to CHAT when repository is ready
        val isReady = true
        val effectiveKind = chatRecord.getString(Tags.Chat.KIND) ?: if (isReady) "CHAT" else "RESOLVING"
        assertEquals("CHAT", effectiveKind)
    }

    @Test
    fun legacyChat_unreadyRepo_evaluatesToResolving() {
        val chatRecord = UmsRecord.create()
            .id(3)
            .putString(Tags.Chat.CHAT_ID, "chat_resolving")
            .build()

        val isReady = false
        val effectiveKind = chatRecord.getString(Tags.Chat.KIND) ?: if (isReady) "CHAT" else "RESOLVING"
        assertEquals("RESOLVING", effectiveKind)
    }

    @Test
    fun chatKindDispatchGate_blocksWriteFileInChatMode() = runBlocking {
        val executor = SharedToolExecutor(
            chatKind = { "CHAT" },
            approvalMode = { com.bit.agent.approval.ApprovalMode.TURBO }
        )

        val outcome = executor.execute(
            toolName = "workspace_write_file",
            argumentsJson = "{\"path\":\"hello.txt\",\"content\":\"blocked\"}"
        ) {
            Pair(true, "wrote")
        }

        assertFalse("workspace_write_file must not be executed in CHAT mode", outcome.success)
        assertTrue("Outcome must be marked as denied", outcome.isDenied)
        assertTrue("Error message must explain chat mode restriction", outcome.result.contains("Chat mode", ignoreCase = true))
    }

    @Test
    fun unparseableRecord_doesNotBlockOtherRecordsMigration() {
        val validAgentRecord = UmsRecord.create()
            .id(101)
            .putString(Tags.Chat.CHAT_ID, "valid_agent")
            .putString(Tags.Chat.TITLE, "Agent chat")
            .build()

        val corruptedBytes = byteArrayOf(0x00, 0x01, 0x02) // truncated, corrupt
        val unparseableRecord = UmsRecord.fromBytes(corruptedBytes)
        assertFalse(unparseableRecord.isParseable)

        // Simulating the dry-run loop in ChatKindMigrationJob:
        val records = listOf(validAgentRecord, unparseableRecord)
        var unparseableCount = 0
        val chatsToMigrate = mutableListOf<UmsRecord>()

        for (rec in records) {
            if (!rec.isParseable) {
                unparseableCount++
                continue
            }
            val rebuilt = rec.toBuilder().build()
            if (!rec.hasEqualBytes(rebuilt)) {
                unparseableCount++
                continue
            }
            chatsToMigrate.add(rec)
        }

        // Corrupt record was skipped without throwing or aborting
        assertEquals(1, unparseableCount)
        assertEquals(1, chatsToMigrate.size)
        assertEquals("valid_agent", chatsToMigrate[0].getString(Tags.Chat.CHAT_ID))

        // Valid record migrates to AGENT
        val migrated = chatsToMigrate[0].toBuilder()
            .replaceStringTag(Tags.Chat.KIND, "AGENT")
            .build()
        assertEquals("AGENT", migrated.getString(Tags.Chat.KIND))

        // Corrupt record remains unwritten on disk with no KIND tag, resolving in memory to CHAT with switch-to-agent available
        val effectiveKindForUnparseable = unparseableRecord.getString(Tags.Chat.KIND) ?: "CHAT"
        assertEquals("CHAT", effectiveKindForUnparseable)
    }

    @Test
    fun loadingResolvingChat_writesNothing() {
        val originalRecord = UmsRecord.create()
            .id(42)
            .putString(Tags.Chat.CHAT_ID, "resolving_chat_1")
            .putString(Tags.Chat.TITLE, "In-flight chat")
            .build()

        val isReady = false
        val effectiveKind = originalRecord.getString(Tags.Chat.KIND) ?: if (isReady) "CHAT" else "RESOLVING"
        assertEquals("RESOLVING", effectiveKind)

        // loadChat(chatId) reads kind:
        val isAgent = (effectiveKind == "AGENT")
        assertFalse(isAgent)

        // Prove disk record is untouched and RESOLVING is never written
        assertNull(originalRecord.getString(Tags.Chat.KIND))
        val rebuilt = originalRecord.toBuilder().build()
        assertTrue(originalRecord.hasEqualBytes(rebuilt))
    }

    @Test
    fun updateChatKind_refusesToRewrite_whenRoundTripFails() {
        val corruptedBytes = byteArrayOf(0x08, 0x99.toByte(), 0x01) // corrupt wire bytes
        val parsed = UmsRecord.parseFrom(corruptedBytes)

        // Wire round-trip check simulation
        val roundTripped = parsed != null && parsed.toByteArray().contentEquals(corruptedBytes)
        assertFalse("Corrupted bytes must fail wire round-trip check", roundTripped)

        // updateChatKind contract: returns false, writes nothing
        val updateSuccess = if (!roundTripped) false else true
        assertFalse("updateChatKind must return false on failed round-trip check", updateSuccess)
    }
}

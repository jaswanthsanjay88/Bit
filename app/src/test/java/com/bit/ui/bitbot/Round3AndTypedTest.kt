package com.bit.ui.bitbot

import com.bit.data.TypeSettings
import com.bit.data.TypeTone
import com.bit.type.RamblerVoiceProcessor
import com.bit.ui.run.ActionKind
import com.bit.ui.run.ActionStatus
import com.bit.ui.run.MappedRunStream
import com.bit.ui.run.RunStreamItem
import com.bit.ui.run.WebSearchStatus
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Round3AndTypedTest {

    @Test
    fun `web search uses binoculars while local search keeps magnifying glass`() {
        assertEquals(0.26f, BitProportions.BINOCULARS_LENS_DIAMETER, 0.0001f)
        assertEquals(0.04f, BitProportions.BINOCULARS_STROKE, 0.0001f)
        assertEquals(1800, BitProportions.BINOCULARS_SCAN_CYCLE_MS)
        assertEquals(AvatarState.Searching, BitExpression.WebSearching.toAvatarState())
        assertEquals(AvatarState.Searching, BitExpression.Searching.toAvatarState())

        val webStream = MappedRunStream(
            bodyItems = persistentListOf(
                RunStreamItem.WebSearch(
                    id = "ws1",
                    queries = persistentListOf("latest Kotlin Compose news"),
                    status = WebSearchStatus.Searching
                )
            ),
            finalReplyText = null,
            summary = null,
            changesCard = null
        )
        val webStatus = AvatarStateMapper.map(webStream, isGenerating = true)
        assertEquals(BitExpression.WebSearching, webStatus.expression)
        assertTrue(webStatus.label.startsWith("Searching the web for"))

        val localSearchStream = MappedRunStream(
            bodyItems = persistentListOf(
                RunStreamItem.Action(
                    id = "a1",
                    kind = ActionKind.Search,
                    verb = "Search",
                    target = "LiveVoiceOverlay.kt",
                    status = ActionStatus.Running,
                    rawToolName = "search_code"
                )
            ),
            finalReplyText = null,
            summary = null,
            changesCard = null
        )
        val localStatus = AvatarStateMapper.map(localSearchStream, isGenerating = true)
        assertEquals(BitExpression.Searching, localStatus.expression)
        assertTrue(localStatus.label.startsWith("Searching LiveVoiceOverlay.kt"))
    }

    @Test
    fun `inline run mapper truncates queries, strips raw json, and stalls after 15s`() {
        val longQuery = "a".repeat(60)
        val webStatus = AvatarStateMapper.map(
            stream = MappedRunStream(
                bodyItems = persistentListOf(
                    RunStreamItem.WebSearch(
                        id = "ws2",
                        queries = persistentListOf(longQuery),
                        status = WebSearchStatus.Searching
                    )
                ),
                finalReplyText = null,
                summary = null,
                changesCard = null
            ),
            isGenerating = true
        )
        assertFalse(webStatus.label.contains(longQuery))
        assertEquals("", AvatarStateMapper.truncateReadable("""{"query":"test"}""", 40))

        val initial = AvatarStateMapper.map(stream = null, isGenerating = true)
        assertEquals(BitExpression.Waking, initial.expression)
        assertEquals("Thinking…", initial.label)

        val streamStalled = AvatarStateMapper.map(
            stream = MappedRunStream(persistentListOf(), null, null, null),
            isGenerating = true,
            stalledAfterSec = 15L
        )
        assertEquals(AgentRunPhase.STALLED, streamStalled.phase)
        assertEquals(BitExpression.Stalled, streamStalled.expression)
    }

    @Test
    fun `RamblerVoiceProcessor strips fillers stutters and self-corrections cleanly`() {
        val cfg = TypeSettings(enabled = true, removeFillers = true, autoPunctuate = true)

        val stutter = RamblerVoiceProcessor.cleanDictation(
            "um I I think we should uh send it tomorrow",
            cfg
        )
        assertEquals("I think we should send it tomorrow.", stutter)

        val correction = RamblerVoiceProcessor.cleanDictation(
            "Let's meet at 3 wait no 4 pm",
            cfg
        )
        assertEquals("4 pm.", correction)

        val question = RamblerVoiceProcessor.cleanDictation("what is the latest news", cfg)
        assertEquals("What is the latest news?", question)

        val concise = RamblerVoiceProcessor.deterministicToneFallback(
            "Basically just send it.",
            TypeTone.CONCISE
        )
        assertEquals("send it.", concise)
    }
}

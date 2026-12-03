package com.bit.automation

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutomationRepositoryDeleteTest {

    @Test
    fun `deleteTask removes target automation and leaves remaining tasks intact`() = runBlocking {
        val repo = AutomationRepository(context = null, ums = null, chatRepo = null)
        val first = AutomationTask(
            id = "auto_1",
            title = "Morning Check",
            prompt = "Check build status",
            workspaceId = "default",
            workspaceName = "Main"
        )
        val second = AutomationTask(
            id = "auto_2",
            title = "Evening Check",
            prompt = "Summarize git log",
            workspaceId = "default",
            workspaceName = "Main"
        )
        repo.saveTask(first)
        repo.saveTask(second)
        repo.addHistory(
            AutomationHistoryEntry(
                id = "hist_1",
                taskId = "auto_1",
                title = "Morning Check",
                status = AutomationStatus.COMPLETED
            )
        )

        repo.deleteTask("auto_1")

        assertNull(repo.task("auto_1"))
        assertEquals(listOf("auto_2"), repo.tasks.value.map { it.id })
        assertEquals(0, repo.history.value.count { it.taskId == "auto_1" })
    }
}

package com.bit.agent.harness.tools

import com.bit.agent.harness.engine.SubagentSessionBus
import com.bit.automation.AutomationSchedule
import com.bit.automation.AutomationTask
import com.bit.reminders.ClockBackend
import com.bit.reminders.Reminder
import com.bit.reminders.ReminderBackend
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.DayOfWeek

class PortedHarnessToolsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun readLogcatTool_filtersByKeywordAndCapsLines() = runBlocking {
        val fakeRunner = object : LogcatRunner {
            override suspend fun runLogcat(query: LogcatQuery): LogcatRunResult {
                return LogcatRunResult(
                    ok = true,
                    output = """
                        01-01 12:00:00.000 I/ActivityManager: Boot complete
                        01-01 12:00:01.000 E/AndroidRuntime: FATAL EXCEPTION in com.bit
                        01-01 12:00:02.000 E/AndroidRuntime: NullPointerException at Main
                    """.trimIndent(),
                    pid = "4242"
                )
            }
        }
        val tool = ReadLogcatTool(fakeRunner)
        val obs = tool.execute("""{"lines":2,"level":"E","filter":"EXCEPTION"}""")
        assertTrue(obs.isSuccess)
        assertTrue(obs.payload?.contains("FATAL EXCEPTION") == true)
        assertFalse(obs.payload?.contains("Boot complete") == true)
    }

    @Test
    fun pkgTools_validateNamesAndRunCommands() = runBlocking {
        val ran = mutableListOf<String>()
        val fakeRunner = object : PkgRunner {
            override suspend fun runPkgCommand(script: String, timeoutMillis: Long): GitExecResult {
                ran += script
                return GitExecResult(0, "jq (1.7)\nripgrep (14.1)\n")
            }
        }
        val install = PkgInstallTool(runner = fakeRunner)
        assertFalse(install.execute("""{"packages":["jq;rm -rf /"]}""").isSuccess)
        assertTrue(install.execute("""{"packages":["jq","ripgrep"]}""").isSuccess)
        assertTrue(ran.last().contains("'jq' 'ripgrep'"))

        val search = PkgSearchTool(runner = fakeRunner)
        assertTrue(search.execute("""{"query":"jq"}""").isSuccess)

        val list = PkgListTool(runner = fakeRunner)
        assertTrue(list.execute("{}").isSuccess)
    }

    @Test
    fun automationTools_createListPauseResumeAndDelete() = runBlocking {
        val tasks = linkedMapOf<String, AutomationTask>()
        val fakeBackend = object : AutomationToolBackend {
            override fun listTasks() = tasks.values.toList()
            override fun findTask(id: String) = tasks[id]
            override fun saveTask(task: AutomationTask) { tasks[task.id] = task }
            override fun pauseTask(id: String) { tasks[id] = tasks[id]!!.copy(enabled = false) }
            override fun resumeTask(id: String) { tasks[id] = tasks[id]!!.copy(enabled = true) }
            override fun deleteTask(id: String) { tasks.remove(id) }
        }
        val create = AutomationCreateTool(backend = fakeBackend)
        val created = create.execute("""{"prompt":"Check CI status","schedule":"daily","time":"09:30"}""")
        assertTrue(created.isSuccess)
        val taskId = tasks.keys.single()
        assertEquals(AutomationSchedule.DAILY, tasks[taskId]?.schedule)

        val listed = AutomationListTool(backend = fakeBackend).execute("{}")
        assertTrue(listed.payload?.contains("Check CI status") == true)

        val manage = AutomationManageTool(backend = fakeBackend)
        assertTrue(manage.execute("""{"id":"$taskId","action":"pause"}""").isSuccess)
        assertFalse(tasks[taskId]!!.enabled)
        assertTrue(manage.execute("""{"id":"$taskId","action":"resume"}""").isSuccess)
        assertTrue(tasks[taskId]!!.enabled)
        assertTrue(manage.execute("""{"id":"$taskId","action":"delete"}""").isSuccess)
        assertTrue(tasks.isEmpty())
    }

    @Test
    fun reminderAlarmAndTimerTools_manageRemindersAndClockIntents() = runBlocking {
        val items = mutableListOf<Reminder>()
        val fakeBackend = object : ReminderBackend {
            override suspend fun add(reminder: Reminder): Reminder { items += reminder; return reminder }
            override suspend fun upcoming(): List<Reminder> = items.toList()
            override suspend fun cancel(id: String): Reminder? {
                val r = items.firstOrNull { it.id == id } ?: return null
                items.remove(r); return r
            }
            override fun exactTiming() = true
            override fun notificationsAllowed() = true
        }
        var alarmRecorded: String? = null
        var timerRecorded: Int? = null
        val fakeClock = object : ClockBackend {
            override fun clockAvailable() = true
            override fun inForeground() = true
            override fun setAlarm(hour: Int, minute: Int, label: String?, days: List<DayOfWeek>): String? {
                alarmRecorded = "$hour:$minute:$label:${days.size}"
                return null
            }
            override fun setTimer(seconds: Int, label: String?): String? {
                timerRecorded = seconds
                return null
            }
        }

        val setObs = ReminderSetTool(backendProvider = { fakeBackend }).execute("""{"text":"Standup","in_minutes":15}""")
        assertTrue(setObs.isSuccess)
        val listObs = ReminderListTool(backendProvider = { fakeBackend }).execute("{}")
        assertTrue(listObs.payload?.contains("Standup") == true)
        val rid = items.single().id
        val cancelObs = ReminderCancelTool(backendProvider = { fakeBackend }).execute("""{"id":"$rid"}""")
        assertTrue(cancelObs.isSuccess)
        assertTrue(items.isEmpty())

        assertTrue(AlarmSetTool(clockProvider = { fakeClock }).execute("""{"time":"07:15","days":"weekdays","label":"Wake"}""").isSuccess)
        assertEquals("7:15:Wake:5", alarmRecorded)

        assertTrue(TimerSetTool(clockProvider = { fakeClock }).execute("""{"minutes":3,"seconds":30,"label":"Tea"}""").isSuccess)
        assertEquals(210, timerRecorded)
    }

    @Test
    fun artifactsVisualGuideReadToolOutputSubagentAndDeviceToolsBehaveHonestly() = runBlocking {
        val ws = tempFolder.newFolder("ws")
        val artTool = CreateArtifactTool()
        val artRes = artTool.execute("""{"title":"Demo","html":"<html><body>Hi</body></html>"}""")
        assertTrue(artRes.isSuccess)
        val artId = JSONObject(artRes.payload!!).getString("artifact_id")
        assertTrue(ReadArtifactTool().execute("""{"artifact_id":"$artId"}""").payload?.contains("Hi") == true)

        val vgRes = VisualGuideTool().execute("""{"modules":["diagram","chart"]}""")
        assertTrue(vgRes.isSuccess)
        assertTrue(vgRes.payload?.contains("harness-svg") == true)

        val outDir = File(ws, "tool_outputs").apply { mkdirs() }
        File(outDir, "call_1.txt").writeText("0123456789ABCDEF")
        val paged = ReadToolOutputTool(filesDirOverride = ws).execute("""{"tool_call_id":"call_1","offset":5,"limit":6}""")
        assertTrue(paged.isSuccess)
        assertTrue(paged.payload?.contains("456789") == true)

        SubagentSessionBus.start("sub_99", "Researcher", "Check docs", 5)
        assertTrue(SubagentStatusTool().execute("""{"task_id":"sub_99"}""").isSuccess)
        assertTrue(SubagentStopTool().execute("""{"task_id":"sub_99"}""").isSuccess)
        assertFalse(SubagentSessionBus.sessions.value["sub_99"]!!.isRunning)

        // Device/OS restricted tools must report unavailability honestly rather than faking
        assertFalse(ReadScreenTool().execute("{}").isSuccess)
        assertFalse(DeviceOwnerShellTool().execute("""{"command":"id"}""").isSuccess)
        val storageWarn = RequestStorageAccessTool(grantedCheck = { false }).execute("""{"reason":"Read Download folder"}""")
        assertTrue(storageWarn.payload?.contains("Shared storage access is not granted") == true)
    }

    @Test
    fun bundledSkillsAssetsContainAllPortedSkillsWithValidFrontmatter() {
        val skillsDir = listOf(
            File("src/main/assets/skills"),
            File("app/src/main/assets/skills")
        ).firstOrNull { it.isDirectory }
        assertTrue(
            "Skills directory must exist (cwd=${File(".").absolutePath})",
            skillsDir != null && skillsDir.isDirectory
        )

        val expectedSkills = listOf(
            "android-build", "android-compose", "android-crash", "architecture-diagram",
            "asstest", "bit-workspace-shell", "browser", "code-review", "debugging",
            "design-tokens", "doctor", "git", "git-workflow", "grill-me", "linux-env",
            "mcp-integration", "native-cpp-jni", "nextjs-react", "node-api", "plan",
            "popular-web-designs", "project-setup", "python-ml", "react-frontend",
            "reverse-engineer-anything", "review", "simplify-code", "sketch", "spike",
            "systematic-debugging", "test-driven-development", "web-design", "web-docs",
            "web-research", "workspace-shell"
        )
        for (slug in expectedSkills) {
            val md = File(skillsDir, "$slug/SKILL.md")
            assertTrue("Missing bundled skill $slug/SKILL.md", md.isFile)
            val content = md.readText()
            assertTrue("Skill $slug missing frontmatter name/description", content.contains("name:") && content.contains("description:"))
        }
    }
}

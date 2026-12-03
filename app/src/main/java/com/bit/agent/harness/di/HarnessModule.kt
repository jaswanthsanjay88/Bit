package com.bit.agent.harness.di

import android.content.Context
import com.bit.agent.harness.AndroidHarnessLogger
import com.bit.agent.harness.HarnessLogger
import com.bit.agent.harness.engine.AgentHarnessEngine
import com.bit.agent.harness.engine.LlmGoalPlanner
import com.bit.agent.harness.engine.PlanGenerator
import com.bit.agent.harness.gate.SelfCorrectionPlanner
import com.bit.agent.harness.gate.StepGateChecker
import com.bit.agent.harness.tools.AgentToolBridge
import com.bit.agent.harness.tools.AgentToolRegistry
import com.bit.data.AiMemoryWriter
import com.bit.database.dao.MemoryNoteDao
import com.bit.mcp.McpManager
import com.bit.worker.GlobalRagOrchestrator
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object HarnessModule {

    @Provides
    @Singleton
    fun provideHarnessLogger(): HarnessLogger {
        return AndroidHarnessLogger()
    }

    @Provides
    @Singleton
    fun provideAgentToolBridge(): AgentToolBridge {
        return AgentToolBridge()
    }

    @Provides
    @Singleton
    fun provideStepGateChecker(): StepGateChecker {
        return StepGateChecker()
    }

    @Provides
    @Singleton
    fun provideSelfCorrectionPlanner(): SelfCorrectionPlanner {
        return SelfCorrectionPlanner()
    }

    @Provides
    @Singleton
    fun provideAgentToolRegistry(
        @ApplicationContext context: Context,
        bridge: AgentToolBridge,
        ragOrchestrator: GlobalRagOrchestrator,
        memoryNoteDao: MemoryNoteDao,
        mcpManager: McpManager,
        aiMemoryWriter: AiMemoryWriter,
        logger: HarnessLogger,
        workspaceRepository: com.bit.repo.WorkspaceRepository,
        skillManager: com.bit.skills.SkillManager,
        treeStore: com.bit.agent.rsi.storage.DiscoveryTreeStore,
        dreamingOptimizer: com.bit.agent.rsi.engine.DreamingPolicyOptimizer,
        memoryService: com.bit.memory.v2.MemoryService
    ): AgentToolRegistry {
        val registry = AgentToolRegistry(
            context = context,
            bridge = bridge,
            ragOrchestrator = ragOrchestrator,
            memoryNoteDao = memoryNoteDao,
            mcpManager = mcpManager,
            aiMemoryWriter = aiMemoryWriter,
            logger = logger,
            workspaceRepository = workspaceRepository,
            skillManager = skillManager,
            discoveryTreeStore = treeStore,
            dreamingOptimizer = dreamingOptimizer,
            memoryService = memoryService
        )
        // Real multi-agent execution: subagents run isolated LLM+tool loops backed by this registry.
        registry.subagentExecutor = com.bit.agent.harness.engine.SubagentRunner(
            logger = logger,
            toolRegistryProvider = { registry }
        )
        return registry
    }

    @Provides
    @Singleton
    fun providePlanGenerator(registry: AgentToolRegistry): PlanGenerator {
        return LlmGoalPlanner(toolRegistry = registry)
    }

    @Provides
    @Singleton
    fun provideHarnessSynthesizer(logger: HarnessLogger): com.bit.agent.harness.engine.HarnessSynthesizer {
        return com.bit.agent.harness.engine.HarnessSynthesizer(logger)
    }

    @Provides
    @Singleton
    fun provideDiscoveryTreeStore(@ApplicationContext context: Context): com.bit.agent.rsi.storage.DiscoveryTreeStore {
        return com.bit.agent.rsi.storage.FileDiscoveryTreeStore(context)
    }

    @Provides
    @Singleton
    fun provideDiscoveryRecorder(
        @ApplicationContext context: Context,
        store: com.bit.agent.rsi.storage.DiscoveryTreeStore
    ): com.bit.agent.rsi.engine.DiscoveryRecorder {
        return com.bit.agent.rsi.engine.DiscoveryRecorder(context, store)
    }

    @Provides
    @Singleton
    fun provideDreamingPolicyOptimizer(
        @ApplicationContext context: Context,
        store: com.bit.agent.rsi.storage.DiscoveryTreeStore
    ): com.bit.agent.rsi.engine.DreamingPolicyOptimizer {
        return com.bit.agent.rsi.engine.DreamingPolicyOptimizer(context, store)
    }

    @Provides
    @Singleton
    fun provideDiscoveryExplorationCoordinator(
        recorder: com.bit.agent.rsi.engine.DiscoveryRecorder,
        optimizer: com.bit.agent.rsi.engine.DreamingPolicyOptimizer
    ): com.bit.agent.rsi.engine.DiscoveryExplorationCoordinator {
        return com.bit.agent.rsi.engine.DiscoveryExplorationCoordinator(recorder, optimizer)
    }

    @Provides
    @Singleton
    fun provideAgentHarnessEngine(
        @ApplicationContext context: Context,
        toolBridge: AgentToolBridge,
        toolRegistry: AgentToolRegistry,
        gateChecker: StepGateChecker,
        correctionPlanner: SelfCorrectionPlanner,
        logger: HarnessLogger,
        planGenerator: PlanGenerator,
        synthesizer: com.bit.agent.harness.engine.HarnessSynthesizer,
        discoveryRecorder: com.bit.agent.rsi.engine.DiscoveryRecorder
    ): AgentHarnessEngine {
        return AgentHarnessEngine(
            context = context,
            toolBridge = toolBridge,
            toolRegistry = toolRegistry,
            gateChecker = gateChecker,
            correctionPlanner = correctionPlanner,
            logger = logger,
            planGenerator = planGenerator,
            synthesizer = synthesizer,
            discoveryRecorder = discoveryRecorder
        )
    }
}

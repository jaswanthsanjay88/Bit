package com.bit.agent.harness.event

/**
 * Feature flags controlling the timeline rendering migration.
 */
object AgentFeatureFlags {
    /**
     * When true, both live and finished turns render through the unified
     * append-only TurnSegment pipeline.
     */
    @Volatile
    var isUnifiedSegmentTimelineEnabled: Boolean = true
}

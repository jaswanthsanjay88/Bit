package com.bit.data

/**
 * What a message sent while the agent is generating does.
 */
enum class SteeringMode(val label: String, val description: String) {
    /** Queues the message until the current turn finishes, then dispatches it automatically. */
    AFTER_TASK("Queue", "Wait until active generation completes, then dispatch automatically"),
    /** Steers or redirects at the next step of the agent without aborting finished work. */
    AH_AUTO("Send Immediately", "Send immediately to steer or redirect the agent at the next step");

    companion object {
        fun fromStored(value: String?): SteeringMode = entries.firstOrNull { it.name == value } ?: AFTER_TASK
    }
}

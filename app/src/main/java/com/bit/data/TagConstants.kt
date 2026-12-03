package com.bit.data

object UmsCollections {
    const val MODELS = "models"
    const val MODEL_CONFIG = "model_config"
    const val PERSONAS = "personas"
    const val MEMORIES = "memories"
    const val KNOWLEDGE_ENTITIES = "knowledge_entities"
    const val KNOWLEDGE_RELATIONS = "knowledge_relations"
    const val CHATS = "chats"
    const val MESSAGES = "messages"
    const val AUTOMATIONS = "automations"
    const val AUTOMATION_HISTORY = "automation_history"
    const val PROJECTS = "projects"
}

object Tags {

    object Model {
        const val ENTITY_ID = 1       // BYTES: original String UUID
        const val MODEL_NAME = 2
        const val MODEL_PATH = 3
        const val PATH_TYPE = 4       // BYTES: enum name (LOCAL, REMOTE)
        const val PROVIDER_TYPE = 5   // BYTES: enum name (GGUF, OLLAMA, CUSTOM)
        const val FILE_SIZE = 6       // FIXED64
        const val IS_ACTIVE = 7       // VARINT: 0/1
    }

    object Config {
        const val ENTITY_ID = 1       // BYTES: original String UUID
        const val MODEL_ID = 2        // BYTES: String FK to Model.id
        const val LOADING_PARAMS = 3  // BYTES (JSON)
        const val INFERENCE_PARAMS = 4 // BYTES (JSON)
    }

    object Persona {
        const val ENTITY_ID = 1
        const val NAME = 2
        const val AVATAR = 3          // BYTES: emoji string
        const val SYSTEM_PROMPT = 4
        const val GREETING = 5
        const val IS_DEFAULT = 6      // VARINT: 0/1
        const val CREATED_AT = 7      // FIXED64
        const val DESCRIPTION = 8
        const val PERSONALITY = 9
        const val SCENARIO = 10
        const val EXAMPLE_MESSAGES = 11
        const val ALTERNATE_GREETINGS = 12 // BYTES (JSON array)
        const val TAGS = 13                 // BYTES (JSON array)
        const val AVATAR_URI = 14
        const val CREATOR_NOTES = 15
        const val SAMPLING_PROFILE = 16    // BYTES (JSON)
        const val CONTROL_VECTORS = 17     // BYTES (JSON)
    }

    object Memory {
        const val ENTITY_ID = 1
        const val FACT = 2
        const val CATEGORY = 3       // BYTES: enum name (PERSONAL, PREFERENCE, etc.)
        const val SOURCE_CHAT_ID = 4 // BYTES: nullable
        const val CREATED_AT = 5     // FIXED64
        const val UPDATED_AT = 6     // FIXED64
        const val LAST_ACCESSED_AT = 7 // FIXED64
        const val ACCESS_COUNT = 8   // VARINT
        const val EMBEDDING = 9      // BYTES: raw embedding bytes
        const val IS_SUMMARIZED = 10 // VARINT: 0/1
        const val SUMMARY_GROUP_ID = 11 // BYTES: nullable
        const val PERSONA_ID = 12
    }

    object KgEntity {
        const val ENTITY_ID = 1
        const val NAME = 2
        const val TYPE = 3           // BYTES: enum name (PERSON, PLACE, etc.)
        const val EMBEDDING = 4      // BYTES: raw embedding bytes
        const val FIRST_SEEN = 5     // FIXED64
        const val LAST_SEEN = 6      // FIXED64
        const val MENTION_COUNT = 7  // VARINT
    }

    object KgRelation {
        const val ENTITY_ID = 1
        const val SUBJECT_ID = 2     // BYTES: String FK
        const val PREDICATE = 3
        const val OBJECT_ID = 4      // BYTES: String FK
        const val CONFIDENCE = 5     // FIXED32 (float)
        const val SOURCE_FACT_ID = 6 // BYTES: nullable FK
        const val CREATED_AT = 7     // FIXED64
        const val PERSONA_ID = 8
    }

    object Chat {
        const val CHAT_ID = 1
        const val CREATED_AT = 2      // FIXED64
        const val TITLE = 3
        const val PRIMARY_MODEL_ID = 4
        const val PRIMARY_PERSONA_ID = 5
        const val LAST_MESSAGE_AT = 6 // FIXED64
        const val MESSAGE_COUNT = 7   // VARINT
        const val KIND = 8            // BYTES: "CHAT" or "AGENT"
        const val WORKSPACE_ID = 9    // BYTES: nullable workspace ID
        const val TODOS = 10          // BYTES: JSON array of TodoItem
        const val ORIGIN = 11         // BYTES: "user" or "automation"
        const val PROJECT_ID = 12     // BYTES: nullable project ID
        const val USER_RENAMED = 13   // VARINT: 1 if renamed by user, 0 if auto-generated
        const val PENDING_QUESTION = 14 // BYTES: JSON serialized PendingQuestionPayload
        const val RUN_MODE = 15       // BYTES: "BUILD" or "PLAN"
        const val AUTOMATION_ID = 16  // BYTES: linked AutomationTask ID
        const val AUTOMATION_SCHEDULE = 17 // BYTES: human-readable schedule summary
    }

    object Project {
        const val ID = 1             // BYTES: String UUID
        const val NAME = 2           // BYTES
        const val RELATIVE_PATH = 3  // BYTES: relative to workspace root (never absolute)
        const val WORKSPACE_ID = 4   // BYTES: workspace container ID
        const val CREATED_AT = 5     // FIXED64
        const val LAST_OPENED_AT = 6 // FIXED64
    }

    object Automation {
        const val ID = 1
        const val TITLE = 2
        const val PROMPT = 3
        const val WORKSPACE_ID = 4
        const val WORKSPACE_NAME = 5
        const val SCHEDULE = 6        // BYTES: MANUAL, ONCE, HOURLY, DAILY
        const val SCHEDULED_AT = 7    // FIXED64
        const val HOUR = 8            // VARINT
        const val MINUTE = 9          // VARINT
        const val ENABLED = 10        // VARINT: 0/1
        const val CREATED_AT = 11     // FIXED64
        const val LAST_RUN_AT = 12    // FIXED64
        const val NEXT_RUN_AT = 13    // FIXED64
        const val LAST_STATUS = 14    // BYTES: IDLE, QUEUED, RUNNING, COMPLETED, etc.
        const val LAST_CHAT_ID = 15   // BYTES
        const val LAST_MESSAGE = 16   // BYTES
        const val PERMISSION_LEVEL = 17 // BYTES: READ_ONLY, WORKSPACE_WRITE, WITH_SHELL
        const val CHECK_COMMAND = 18  // BYTES
        const val CHECK_ALLOW_NETWORK = 19 // VARINT: 0/1
        const val MAX_STEPS = 20      // VARINT
        const val MAX_RUN_TIME_MINUTES = 21 // VARINT
        const val MAX_RUNS_PER_DAY = 22 // VARINT
        const val MAX_TOKENS = 23     // VARINT
        const val ONLY_WHILE_CHARGING = 24 // VARINT: 0/1
        const val REQUIRES_BATTERY_NOT_LOW = 25 // VARINT: 0/1
        const val WEB_FETCH_WARNING_CONFIRMED = 26 // VARINT: 0/1
        const val ACTIVE_RUN_JSON = 27 // BYTES
        const val LAST_FINISHED_OCCURRENCE = 28 // BYTES
        const val BLOCKED_REASON = 29 // BYTES
        const val IS_SCHEDULED_MESSAGE = 30 // VARINT: 0/1
        const val CONNECTION_TYPE = 31 // BYTES: ANY or UNMETERED
        const val MODEL_ID = 32 // BYTES
        const val TARGET_CHAT_ID = 33 // BYTES
        const val SYSTEM_PROMPT = 34 // BYTES
        const val DAY_OF_WEEK = 35 // VARINT: 1=Mon..7=Sun
    }

    object AutomationHistory {
        const val ID = 1
        const val TASK_ID = 2
        const val TITLE = 3
        const val CHAT_ID = 4
        const val STARTED_AT = 5     // FIXED64
        const val FINISHED_AT = 6    // FIXED64
        const val STATUS = 7         // BYTES
        const val MESSAGE = 8        // BYTES
        const val BLOCKED_REASON = 9 // BYTES
        const val STEPS_COUNT = 10   // VARINT
        const val TOKENS_USED = 11   // VARINT
        const val FILES_CHANGED_COUNT = 12 // VARINT
        const val DURATION_MS = 13   // FIXED64
    }

    object Message {
        const val MSG_ID = 1
        const val CHAT_ID = 2
        const val ROLE = 3            // VARINT: 0=User, 1=Assistant
        const val CONTENT_TYPE = 4    // VARINT: 0=None, 1=Text, 2=Image, 3=TextWithImage, 4=PluginResult
        const val CONTENT = 5
        const val IMAGE_DATA = 6
        const val IMAGE_PROMPT = 7
        const val IMAGE_SEED = 8      // FIXED64
        const val TIMESTAMP = 9       // FIXED64
        const val MODEL_ID = 10
        const val PERSONA_ID = 11
        const val DECODING_METRICS = 12   // BYTES (JSON)
        const val IMAGE_METRICS = 13      // BYTES (JSON)
        const val MEMORY_METRICS = 14     // BYTES (JSON)
        const val RAG_RESULTS = 15        // BYTES (JSON)
        const val PLUGIN_METRICS = 16     // BYTES (JSON)
        const val TOOL_CHAIN_STEPS = 17   // BYTES (JSON)
        const val AGENT_PLAN = 18
        const val AGENT_SUMMARY = 19
        const val PLUGIN_RESULT_DATA = 20 // BYTES (JSON)
        const val RESEARCH_TRACE = 21 // BYTES (JSON)
        const val EXECUTION_STEPS = 22 // BYTES (JSON)
        const val PARENT_ID = 23
        const val EXECUTION_STATUS = 24 // BYTES (JSON)
        const val TRUNCATED = 25 // VARINT: 0/1, output limit cut the answer
    }

}

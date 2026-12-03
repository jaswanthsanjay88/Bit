package com.bit.ui.screen.learn

import androidx.compose.runtime.Immutable
import org.json.JSONObject

enum class LearnCalloutType(val label: String) {
    TIP("Tip"),
    WARNING("Warning"),
    GOOD_TO_KNOW("Good to know"),
    TRY_SAYING_THIS("Try saying this");

    companion object {
        fun fromString(raw: String?): LearnCalloutType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: TIP
    }
}

@Immutable
data class LearnStep(
    val number: Int,
    val title: String,
    val detail: String
)

@Immutable
data class LearnCallout(
    val type: LearnCalloutType,
    val title: String,
    val body: String,
    val copyText: String? = null
)

@Immutable
data class LearnTryAction(
    val label: String,
    val routeTarget: String
)

@Immutable
data class LearnLink(
    val label: String,
    val url: String
)

@Immutable
data class LearnLesson(
    val id: String,
    val category: String,
    val tag: String,
    val title: String,
    val summary: String,
    val status: String,
    val sortOrder: Int,
    val readMinutes: Int,
    val whereToGo: String,
    val beforeYouStart: List<String>,
    val steps: List<LearnStep>,
    val callouts: List<LearnCallout>,
    val tryAction: LearnTryAction?,
    val extraActions: List<LearnTryAction> = emptyList(),
    val links: List<LearnLink> = emptyList(),
    val relatedIds: List<String> = emptyList()
) {
    val isDraft: Boolean get() = status.equals("draft", ignoreCase = true)
    val allActions: List<LearnTryAction> get() = listOfNotNull(tryAction) + extraActions
}

object LearnLessonParser {

    fun parseJson(jsonString: String, includeDrafts: Boolean): List<LearnLesson> {
        val root = JSONObject(jsonString)
        val arr = root.optJSONArray("lessons") ?: return emptyList()
        val list = mutableListOf<LearnLesson>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val status = obj.optString("status", "published").trim()
            if (!includeDrafts && status.equals("draft", ignoreCase = true)) {
                continue
            }
            val beforeList = buildList {
                val bArr = obj.optJSONArray("beforeYouStart")
                if (bArr != null) {
                    for (j in 0 until bArr.length()) {
                        bArr.optString(j)?.takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }
            val stepList = buildList {
                val sArr = obj.optJSONArray("steps")
                if (sArr != null) {
                    for (j in 0 until sArr.length()) {
                        val s = sArr.optJSONObject(j) ?: continue
                        add(
                            LearnStep(
                                number = s.optInt("number", j + 1),
                                title = s.optString("title"),
                                detail = s.optString("detail")
                            )
                        )
                    }
                }
            }
            val calloutList = buildList {
                val cArr = obj.optJSONArray("callouts")
                if (cArr != null) {
                    for (j in 0 until cArr.length()) {
                        val c = cArr.optJSONObject(j) ?: continue
                        add(
                            LearnCallout(
                                type = LearnCalloutType.fromString(c.optString("type")),
                                title = c.optString("title").ifBlank { LearnCalloutType.fromString(c.optString("type")).label },
                                body = c.optString("body"),
                                copyText = c.optString("copyText").takeIf { it.isNotBlank() }
                            )
                        )
                    }
                }
            }
            val actionObj = obj.optJSONObject("tryAction")
            val tryAction = actionObj?.let {
                val lbl = it.optString("label").trim()
                val route = it.optString("routeTarget").trim()
                if (lbl.isNotBlank() && route.isNotBlank()) LearnTryAction(lbl, route) else null
            }
            val extraActionsList = buildList {
                val aArr = obj.optJSONArray("extraActions")
                if (aArr != null) {
                    for (j in 0 until aArr.length()) {
                        val a = aArr.optJSONObject(j) ?: continue
                        val lbl = a.optString("label").trim()
                        val route = a.optString("routeTarget").trim()
                        if (lbl.isNotBlank() && route.isNotBlank()) add(LearnTryAction(lbl, route))
                    }
                }
            }
            val linksList = buildList {
                val lArr = obj.optJSONArray("links")
                if (lArr != null) {
                    for (j in 0 until lArr.length()) {
                        val l = lArr.optJSONObject(j) ?: continue
                        val lbl = l.optString("label").trim()
                        val url = l.optString("url").trim()
                        if (lbl.isNotBlank() && url.isNotBlank()) add(LearnLink(lbl, url))
                    }
                }
            }
            val relatedList = buildList {
                val rArr = obj.optJSONArray("related")
                if (rArr != null) {
                    for (j in 0 until rArr.length()) {
                        rArr.optString(j)?.trim()?.takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }
            val id = obj.optString("id").trim()
            if (id.isBlank()) continue
            list.add(
                LearnLesson(
                    id = id,
                    category = obj.optString("category", "General"),
                    tag = obj.optString("tag", "GUIDE"),
                    title = obj.optString("title"),
                    summary = obj.optString("summary"),
                    status = status,
                    sortOrder = obj.optInt("sortOrder", i),
                    readMinutes = obj.optInt("readMinutes", 2),
                    whereToGo = obj.optString("whereToGo"),
                    beforeYouStart = beforeList,
                    steps = stepList,
                    callouts = calloutList,
                    tryAction = tryAction,
                    extraActions = extraActionsList,
                    links = linksList,
                    relatedIds = relatedList
                )
            )
        }
        return list.sortedBy { it.sortOrder }
    }
}

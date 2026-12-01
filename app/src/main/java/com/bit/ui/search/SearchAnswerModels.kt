package com.bit.ui.search

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

enum class SearchPhaseState {
    Searching,
    ReadingSources,
    Writing,
    Done,
    Error
}

enum class ChartType {
    HorizontalBar,
    MultiLine
}

@Immutable
data class SearchSourceUi(
    val id: String,
    val index: Int,
    val siteName: String,
    val title: String,
    val domain: String,
    val url: String,
    val snippet: String = "",
    val supportingPoint: String? = null,
    val faviconUrl: String? = null
)

@Immutable
data class SearchChartSeries(
    val name: String,
    val values: ImmutableList<Float>
)

@Immutable
data class SearchChartData(
    val id: String,
    val title: String,
    val categories: ImmutableList<String>,
    val series: ImmutableList<SearchChartSeries>,
    val preferredType: ChartType = ChartType.HorizontalBar
)

@Immutable
data class SearchSummaryBlock(
    val heading: String = "Summary",
    val paragraphMarkdown: String,
    val recommendationsHeading: String = "Recommendation",
    val recommendations: ImmutableList<String> = persistentListOf()
)

@Immutable
data class SearchAnswerUi(
    val id: String,
    val questionText: String,
    val phase: SearchPhaseState,
    val activeQuery: String? = null,
    val currentReadingSite: String? = null,
    val bodyMarkdown: String = "",
    val sources: ImmutableList<SearchSourceUi> = persistentListOf(),
    val chart: SearchChartData? = null,
    val summary: SearchSummaryBlock? = null,
    val errorMessage: String? = null,
    val isStreaming: Boolean = false
)

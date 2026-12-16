package com.bit.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.bit.models.Skill
import com.bit.skills.SkillManager
import com.bit.skills.SlashCommandResolver

enum class SlashGroup(val label: String) {
    PROJECT_SKILLS("Workspace (.agent)"),
    INSTALLED_SKILLS("Installed Skills"),
    COMMANDS("Commands"),
    SKILLS("Built-in")
}

data class SlashEntry(
    val command: String,
    val title: String,
    val subtitle: String,
    val kind: SlashCommandResolver.Kind,
    val group: SlashGroup,
    val icon: ImageVector,
    val usage: String? = null,
    val aliases: List<String> = emptyList(),
    val backingSkill: Skill? = null
)

/**
 * Pure trailing `@path` token detector for workspace file mentions.
 * Triggered only at start or after whitespace so emails never falsely open the sheet.
 */
object MentionToken {
    fun parse(text: String): Pair<Int, String>? {
        val lastLine = text.substringAfterLast('\n')
        val match = Regex("""(^|\s)@([A-Za-z0-9._\-/]*)$""").find(lastLine) ?: return null
        val lineOffset = text.length - lastLine.length
        val tokenStart = lineOffset + lastLine.length - match.groupValues[2].length - 1
        return tokenStart to match.groupValues[2]
    }
}

internal fun slashRank(entry: SlashEntry, query: String): Int? {
    if (query.isEmpty()) return 4
    val q = query.lowercase()
    val names = (listOf(entry.command) + entry.aliases).map { it.removePrefix("/").lowercase() }
    return when {
        names.any { it == q } -> 0
        names.any { it.startsWith(q) } -> 1
        names.any { it.contains(q) } -> 2
        entry.title.lowercase().startsWith(q) -> 3
        entry.title.lowercase().contains(q) || entry.subtitle.lowercase().contains(q) -> 4
        else -> null
    }
}

private fun iconForKind(kind: SlashCommandResolver.Kind): ImageVector = when (kind) {
    SlashCommandResolver.Kind.GOAL -> Icons.Outlined.Flag
    SlashCommandResolver.Kind.PLAN -> Icons.Outlined.Checklist
    SlashCommandResolver.Kind.BTW -> Icons.Outlined.ChatBubbleOutline
    SlashCommandResolver.Kind.REVIEW -> Icons.Outlined.RateReview
    SlashCommandResolver.Kind.CLEAR -> Icons.Outlined.AddComment
    SlashCommandResolver.Kind.COMPACT -> Icons.Outlined.Compress
    SlashCommandResolver.Kind.AUTO_COMPACT -> Icons.Outlined.AutoMode
    SlashCommandResolver.Kind.CONTEXT -> Icons.Outlined.DataUsage
    SlashCommandResolver.Kind.COST -> Icons.Outlined.Payments
    SlashCommandResolver.Kind.SKILLS -> Icons.Outlined.AutoAwesome
    SlashCommandResolver.Kind.INIT -> Icons.Outlined.Description
    SlashCommandResolver.Kind.ENV -> Icons.Outlined.Terminal
    SlashCommandResolver.Kind.DOCTOR -> Icons.Outlined.HealthAndSafety
    SlashCommandResolver.Kind.SKILL, SlashCommandResolver.Kind.PLAIN -> Icons.Outlined.Bolt
}

@Composable
fun SlashSuggestionsSheet(
    menu: SlashCommandResolver.MenuQuery?,
    skills: List<Skill>,
    workspaceSkills: List<Skill> = emptyList(),
    expanded: Boolean,
    onPick: (SlashEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val entries = remember(skills, workspaceSkills) {
        buildList {
            val seenSkillSlugs = mutableSetOf<String>()
            workspaceSkills.filter { it.enabled }.forEach { skill ->
                val slug = SkillManager.getSkillSlug(skill)
                if (seenSkillSlugs.add(slug.lowercase())) {
                    add(
                        SlashEntry(
                            command = "/$slug",
                            title = skill.name,
                            subtitle = skill.description.ifBlank { "Workspace skill (.agent/skills)" },
                            kind = SlashCommandResolver.Kind.SKILL,
                            group = SlashGroup.PROJECT_SKILLS,
                            icon = Icons.Outlined.Folder,
                            usage = "[args]",
                            backingSkill = skill
                        )
                    )
                }
            }
            // Surface user-installed & marketplace skills right up front so they're immediately visible in chat
            skills.filter { it.enabled && !it.isBuiltIn }.forEach { skill ->
                val slug = SkillManager.getSkillSlug(skill)
                if (slug == "plan") return@forEach
                if (seenSkillSlugs.add(slug.lowercase())) {
                    add(
                        SlashEntry(
                            command = "/$slug",
                            title = skill.name,
                            subtitle = skill.description.ifBlank { "Installed skill" },
                            kind = SlashCommandResolver.Kind.SKILL,
                            group = SlashGroup.INSTALLED_SKILLS,
                            icon = Icons.Outlined.AutoAwesome,
                            usage = "[args]",
                            backingSkill = skill
                        )
                    )
                }
            }
            SlashCommandResolver.BUILTIN_COMMANDS.forEach { spec ->
                add(
                    SlashEntry(
                        command = spec.command,
                        title = spec.command,
                        subtitle = spec.description,
                        kind = spec.kind,
                        group = SlashGroup.COMMANDS,
                        icon = iconForKind(spec.kind),
                        usage = spec.usage,
                        aliases = spec.aliases
                    )
                )
            }
            skills.filter { it.enabled && it.isBuiltIn }.forEach { skill ->
                val slug = SkillManager.getSkillSlug(skill)
                if (slug == "plan") return@forEach
                if (seenSkillSlugs.add(slug.lowercase())) {
                    add(
                        SlashEntry(
                            command = "/$slug",
                            title = skill.name,
                            subtitle = skill.description.ifBlank { "Agent skill" },
                            kind = SlashCommandResolver.Kind.SKILL,
                            group = SlashGroup.SKILLS,
                            icon = Icons.Outlined.Bolt,
                            usage = "[args]",
                            backingSkill = skill
                        )
                    )
                }
            }
        }
    }

    val typing = menu as? SlashCommandResolver.MenuQuery.Typing
    var filter by rememberSaveable { mutableIntStateOf(-1) }
    val groups = remember(entries) { entries.map { it.group }.distinct().sortedBy { it.ordinal } }
    val ranked = remember(entries, typing?.query) {
        typing?.let { t ->
            entries.mapNotNull { e -> slashRank(e, t.query)?.let { e to it } }
                .sortedWith(compareBy({ if (t.query.isEmpty()) it.first.group.ordinal else 0 }, { it.second }))
                .map { it.first }
        }.orEmpty()
    }
    val shown = remember(ranked, filter) {
        if (filter < 0) ranked else ranked.filter { it.group.ordinal == filter }
    }
    val argumentEntry = (menu as? SlashCommandResolver.MenuQuery.Arguments)?.let { args ->
        entries.firstOrNull { e -> (listOf(e.command) + e.aliases).any { it.equals(args.command, ignoreCase = true) } }
    }
    val unknownCommand = (menu as? SlashCommandResolver.MenuQuery.Arguments)?.command?.takeIf {
        argumentEntry == null && it != "/auto"
    }
    val show = expanded && menu != null && (typing != null || argumentEntry?.usage != null || unknownCommand != null)
    val query = typing?.query.orEmpty()

    AnimatedVisibility(
        visible = show,
        enter = expandVertically(spring(dampingRatio = 0.9f, stiffness = 360f), expandFrom = Alignment.Bottom) +
            fadeIn(tween(150)) +
            scaleIn(spring(dampingRatio = 0.9f), initialScale = 0.95f, transformOrigin = TransformOrigin(0.5f, 1f)),
        exit = shrinkVertically(spring(dampingRatio = 0.95f, stiffness = 420f), shrinkTowards = Alignment.Bottom) +
            fadeOut(tween(110)) +
            scaleOut(tween(110), targetScale = 0.97f, transformOrigin = TransformOrigin(0.5f, 1f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Surface(
            color = scheme.surfaceContainerHigh,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomStart = 12.dp, bottomEnd = 12.dp),
            border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
            shadowElevation = 3.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 8.dp)
                    .animateContentSize(spring(dampingRatio = 0.9f))
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 6.dp)
                        .size(width = 32.dp, height = 4.dp)
                        .background(scheme.onSurfaceVariant.copy(alpha = 0.38f), CircleShape)
                )

                when {
                    argumentEntry != null -> SlashMenuRow(
                        entry = argumentEntry,
                        typed = "",
                        highlighted = false,
                        hint = true,
                        shape = slashSegmentShape(first = true, last = true),
                        onClick = null
                    )
                    unknownCommand != null -> SlashMenuNote("Unknown command $unknownCommand. Type / to browse commands and skills.")
                    else -> {
                        if (groups.size > 1 && typing != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SlashFilterChipItem("All", filter < 0, ranked.size) { filter = -1 }
                                groups.forEach { group ->
                                    val count = ranked.count { it.group == group }
                                    if (count > 0 || filter == group.ordinal) {
                                        SlashFilterChipItem(group.label, filter == group.ordinal, count) {
                                            filter = if (filter == group.ordinal) -1 else group.ordinal
                                        }
                                    }
                                }
                            }
                        }

                        if (shown.isEmpty()) {
                            SlashMenuNote("No matching command or skill for \"/$query\"")
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 340.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                itemsIndexed(shown, key = { _, e -> "${e.group.name}_${e.kind.name}_${e.command}" }) { index, entry ->
                                    val previous = shown.getOrNull(index - 1)
                                    val nextEntry = shown.getOrNull(index + 1)
                                    val first = previous == null || (query.isEmpty() && previous.group != entry.group)
                                    val last = nextEntry == null || (query.isEmpty() && nextEntry.group != entry.group)
                                    SlashMenuRow(
                                        entry = entry,
                                        typed = query,
                                        highlighted = query.isNotEmpty() && index == 0,
                                        hint = false,
                                        shape = slashSegmentShape(first, last),
                                        onClick = { onPick(entry) },
                                        modifier = Modifier.padding(top = if (first && index > 0) 8.dp else 0.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MentionSuggestionsSheet(
    files: List<String>,
    query: String,
    visible: Boolean,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val filtered = remember(files, query) {
        if (query.isBlank()) files.take(10)
        else files.filter { it.contains(query, ignoreCase = true) }.take(10)
    }

    AnimatedVisibility(
        visible = visible && filtered.isNotEmpty(),
        enter = expandVertically(spring(dampingRatio = 0.9f), expandFrom = Alignment.Bottom) + fadeIn(tween(140)),
        exit = shrinkVertically(spring(dampingRatio = 0.95f), shrinkTowards = Alignment.Bottom) + fadeOut(tween(110)),
        modifier = modifier.fillMaxWidth()
    ) {
        Surface(
            color = scheme.surfaceContainerHigh,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 12.dp, bottomEnd = 12.dp),
            border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
            shadowElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 4.dp)
                        .size(width = 32.dp, height = 4.dp)
                        .background(scheme.onSurfaceVariant.copy(alpha = 0.38f), CircleShape)
                )
                filtered.forEachIndexed { idx, path ->
                    val shape = slashSegmentShape(first = idx == 0, last = idx == filtered.lastIndex)
                    val dirPart = path.substringBeforeLast('/', "")
                    val filePart = path.substringAfterLast('/')
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(scheme.surfaceContainerLow)
                            .clickable { onPick(path) }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(scheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Description,
                                contentDescription = null,
                                tint = scheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "@$filePart",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (dirPart.isNotEmpty()) {
                                Text(
                                    text = dirPart,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun slashSegmentShape(first: Boolean, last: Boolean): RoundedCornerShape {
    val outer = 18.dp
    val inner = 5.dp
    return RoundedCornerShape(
        topStart = if (first) outer else inner,
        topEnd = if (first) outer else inner,
        bottomStart = if (last) outer else inner,
        bottomEnd = if (last) outer else inner
    )
}

@Composable
private fun SlashFilterChipItem(label: String, selected: Boolean, count: Int, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text("$label  $count", maxLines = 1) },
        shape = CircleShape,
        leadingIcon = {
            AnimatedVisibility(
                visible = selected,
                enter = scaleIn() + fadeIn(),
                exit = scaleOut() + fadeOut()
            ) {
                Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    )
}

@Composable
private fun SlashMenuRow(
    entry: SlashEntry,
    typed: String,
    highlighted: Boolean,
    hint: Boolean,
    shape: RoundedCornerShape,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val (container, tint) = when (entry.group) {
        SlashGroup.COMMANDS -> scheme.secondaryContainer to scheme.onSecondaryContainer
        SlashGroup.INSTALLED_SKILLS -> scheme.primaryContainer to scheme.onPrimaryContainer
        SlashGroup.SKILLS -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        SlashGroup.PROJECT_SKILLS -> scheme.primaryContainer to scheme.onPrimaryContainer
    }
    val fill by animateColorAsState(
        targetValue = if (highlighted) scheme.secondaryContainer.copy(alpha = 0.65f) else scheme.surfaceContainerLow,
        animationSpec = tween(140),
        label = "slash_row_bg"
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fill)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 54.dp)
            .padding(start = 10.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(if (highlighted) scheme.primary else container),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = entry.icon,
                contentDescription = null,
                tint = if (highlighted) scheme.onPrimary else tint,
                modifier = Modifier.size(18.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = buildAnnotatedString {
                    val name = entry.command
                    val at = if (typed.isEmpty()) -1 else name.lowercase().indexOf(typed.lowercase(), startIndex = 1)
                    if (at < 0) {
                        append(name)
                    } else {
                        append(name.substring(0, at))
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = scheme.primary)) {
                            append(name.substring(at, at + typed.length))
                        }
                        append(name.substring(at + typed.length))
                    }
                },
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = entry.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = if (hint) 2 else 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        entry.usage?.let { usage ->
            Surface(
                shape = CircleShape,
                color = if (hint) scheme.primaryContainer else scheme.surfaceContainerHighest,
                contentColor = if (hint) scheme.onPrimaryContainer else scheme.onSurfaceVariant
            ) {
                Text(
                    text = usage,
                    modifier = Modifier
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .widthIn(max = 112.dp),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SlashMenuNote(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.HelpOutline,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

package com.typebetter.keyboard.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.typebetter.keyboard.LearningStatsStore
import com.typebetter.keyboard.PersonalWords
import com.typebetter.keyboard.WordUsageStore
import com.typebetter.personal.CorrectionRule
import com.typebetter.personal.LearningStats
import com.typebetter.personal.RuleCaution
import com.typebetter.personal.LearningStats.Event
import com.typebetter.personal.ManualFixes
import com.typebetter.personal.Source
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.LocalNavController
import dev.patrickgold.florisboard.app.Routes
import dev.patrickgold.florisboard.ime.nlp.latin.LatinLanguageProvider
import dev.patrickgold.florisboard.lib.compose.FlorisScreen
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import org.florisboard.lib.compose.stringRes
import androidx.compose.ui.platform.LocalContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/**
 * "What TypeBetter learned" (David, 2026-12-03, stage 3 of "learn me better"): the answer to "how do I know the
 * learning works?". This week's numbers, the trend of corrections taken back, the fixes it learned from his own
 * hand fixes, the ones it has seen once, and the everyday words that now lead in close calls. Counts only, all
 * on the phone ([LearningStatsStore], [WordUsageStore], [PersonalWords]).
 */
@Composable
fun LearningStatsScreen() = FlorisScreen {
    title = stringRes(R.string.typebetter__learned_title)
    iconSpaceReserved = false

    val navController = LocalNavController.current
    val context = LocalContext.current
    val changes by LearningStatsStore.changes.collectAsState()
    val rules by PersonalWords.rules.collectAsState()

    content {
        val today = LearningStatsStore.today()
        val weeks = remember(changes) { LearningStatsStore.stats.weeks(today) }
        val thisWeek = weeks.lastOrNull() ?: LearningStats.Week(LearningStats.weekStartOf(today), emptyMap())
        val trend = remember(weeks) { LearningStats.undoTrend(weeks) }
        val learned = remember(rules.fixes) {
            rules.fixes.filter { it.source == Source.LEARNED }.sortedByDescending { it.addedAt }
        }
        // Only the ones still remembered: an older one starts over at the next fix ([ManualFixes.FORGET_AFTER_MS]).
        val waiting = remember(rules.manualFixCounts, rules.manualFixSeen) {
            val now = System.currentTimeMillis()
            rules.manualFixCounts.filter { (key, n) ->
                n > 0 && (rules.manualFixSeen[key]?.let { now - it <= ManualFixes.FORGET_AFTER_MS } ?: false)
            }.keys.sorted()
        }
        val lang = remember {
            runCatching {
                LatinLanguageProvider.normalizeLang(context.subtypeManager().value.activeSubtype.primaryLocale.language)
            }.getOrDefault("en")
        }
        val everydayKeys = remember(changes) { WordUsageStore.usage.topWords(lang, 15) }
        // Shown as the dictionary spells them (I, not i), not as they are stored for lookup.
        val everyday by produceState(initialValue = everydayKeys, everydayKeys) {
            val forms = runCatching { context.nlpManager().value.displayFormsOf(everydayKeys.map { it.first }) }.getOrNull()
            value = if (forms == null || forms.size != everydayKeys.size) everydayKeys
            else everydayKeys.mapIndexed { i, (_, n) -> forms[i] to n }
        }
        val leading = remember(changes) { WordUsageStore.usage.wordsWithBoost(lang) }

        TbIntro(
            text = stringRes(R.string.typebetter__learned_intro),
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        )

        // ── This week ──
        TbSectionLabel(stringRes(R.string.typebetter__learned_this_week))
        Card(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatLine(stringRes(R.string.typebetter__learned_words), thisWeek[Event.WORD].toString())
                StatLine(stringRes(R.string.typebetter__learned_auto), thisWeek[Event.AUTO_FIX].toString())
                StatLine(
                    stringRes(R.string.typebetter__learned_undone),
                    thisWeek[Event.UNDONE].toString() + (thisWeek.undoRate?.let { " · ${percent(it)}" } ?: ""),
                )
                StatLine(stringRes(R.string.typebetter__learned_hand), thisWeek[Event.HAND_FIX].toString())
                StatLine(stringRes(R.string.typebetter__learned_new_fixes), thisWeek[Event.LEARNED].toString())
            }
        }
        Text(
            text = when {
                trend == null -> stringRes(R.string.typebetter__learned_trend_unknown)
                trend.second < trend.first -> stringRes(
                    R.string.typebetter__learned_trend_down, "before" to percent(trend.first), "now" to percent(trend.second),
                )
                else -> stringRes(
                    R.string.typebetter__learned_trend_not_down, "before" to percent(trend.first), "now" to percent(trend.second),
                )
            },
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // ── Week by week ──
        val shown = weeks.takeLast(8).reversed().filter { it.counts.isNotEmpty() }
        if (shown.isNotEmpty()) {
            TbSectionLabel(stringRes(R.string.typebetter__learned_weeks))
            val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
            for (week in shown) {
                TbRow(
                    title = stringRes(
                        R.string.typebetter__learned_week_of,
                        "date" to LocalDate.ofEpochDay(week.weekStartDay).format(dateFormat),
                    ),
                    summary = stringRes(
                        R.string.typebetter__learned_week_summary,
                        "auto" to week[Event.AUTO_FIX].toString(),
                        "undone" to (week.undoRate?.let { percent(it) } ?: "–"),
                        "hand" to week[Event.HAND_FIX].toString(),
                        "words" to week[Event.WORD].toString(),
                    ),
                )
            }
        }

        // ── Learned from your fixes ──
        TbSectionLabel(stringRes(R.string.typebetter__corrections_learned))
        if (learned.isEmpty()) {
            TbIntro(
                text = stringRes(R.string.typebetter__learned_none_yet),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        } else {
            for (fix in learned) {
                TbRow(
                    title = "${fix.typed}  →  ${fix.meant}",
                    icon = Icons.Default.AutoFixHigh,
                    summary = if (fix.addedAt > 0L) {
                        stringRes(
                            R.string.typebetter__learned_since,
                            "date" to java.time.Instant.ofEpochMilli(fix.addedAt).atZone(java.time.ZoneId.systemDefault())
                                .toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
                        )
                    } else null,
                    onClick = { navController.navigate(Routes.Settings.TypeBetterCorrections) },
                )
            }
        }
        if (waiting.isNotEmpty()) {
            TbRow(
                title = stringRes(R.string.typebetter__learned_waiting, "count" to waiting.size.toString()),
                summary = waiting.take(8).joinToString("   ") { it.replace("→", " → ") },
            )
        }

        // ── Left as you typed it (the ↶ chip) ──
        val spots = remember(rules.contextBlocks) { rules.contextBlocks.sortedByDescending { it.addedAt } }
        TbSectionLabel(stringRes(R.string.typebetter__learned_spots))
        if (spots.isEmpty()) {
            TbIntro(
                text = stringRes(R.string.typebetter__learned_spots_none),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        } else {
            for (spot in spots) {
                val removeLabel = stringRes(R.string.typebetter__learned_spot_remove)
                TbRow(
                    title = stringRes(R.string.typebetter__learned_spot_title, "typed" to spot.typed, "blocked" to spot.blocked),
                    icon = Icons.AutoMirrored.Filled.Undo,
                    summary = if (spot.after.isEmpty()) {
                        stringRes(R.string.typebetter__learned_spot_start)
                    } else {
                        stringRes(R.string.typebetter__learned_spot_after, "after" to spot.afterShown.ifBlank { spot.after })
                    },
                    trailing = {
                        IconButton(onClick = { PersonalWords.removeContextBlock(spot) }) {
                            Icon(Icons.Default.Close, contentDescription = removeLabel)
                        }
                    },
                )
            }
        }

        // ── Stopped for good (three kept undos of one correction) ──
        val stops = remember(rules.neverChange) {
            rules.neverChange.filter { it.source == Source.LEARNED }.sortedByDescending { it.addedAt }
        }
        if (stops.isNotEmpty()) {
            TbSectionLabel(stringRes(R.string.typebetter__learned_stops))
            for (stop in stops) {
                val removeLabel = stringRes(R.string.typebetter__learned_stop_remove)
                TbRow(
                    title = stringRes(R.string.typebetter__learned_spot_title, "typed" to stop.typed, "blocked" to stop.blocked),
                    icon = Icons.Default.Block,
                    summary = stringRes(R.string.typebetter__learned_stop_summary),
                    trailing = {
                        IconButton(onClick = { PersonalWords.removeLearnedStop(stop.typed, stop.blocked) }) {
                            Icon(Icons.Default.Close, contentDescription = removeLabel)
                        }
                    },
                )
            }
        }

        // ── Which rules fixed words (stage 3 of the ↶ chip) ──
        val recent = remember(weeks) { LearningStats.pool(weeks.takeLast(RuleCaution.WEEKS)) }
        val fromCounts = remember(weeks) { RuleCaution.carefulFromStats(weeks) }
        val careful = remember(weeks, rules.ruleModes) { RuleCaution.careful(weeks, rules.ruleModes) }
        val shownRules = CorrectionRule.entries.filter { rule ->
            recent.ruleAuto(rule) > 0 || rule.id in rules.ruleModes || rule in careful
        }
        TbSectionLabel(stringRes(R.string.typebetter__learned_rules))
        TbIntro(
            text = stringRes(
                if (shownRules.isEmpty()) R.string.typebetter__learned_rules_none else R.string.typebetter__learned_rules_intro,
                "weeks" to RuleCaution.WEEKS.toString(),
            ),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        for (rule in shownRules) {
            val auto = recent.ruleAuto(rule)
            val undone = recent.ruleUndone(rule)
            val counts = stringRes(
                R.string.typebetter__learned_rule_counts,
                "auto" to auto.toString(),
                "undone" to undone.toString(),
            ) + (if (auto >= RuleCaution.MIN_FIXES) " (${percent(100.0 * undone / auto)})" else "")
            val state = when {
                !rule.mayTurnCareful -> stringRes(R.string.typebetter__learned_rule_yours)
                rule.id in rules.ruleModes -> stringRes(
                    when {
                        rule in careful -> R.string.typebetter__learned_rule_careful_you
                        // Pinned on, though you keep taking it back: say so, so the pin is not forgotten.
                        rule in fromCounts -> R.string.typebetter__learned_rule_auto_you_disagree
                        else -> R.string.typebetter__learned_rule_auto_you
                    },
                )
                rule in careful -> stringRes(R.string.typebetter__learned_rule_careful_counts)
                else -> null
            }
            val title = stringRes(ruleName(rule))
            val summary = listOfNotNull(counts, state).joinToString("\n")
            if (!rule.mayTurnCareful) {
                TbRow(title = title, summary = summary)
            } else {
                TbSwitchRow(
                    title = title,
                    summary = summary,
                    checked = rule !in careful,
                    onCheckedChange = { fixesByItself ->
                        // Back to what the counts say: the counts decide again. Otherwise the user's choice holds.
                        val countsSay = rule !in fromCounts
                        PersonalWords.setRuleMode(
                            rule,
                            when {
                                fixesByItself == countsSay -> null
                                fixesByItself -> RuleCaution.MODE_AUTO
                                else -> RuleCaution.MODE_CAREFUL
                            },
                        )
                    },
                )
            }
        }

        // ── Your everyday words ──
        TbSectionLabel(stringRes(R.string.typebetter__learned_everyday))
        if (everyday.isEmpty()) {
            TbIntro(
                text = stringRes(R.string.typebetter__learned_everyday_none),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        } else {
            TbIntro(
                text = stringRes(R.string.typebetter__learned_everyday_intro, "count" to leading.toString()),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            Text(
                text = everyday.joinToString("   ·   ") { (w, n) -> "$w $n" },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                fontSize = 15.sp,
                lineHeight = 24.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        TbIntro(
            text = stringRes(R.string.typebetter__learned_privacy),
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp),
        )
    }
}

@Composable
private fun StatLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 15.sp)
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

private fun percent(value: Double): String = "${value.roundToInt()} %"

/** The plain name of a [CorrectionRule], as the stats screen shows it. */
private fun ruleName(rule: CorrectionRule): Int = when (rule) {
    CorrectionRule.KEY_SLIP -> R.string.typebetter__rule_key
    CorrectionRule.CONTEXT_SLIP -> R.string.typebetter__rule_context
    CorrectionRule.CLEAR_LEAD -> R.string.typebetter__rule_lead
    CorrectionRule.OWN_WORD_SLIP -> R.string.typebetter__rule_own
    CorrectionRule.MISSING_SPACE -> R.string.typebetter__rule_space
    CorrectionRule.APOSTROPHE -> R.string.typebetter__rule_apostrophe
    CorrectionRule.REAL_WORD -> R.string.typebetter__rule_realword
    CorrectionRule.SOUND_ALIKE -> R.string.typebetter__rule_sound
    CorrectionRule.ACCENTS -> R.string.typebetter__rule_accents
    CorrectionRule.NEXT_WORD -> R.string.typebetter__rule_nextword
    CorrectionRule.MINE -> R.string.typebetter__rule_mine
}

package com.chavan.wisp.feature.home.presentation

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.chavan.wisp.R
import com.chavan.wisp.core.designsystem.component.EmptyState
import com.chavan.wisp.core.designsystem.component.GroupedSection
import com.chavan.wisp.core.designsystem.component.IconTile
import com.chavan.wisp.core.designsystem.component.RowDivider
import com.chavan.wisp.core.designsystem.component.ScreenHeader
import com.chavan.wisp.core.designsystem.theme.LocalGroupedColors
import com.chavan.wisp.core.designsystem.theme.Spacing
import com.chavan.wisp.core.designsystem.theme.StatusColors
import com.chavan.wisp.feature.activity.presentation.TaskRow
import com.chavan.wisp.feature.agent.domain.TaskRecord
import com.chavan.wisp.feature.agent.service.RunState
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun HomeScreen(
    onAddKey: () -> Unit,
    onSeeAll: () -> Unit,
    onOpenTask: (TaskRecord) -> Unit,
    vm: HomeViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val s = state
    val activity = LocalContext.current as? Activity
    var goal by rememberSaveable { mutableStateOf("") }

    LazyColumn(
        Modifier.fillMaxSize().background(LocalGroupedColors.current.screen),
        contentPadding = PaddingValues(bottom = Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(Spacing.section),
    ) {
        stickyHeader(key = "header") { ScreenHeader(stringResource(greeting()), LocalDate.now().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))) }
        if (s == null) return@LazyColumn
        if (!s.serviceOn || !s.ready) {
            item(key = "status") { StatusCard(s.serviceOn, s.ready, onAddKey) }
        } else {
            item(key = "ask") {
                AskCard(
                    goal = goal,
                    onGoal = { goal = it },
                    run = s.run,
                    onGo = {
                        // The agent works on whatever is in front, so step aside to the app the user came from.
                        if (vm.start(goal)) { goal = ""; activity?.moveTaskToBack(true) }
                    },
                    onStop = vm::stop,
                )
            }
            item(key = "try") {
                GroupedSection(stringResource(R.string.try_these)) {
                    stringArrayResource(R.array.examples).forEachIndexed { i, example ->
                        if (i > 0) RowDivider()
                        ExampleRow(example) { goal = example }
                    }
                }
            }
        }
        item(key = "recent") {
            GroupedSection(stringResource(R.string.recent)) {
                if (s.recent.isEmpty()) {
                    EmptyState(Icons.Rounded.History, stringResource(R.string.no_tasks_title), stringResource(R.string.no_tasks_body))
                } else {
                    s.recent.forEachIndexed { i, r ->
                        if (i > 0) RowDivider()
                        TaskRow(r) { onOpenTask(r) }
                    }
                    RowDivider(inset = Spacing.md)
                    TextButton(onClick = onSeeAll, modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.xs)) {
                        Text(stringResource(R.string.see_all))
                    }
                }
            }
        }
    }
}

@Composable
private fun AskCard(goal: String, onGoal: (String) -> Unit, run: RunState, onGo: () -> Unit, onStop: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val working = run is RunState.Working || run is RunState.Confirm || run is RunState.Ask
    Column(
        Modifier
            .padding(horizontal = Spacing.md)
            .fillMaxWidth()
            .background(LocalGroupedColors.current.card, MaterialTheme.shapes.extraLarge)
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        if (working) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                CircularProgressIndicator(Modifier.padding(Spacing.xxs), strokeWidth = 2.dp)
                Text(
                    (run as? RunState.Working)?.let { w -> w.status?.let { stringResource(R.string.status_step, w.step, it) } ?: stringResource(R.string.status_thinking, w.step) }
                        ?: stringResource(R.string.status_waiting),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.Reject); onStop() }) {
                    Text(stringResource(R.string.stop), color = StatusColors.Stop)
                }
            }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            TextField(
                value = goal,
                onValueChange = onGoal,
                placeholder = { Text(stringResource(R.string.prompt_hint)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (goal.isNotBlank()) onGo() }),
                maxLines = 3,
                shape = MaterialTheme.shapes.large,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = LocalGroupedColors.current.screen,
                    unfocusedContainerColor = LocalGroupedColors.current.screen,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            )
            FilledIconButton(
                onClick = { haptic.performHapticFeedback(HapticFeedbackType.Confirm); onGo() },
                enabled = goal.isNotBlank(),
                modifier = Modifier.heightIn(min = 56.dp),
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = stringResource(R.string.go))
            }
        }
        lastResult(run)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Text(stringResource(R.string.ask_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun lastResult(run: RunState): String? = when (run) {
    is RunState.Finished -> run.message.ifBlank { null }
    is RunState.Failed -> stringResource(R.string.status_error, run.reason)
    RunState.NotSetUp -> stringResource(R.string.status_no_setup)
    else -> null
}

@Composable
private fun ExampleRow(text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        IconTile(Icons.Rounded.AutoAwesome)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun greeting(): Int = when (LocalTime.now().hour) {
    in 5..11 -> R.string.greeting_morning
    in 12..16 -> R.string.greeting_afternoon
    else -> R.string.greeting_evening
}

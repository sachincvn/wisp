package com.chavan.wisp.feature.activity.presentation

import android.app.Application
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.chavan.wisp.R
import com.chavan.wisp.core.designsystem.component.EmptyState
import com.chavan.wisp.core.designsystem.component.GroupedSection
import com.chavan.wisp.core.designsystem.component.RowDivider
import com.chavan.wisp.core.designsystem.component.ScreenHeader
import com.chavan.wisp.core.designsystem.component.WispSheet
import com.chavan.wisp.core.designsystem.theme.LocalGroupedColors
import com.chavan.wisp.core.designsystem.theme.Spacing
import com.chavan.wisp.core.designsystem.theme.StatusColors
import com.chavan.wisp.feature.agent.data.TaskLog
import com.chavan.wisp.feature.agent.domain.TaskRecord
import com.chavan.wisp.feature.agent.domain.usd
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.NumberFormat

class ActivityViewModel(app: Application) : AndroidViewModel(app) {
    private val log = TaskLog(app)
    val records: StateFlow<List<TaskRecord>?> = log.records.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun clear() { viewModelScope.launch { log.clear() } }
}

@Composable
fun ActivityScreen(openTaskId: Long? = null, vm: ActivityViewModel = viewModel()) {
    val records by vm.records.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(openTaskId) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val list = records

    LazyColumn(
        Modifier.fillMaxSize().background(LocalGroupedColors.current.screen),
        contentPadding = PaddingValues(bottom = Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(Spacing.section),
    ) {
        stickyHeader(key = "header") {
            ScreenHeader(
                stringResource(R.string.tab_activity),
                pluralStringResource(R.plurals.tasks, list?.size ?: 0, list?.size ?: 0),
                action = if (list.isNullOrEmpty()) null else {
                    { IconButton(onClick = { confirmClear = true }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.clear_history)) } }
                },
            )
        }
        if (list == null) return@LazyColumn
        if (list.isEmpty()) {
            item(key = "empty") { EmptyState(Icons.Rounded.History, stringResource(R.string.no_tasks_title), stringResource(R.string.no_tasks_body)) }
        } else {
            item(key = "list") {
                GroupedSection(stringResource(R.string.all_tasks)) {
                    list.forEachIndexed { i, r ->
                        if (i > 0) RowDivider()
                        TaskRow(r) { open = r.id }
                    }
                }
            }
        }
    }

    list?.firstOrNull { it.id == open }?.let { TaskSheet(it, onClose = { open = null }) }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.clear_history_title)) },
            text = { Text(stringResource(R.string.clear_history_body)) },
            confirmButton = { TextButton(onClick = { vm.clear(); confirmClear = false }) { Text(stringResource(R.string.clear), color = StatusColors.Stop) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun TaskSheet(r: TaskRecord, onClose: () -> Unit) {
    val context = LocalContext.current
    val nf = NumberFormat.getIntegerInstance()
    WispSheet(r.goal, onDismiss = onClose) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            OutcomeTile(r.outcome)
            Text(outcomeLine(r), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        }
        Column(Modifier.fillMaxWidth().background(LocalGroupedColors.current.card, MaterialTheme.shapes.large)) {
            Fact(stringResource(R.string.fact_when), DateUtils.formatDateTime(context, r.id, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME))
            RowDivider(inset = Spacing.md)
            Fact(stringResource(R.string.fact_steps), stepsLine(r))
            RowDivider(inset = Spacing.md)
            Fact(stringResource(R.string.fact_cost), usd(r.costMicros))
            RowDivider(inset = Spacing.md)
            Fact(stringResource(R.string.fact_tokens), nf.format(r.tokens))
            RowDivider(inset = Spacing.md)
            Fact(stringResource(R.string.fact_time), DateUtils.formatElapsedTime(r.durationMs / 1000))
            if (r.steps > 0) {
                RowDivider(inset = Spacing.md)
                Fact(stringResource(R.string.fact_avg_step), seconds(r.durationMs / r.steps))
                RowDivider(inset = Spacing.md)
                Fact(stringResource(R.string.fact_model_time), seconds(r.modelMs))
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.sm)) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun seconds(ms: Long) = String.format(java.util.Locale.getDefault(), "%.1f s", ms / 1000.0)

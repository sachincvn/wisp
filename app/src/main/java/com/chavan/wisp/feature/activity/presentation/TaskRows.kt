package com.chavan.wisp.feature.activity.presentation

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chavan.wisp.R
import com.chavan.wisp.core.designsystem.component.IconTile
import com.chavan.wisp.core.designsystem.theme.Spacing
import com.chavan.wisp.core.designsystem.theme.StatusColors
import com.chavan.wisp.feature.agent.domain.Outcome
import com.chavan.wisp.feature.agent.domain.TaskRecord

@Composable
fun TaskRow(record: TaskRecord, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        OutcomeTile(record.outcome)
        Column(Modifier.weight(1f)) {
            Text(record.goal, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                outcomeLine(record),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            DateUtils.getRelativeTimeSpanString(record.id, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun OutcomeTile(outcome: Outcome) = when (outcome) {
    Outcome.DONE -> IconTile(Icons.Rounded.CheckCircle, StatusColors.Granted)
    Outcome.FAILED -> IconTile(Icons.Rounded.ErrorOutline, StatusColors.Stop)
    Outcome.STOPPED -> IconTile(Icons.Rounded.StopCircle, MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun outcomeLine(record: TaskRecord): String = record.message.ifBlank {
    stringResource(
        when (record.outcome) {
            Outcome.DONE -> R.string.outcome_done
            Outcome.FAILED -> R.string.outcome_failed
            Outcome.STOPPED -> R.string.outcome_stopped
        },
    )
}

@Composable
fun stepsLine(record: TaskRecord): String = pluralStringResource(R.plurals.steps, record.steps, record.steps)

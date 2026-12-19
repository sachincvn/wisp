package com.chavan.wisp.feature.home.presentation

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.chavan.wisp.R
import com.chavan.wisp.core.designsystem.component.IconTile
import com.chavan.wisp.core.designsystem.component.PrimaryButton
import com.chavan.wisp.core.designsystem.theme.LocalGroupedColors
import com.chavan.wisp.core.designsystem.theme.Spacing
import com.chavan.wisp.core.designsystem.theme.StatusColors

@Composable
fun StatusCard(serviceOn: Boolean, ready: Boolean, onAddKey: () -> Unit) {
    val context = LocalContext.current
    val (icon, tint, title, body) = when {
        !serviceOn -> Quad(Icons.Rounded.AccessibilityNew, StatusColors.Warning, R.string.status_card_off_title, R.string.status_card_off_body)
        !ready -> Quad(Icons.Rounded.Key, StatusColors.Warning, R.string.status_card_key_title, R.string.status_card_key_body)
        else -> Quad(Icons.Rounded.CheckCircle, StatusColors.Granted, R.string.status_card_ready_title, R.string.status_card_ready_body)
    }
    Column(
        Modifier
            .padding(horizontal = Spacing.md)
            .fillMaxWidth()
            .background(LocalGroupedColors.current.card, MaterialTheme.shapes.extraLarge)
            .padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            IconTile(icon, tint, size = 44)
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        when {
            !serviceOn -> {
                PrimaryButton(stringResource(R.string.turn_on), onClick = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                })
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Text(stringResource(R.string.access_restricted_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            !ready -> PrimaryButton(stringResource(R.string.add_key), onClick = onAddKey)
        }
    }
}

private data class Quad(val icon: ImageVector, val tint: Color, @StringRes val title: Int, @StringRes val body: Int)

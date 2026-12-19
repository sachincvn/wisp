package com.chavan.wisp.feature.settings.presentation

import android.content.Intent
import android.net.Uri
import com.chavan.wisp.BuildConfig
import com.chavan.wisp.core.designsystem.component.ScreenHeader
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.ui.res.stringArrayResource
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Stairs
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.chavan.wisp.R
import com.chavan.wisp.core.designsystem.component.GroupedSection
import com.chavan.wisp.core.designsystem.component.IconTile
import com.chavan.wisp.core.designsystem.component.PrimaryButton
import com.chavan.wisp.core.designsystem.component.RowDivider
import com.chavan.wisp.core.designsystem.component.SettingsRow
import com.chavan.wisp.core.designsystem.component.WispSheet
import com.chavan.wisp.core.designsystem.theme.LocalGroupedColors
import com.chavan.wisp.core.designsystem.theme.Spacing
import com.chavan.wisp.core.designsystem.theme.StatusColors
import com.chavan.wisp.feature.agent.domain.AgentSettings
import com.chavan.wisp.feature.agent.domain.Limits
import com.chavan.wisp.feature.agent.domain.Provider
import kotlinx.coroutines.android.awaitFrame
import java.text.NumberFormat
import androidx.compose.material.icons.rounded.Payments
import com.chavan.wisp.feature.agent.domain.Price
import com.chavan.wisp.feature.agent.domain.builtInPrice
import com.chavan.wisp.feature.agent.domain.toMicros
import com.chavan.wisp.feature.agent.domain.toUsd
import com.chavan.wisp.feature.agent.domain.usd
import java.math.BigDecimal

private enum class Sheet { JEV_KEY, JEV, PROVIDER, MODEL, KEY, BASE_URL, PRICE, REPLY, TASK, DAY, STEPS }

@Composable
fun SettingsScreen(openKey: Boolean = false, vm: SettingsViewModel = viewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val serviceOn by vm.serviceOn.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf(if (openKey) Sheet.KEY else null) }
    var privacy by rememberSaveable { mutableStateOf(false) }

    val s = settings
    LazyColumn(
        Modifier.fillMaxSize().background(LocalGroupedColors.current.screen),
        contentPadding = PaddingValues(bottom = Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(Spacing.section),
    ) {
        stickyHeader(key = "header") { ScreenHeader(stringResource(R.string.tab_settings), stringResource(R.string.version, BuildConfig.VERSION_NAME)) }
        if (s == null) return@LazyColumn
        item(key = "access") { AccessSection(serviceOn) }
        item(key = "model") { ModelSection(s) { sheet = it } }
        item(key = "limits") { LimitsSection(s.limits, today.spentMicros) { sheet = it } }
        item(key = "about") { AboutSection(onPrivacy = { privacy = true }) }
    }

    if (s != null) sheet?.let { open -> EditSheet(open, s, vm, onClose = { sheet = null }) }
    if (privacy) PrivacySheet(onClose = { privacy = false })
}

@Composable
private fun AccessSection(serviceOn: Boolean) {
    val context = LocalContext.current
    GroupedSection(
        stringResource(R.string.section_access),
        footer = if (!serviceOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) stringResource(R.string.access_restricted_hint) else null,
    ) {
        SettingsRow(
            Icons.Rounded.AccessibilityNew,
            stringResource(R.string.access_row),
            stringResource(if (serviceOn) R.string.access_on else R.string.access_off),
            valueColor = if (serviceOn) StatusColors.Granted else StatusColors.Warning,
        ) { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

@Composable
private fun AboutSection(onPrivacy: () -> Unit) {
    val context = LocalContext.current
    GroupedSection(stringResource(R.string.section_about)) {
        SettingsRow(Icons.Rounded.Code, stringResource(R.string.source_code), stringResource(R.string.source_value)) {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.REPO_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        RowDivider()
        SettingsRow(Icons.Rounded.Shield, stringResource(R.string.privacy), onClick = onPrivacy)
    }
}

@Composable
private fun PrivacySheet(onClose: () -> Unit) {
    WispSheet(stringResource(R.string.privacy), onDismiss = onClose) {
        stringArrayResource(R.array.privacy_points).forEach {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text("•", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                Text(it, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun ModelSection(s: AgentSettings, open: (Sheet) -> Unit) {
    GroupedSection(stringResource(R.string.section_model), footer = stringResource(R.string.model_footer)) {
        SettingsRow(Icons.Rounded.Hub, stringResource(R.string.provider_label), s.provider.label) { open(Sheet.PROVIDER) }
        RowDivider()
        SettingsRow(Icons.Rounded.AutoAwesome, stringResource(R.string.model_label), s.effectiveModel.ifBlank { stringResource(R.string.not_set) }) { open(Sheet.MODEL) }
        RowDivider()
        SettingsRow(
            Icons.Rounded.Key,
            stringResource(R.string.key_label),
            stringResource(if (s.apiKey.isNotBlank()) R.string.key_saved_value else R.string.add_key),
            valueColor = if (s.apiKey.isNotBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        ) { open(Sheet.KEY) }
        RowDivider()
        val price = s.price
        SettingsRow(
            Icons.Rounded.Payments,
            stringResource(R.string.price_label),
            price?.let { stringResource(R.string.price_value, money(it.inputPerMillion), money(it.outputPerMillion)) } ?: stringResource(R.string.price_set),
            valueColor = if (price != null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        ) { open(Sheet.PRICE) }
        RowDivider()
        SettingsRow(Icons.Rounded.Bolt, stringResource(R.string.jev_label),
            stringResource(if (s.useJev) R.string.jev_on else R.string.jev_off)) { open(if (s.jevKey.isBlank()) Sheet.JEV_KEY else Sheet.JEV) }
        RowDivider()
        SettingsRow(Icons.Rounded.Key, stringResource(R.string.jev_key),
            stringResource(if (s.jevKey.isBlank()) R.string.add_key else R.string.key_saved_value)) { open(Sheet.JEV_KEY) }
        if (s.provider == Provider.CUSTOM) {
            RowDivider()
            SettingsRow(Icons.Rounded.Link, stringResource(R.string.base_url_label), s.effectiveBaseUrl.removePrefix("https://").removePrefix("http://")) { open(Sheet.BASE_URL) }
        }
    }
}

@Composable
private fun LimitsSection(l: Limits, spentMicros: Long, open: (Sheet) -> Unit) {
    val nf = remember { NumberFormat.getIntegerInstance() }
    GroupedSection(stringResource(R.string.section_limits), footer = stringResource(R.string.limits_footer)) {
        SpendRow(spentMicros, l.dayMicros)
        RowDivider(inset = Spacing.md)
        SettingsRow(Icons.Rounded.Bolt, stringResource(R.string.limit_task), usd(l.taskMicros)) { open(Sheet.TASK) }
        RowDivider()
        SettingsRow(Icons.Rounded.Today, stringResource(R.string.limit_day), usd(l.dayMicros)) { open(Sheet.DAY) }
        RowDivider()
        SettingsRow(Icons.Rounded.Notes, stringResource(R.string.limit_reply), stringResource(R.string.tokens_value, nf.format(l.maxReplyTokens))) { open(Sheet.REPLY) }
        RowDivider()
        SettingsRow(Icons.Rounded.Stairs, stringResource(R.string.limit_steps), nf.format(l.maxSteps)) { open(Sheet.STEPS) }
    }
}

@Composable
fun SpendRow(spentMicros: Long, dayMicros: Long) {
    Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(stringResource(R.string.spent_today), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                stringResource(R.string.spent_of, usd(spentMicros), usd(dayMicros)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LinearProgressIndicator(
            progress = { (spentMicros.toFloat() / dayMicros.coerceAtLeast(1)).coerceIn(0f, 1f) },
            trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
            drawStopIndicator = {},
            gapSize = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun money(v: Double) = "$" + BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()

@Composable
private fun EditSheet(sheet: Sheet, s: AgentSettings, vm: SettingsViewModel, onClose: () -> Unit) {
    when (sheet) {
        Sheet.JEV_KEY -> TextSheet(
            R.string.jev_key, "", placeholder = stringResource(R.string.key_placeholder, "TypeSafe"),
            secret = true, note = stringResource(R.string.jev_note), onClose = onClose,
        ) { vm.setJevKey(it) }
        Sheet.JEV -> WispSheet(stringResource(R.string.jev_label), onDismiss = onClose) {
            Column {
                Text(stringResource(R.string.jev_note), style = MaterialTheme.typography.bodyMedium)
                ChoiceRow(stringResource(R.string.jev_off), !s.jevEnabled) {
                    vm.update { it.copy(jevEnabled = false) }
                    onClose()
                }
                ChoiceRow(stringResource(R.string.jev_on), s.jevEnabled) {
                    if (s.jevKey.isNotBlank()) vm.update { it.copy(jevEnabled = true) }
                    onClose()
                }
            }
        }
        Sheet.PROVIDER -> WispSheet(stringResource(R.string.provider_label), onDismiss = onClose) {
            Column(Modifier.background(LocalGroupedColors.current.card, MaterialTheme.shapes.large)) {
                Provider.entries.forEachIndexed { i, p ->
                    if (i > 0) RowDivider()
                    ChoiceRow(p.label, selected = p == s.provider) {
                        if (p != s.provider) vm.update { it.copy(provider = p, model = "", baseUrl = "", customPrice = null) }
                        onClose()
                    }
                }
            }
        }
        Sheet.MODEL -> TextSheet(
            R.string.model_label, s.model, placeholder = s.provider.defaultModel, suggestions = s.provider.models,
            onClose = onClose,
        ) { v -> vm.update { it.copy(model = v, customPrice = null) } }
        Sheet.KEY -> TextSheet(
            R.string.key_label, "", placeholder = stringResource(R.string.key_placeholder, s.provider.label), secret = true,
            note = stringResource(R.string.key_note), onClose = onClose,
        ) { v -> vm.update(newKey = v) }
        Sheet.BASE_URL -> TextSheet(R.string.base_url_label, s.baseUrl, placeholder = s.provider.baseUrl, keyboard = KeyboardType.Uri, onClose = onClose) { v ->
            vm.update { it.copy(baseUrl = v) }
        }
        Sheet.PRICE -> PriceSheet(s, onClose) { input, output -> vm.update { it.copy(customPrice = Price(input, output)) } }
        Sheet.REPLY -> NumberSheet(R.string.limit_reply, s.limits.maxReplyTokens.toString(), R.string.limit_reply_note, onClose) { n -> vm.updateLimits { it.copy(maxReplyTokens = n.toInt()) } }
        Sheet.TASK -> NumberSheet(R.string.limit_task, plain(s.limits.taskMicros), R.string.limit_task_note, onClose, money = true) { n -> vm.updateLimits { it.copy(taskMicros = n.toMicros()) } }
        Sheet.DAY -> NumberSheet(R.string.limit_day, plain(s.limits.dayMicros), R.string.limit_day_note, onClose, money = true) { n -> vm.updateLimits { it.copy(dayMicros = n.toMicros()) } }
        Sheet.STEPS -> NumberSheet(R.string.limit_steps, s.limits.maxSteps.toString(), R.string.limit_steps_note, onClose) { n -> vm.updateLimits { it.copy(maxSteps = n.toInt()) } }
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.RadioButton) { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); onClick() }
            .padding(horizontal = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        RadioButton(selected = selected, onClick = null)
    }
}

@Composable
private fun TextSheet(
    @StringRes title: Int,
    initial: String,
    placeholder: String,
    onClose: () -> Unit,
    suggestions: List<String> = emptyList(),
    secret: Boolean = false,
    note: String? = null,
    keyboard: KeyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
    onSave: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    WispSheet(
        stringResource(title),
        onDismiss = onClose,
        actionText = stringResource(R.string.save),
        actionEnabled = !secret || value.isNotBlank(),
        onAction = { onSave(value.trim()); onClose() },
    ) {
        PillField(value, { value = it }, placeholder, secret, keyboard, Modifier.focusRequester(focus))
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (suggestions.isNotEmpty()) {
            Column(Modifier.background(LocalGroupedColors.current.card, MaterialTheme.shapes.large)) {
                suggestions.forEachIndexed { i, m ->
                    if (i > 0) RowDivider()
                    ChoiceRow(m, selected = value.ifBlank { placeholder } == m) { value = m }
                }
            }
        }
    }
    LaunchedEffect(Unit) { awaitFrame(); runCatching { focus.requestFocus() } }
}

private fun plain(micros: Long) = BigDecimal.valueOf(micros.toUsd()).stripTrailingZeros().toPlainString()

private fun cleanNumber(v: String, decimal: Boolean): String {
    val kept = v.filter { it.isDigit() || (decimal && it == '.') }
    val dot = kept.indexOf('.')
    val oneDot = if (dot < 0) kept else kept.substring(0, dot + 1) + kept.substring(dot + 1).replace(".", "")
    return oneDot.take(9)
}

@Composable
private fun NumberSheet(
    @StringRes title: Int,
    initial: String,
    @StringRes note: Int,
    onClose: () -> Unit,
    money: Boolean = false,
    onSave: (Double) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    WispSheet(
        stringResource(title),
        onDismiss = onClose,
        actionText = stringResource(R.string.save),
        actionEnabled = value.toDoubleOrNull() != null,
        onAction = { value.toDoubleOrNull()?.let(onSave); onClose() },
    ) {
        PillField(
            value, { v -> value = cleanNumber(v, money) }, "", false,
            if (money) KeyboardType.Decimal else KeyboardType.Number, Modifier.focusRequester(focus),
            prefix = if (money) "$" else null,
        )
        Text(stringResource(note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    LaunchedEffect(Unit) { awaitFrame(); runCatching { focus.requestFocus() } }
}

@Composable
private fun PriceSheet(s: AgentSettings, onClose: () -> Unit, onSave: (Double, Double) -> Unit) {
    val current = s.price
    var input by rememberSaveable { mutableStateOf(current?.inputPerMillion?.let { BigDecimal.valueOf(it).stripTrailingZeros().toPlainString() }.orEmpty()) }
    var output by rememberSaveable { mutableStateOf(current?.outputPerMillion?.let { BigDecimal.valueOf(it).stripTrailingZeros().toPlainString() }.orEmpty()) }
    WispSheet(
        stringResource(R.string.price_title, s.effectiveModel),
        onDismiss = onClose,
        actionText = stringResource(R.string.save),
        actionEnabled = input.toDoubleOrNull() != null && output.toDoubleOrNull() != null,
        onAction = { onSave(input.toDouble(), output.toDouble()); onClose() },
    ) {
        Text(stringResource(R.string.price_input), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PillField(input, { input = cleanNumber(it, true) }, "", false, KeyboardType.Decimal, Modifier, prefix = "$")
        Text(stringResource(R.string.price_output), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PillField(output, { output = cleanNumber(it, true) }, "", false, KeyboardType.Decimal, Modifier, prefix = "$")
        Text(
            stringResource(if (builtInPrice(s.effectiveModel) != null) R.string.price_note_builtin else R.string.price_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PillField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    secret: Boolean,
    keyboard: KeyboardType,
    modifier: Modifier,
    prefix: String? = null,
) {
    TextField(
        value = value,
        onValueChange = onChange,
        prefix = prefix?.let { { Text(it) } },
        placeholder = { if (placeholder.isNotEmpty()) Text(placeholder) },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false),
        shape = MaterialTheme.shapes.large,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = LocalGroupedColors.current.card,
            unfocusedContainerColor = LocalGroupedColors.current.card,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
    )
}

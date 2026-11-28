package dev.codacom.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import dev.codacom.R
import dev.codacom.api.FormField
import dev.codacom.api.FormInfo
import dev.codacom.api.FormOption
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull

/**
 * Renders a pending OpenCode form ("question" tool and friends) and sends the
 * answer back as `{ "answer": { key: value } }`.
 */
@Composable
fun FormCard(form: FormInfo, onSubmit: (JsonObject) -> Unit) {
    val context = LocalContext.current
    val answers = remember(form.id) { mutableStateMapOf<String, JsonElement>() }
    var error by remember(form.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(form.id) {
        form.fields.forEach { field ->
            val default = field.default
            if (default != null && default !is JsonNull) answers[field.key] = default
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.agent_question), style = MaterialTheme.typography.titleSmall)
            Text(form.title, style = MaterialTheme.typography.bodyMedium)

            form.fields.forEach { field ->
                if (field.hidden) return@forEach
                if (!isVisible(field, answers)) return@forEach
                FieldInput(field = field, value = answers[field.key]) { value -> answers[field.key] = value }
            }

            error?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(
                    onClick = {
                        val missing = form.fields.firstOrNull { field ->
                            field.required && !field.hidden && isVisible(field, answers) &&
                                isBlank(answers[field.key])
                        }
                        if (missing != null) {
                            error = context.getString(R.string.form_field_required, missing.title ?: missing.key)
                            return@Button
                        }
                        error = null
                        onSubmit(
                            buildJsonObject {
                                form.fields.forEach { field ->
                                    val value = answers[field.key] ?: return@forEach
                                    put(field.key, coerce(field, value))
                                }
                            },
                        )
                    },
                ) { Text(stringResource(R.string.action_answer)) }
            }
        }
    }
}

@Composable
private fun FieldInput(field: FormField, value: JsonElement?, onChange: (JsonElement) -> Unit) {
    val label = field.title ?: field.key
    when (field.type) {
        "boolean" -> Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyMedium)
                field.description?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Switch(
                checked = (value as? JsonPrimitive)?.contentOrNull == "true",
                onCheckedChange = { onChange(JsonPrimitive(it)) },
            )
        }

        "multiselect" -> {
            ChoiceChips(
                label = label,
                description = field.description,
                options = field.options,
                selected = (value as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet().orEmpty(),
                multiple = true,
                onSelect = { option, checked ->
                    val current = (value as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty().toMutableSet()
                    if (checked) current += option else current -= option
                    onChange(JsonArray(current.map { JsonPrimitive(it) }))
                },
            )
        }

        "number", "integer" -> OutlinedTextField(
            value = (value as? JsonPrimitive)?.contentOrNull.orEmpty(),
            onValueChange = { text ->
                val clean = text.filter { it.isDigit() || it == '-' || (field.type == "number" && (it == '.' || it == ',')) }
                    .replace(',', '.')
                val asNumber = clean.toDoubleOrNull()
                if (asNumber == null) onChange(JsonPrimitive(clean)) else onChange(JsonPrimitive(asNumber))
            },
            label = { Text(label) },
            supportingText = field.description?.let { { Text(it) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )

        "external" -> Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(field.description ?: label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            val handler = LocalUriHandler.current
            TextButton(onClick = { field.url?.let { runCatching { handler.openUri(it) } } }) {
                Text(stringResource(R.string.action_open))
            }
        }

        else -> {
            if (field.options.isNotEmpty()) {
                ChoiceChips(
                    label = label,
                    description = field.description,
                    options = field.options,
                    selected = setOfNotNull((value as? JsonPrimitive)?.contentOrNull),
                    multiple = false,
                    onSelect = { option, checked ->
                        if (checked) onChange(JsonPrimitive(option)) else onChange(JsonPrimitive(""))
                    },
                )
            } else {
                OutlinedTextField(
                    value = (value as? JsonPrimitive)?.contentOrNull.orEmpty(),
                    onValueChange = { onChange(JsonPrimitive(it)) },
                    label = { Text(label) },
                    placeholder = field.placeholder?.let { { Text(it) } },
                    supportingText = field.description?.let { { Text(it) } },
                    minLines = 1,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceChips(
    label: String,
    description: String?,
    options: List<FormOption>,
    selected: Set<String>,
    multiple: Boolean,
    onSelect: (value: String, checked: Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        description?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            options.forEach { option ->
                val checked = option.value in selected
                FilterChip(
                    selected = checked,
                    onClick = {
                        when {
                            multiple -> onSelect(option.value, !checked)
                            else -> onSelect(option.value, true)
                        }
                    },
                    label = { Text(option.label.ifBlank { option.value }) },
                )
            }
        }
    }
}

/** Numeric fields are typed as text in the UI, so convert at submit time. */
private fun coerce(field: FormField, value: JsonElement): JsonElement {
    val text = (value as? JsonPrimitive)?.contentOrNull ?: return value
    return when (field.type) {
        "number" -> text.toDoubleOrNull()?.let { JsonPrimitive(it) } ?: value
        "integer" -> text.toIntOrNull()?.let { JsonPrimitive(it) } ?: value
        else -> value
    }
}

private fun isBlank(value: JsonElement?): Boolean = when (value) {
    null, is JsonNull -> true
    is JsonArray -> value.isEmpty()
    is JsonPrimitive -> value.contentOrNull.isNullOrBlank()
    else -> false
}

/** Evaluates the `when` conditions of a field against the current answers. */
private fun isVisible(field: FormField, answers: Map<String, JsonElement>): Boolean =
    field.conditions.all { condition ->
        val current = (answers[condition.key] as? JsonPrimitive)?.contentOrNull
        val expected = (condition.value as? JsonPrimitive)?.contentOrNull
        when (condition.op) {
            "neq" -> current != expected
            else -> current == expected
        }
    }

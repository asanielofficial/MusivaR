package com.varispeed.player.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.input.ImeAction

/** Search box with a search icon and a clear button. Luna draws it as a white sunken field. */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    val luna = LocalLuna.current
    val colors = if (luna.enabled) {
        OutlinedTextFieldDefaults.colors(
            focusedContainerColor = luna.list, unfocusedContainerColor = luna.list,
            focusedTextColor = luna.text, unfocusedTextColor = luna.text,
            unfocusedBorderColor = if (luna.flat) luna.p.dark else Color.Transparent,
            focusedBorderColor = if (luna.flat) luna.p.wave else Color.Transparent,
            focusedLeadingIconColor = luna.text, unfocusedLeadingIconColor = luna.text,
            focusedTrailingIconColor = luna.text, unfocusedTrailingIconColor = luna.text,
            focusedPlaceholderColor = luna.text.copy(alpha = 0.6f),
            unfocusedPlaceholderColor = luna.text.copy(alpha = 0.6f),
        )
    } else {
        OutlinedTextFieldDefaults.colors()
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        placeholder = { Text(hint, maxLines = 1) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) { Icon(Icons.Filled.Clear, "Clear search") }
            }
        },
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Search),
        colors = colors,
        shape = if (luna.flat) androidx.compose.foundation.shape.RoundedCornerShape(28.dp) else if (luna.enabled) RectangleShape else OutlinedTextFieldDefaults.shape,
        modifier = if (luna.enabled && !luna.flat) modifier.bevelBorder(raised = false) else modifier,
    )
}

/** Shown in place of an empty list while a search is active. */
@Composable
fun NoMatches(modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Box(modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
        Text("No matches", modifier = Modifier.padding(24.dp))
    }
}

/** Labeled single-line text field. Luna draws it as a sunken white box. */
@Composable
fun AppTextField(
    value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier.fillMaxWidth(),
    singleLine: Boolean = true, minLines: Int = 1, maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
) {
    val luna = LocalLuna.current
    val colors = if (luna.enabled) {
        OutlinedTextFieldDefaults.colors(
            focusedContainerColor = luna.list, unfocusedContainerColor = luna.list,
            focusedTextColor = luna.text, unfocusedTextColor = luna.text,
            unfocusedBorderColor = if (luna.flat) luna.p.dark else Color.Transparent,
            focusedBorderColor = if (luna.flat) luna.p.wave else Color.Transparent,
            focusedLabelColor = luna.text, unfocusedLabelColor = luna.text.copy(alpha = 0.75f),
        )
    } else {
        OutlinedTextFieldDefaults.colors()
    }
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = singleLine, minLines = minLines, maxLines = maxLines, colors = colors,
        shape = if (luna.flat) androidx.compose.foundation.shape.RoundedCornerShape(12.dp) else if (luna.enabled) RectangleShape else OutlinedTextFieldDefaults.shape,
        modifier = if (luna.enabled && !luna.flat) modifier.bevelBorder(raised = false) else modifier,
    )
}

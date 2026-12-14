package app.geoshift.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.geoshift.ui.theme.palette

@Composable
internal fun CompactSearch(value: String, hint: String, onChange: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val scheme = MaterialTheme.colorScheme
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = hint }
            .clip(CircleShape).background(if (focused) scheme.surface else palette.fill)
            .border(1.dp, if (focused) scheme.primary.copy(alpha = .55f) else palette.separator, CircleShape),
        cursorBrush = SolidColor(scheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
    ) { field ->
        Row(Modifier.heightIn(min = 44.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, Modifier.size(19.dp), tint = if (focused) scheme.primary else scheme.onSurfaceVariant)
            Box(Modifier.weight(1f).padding(horizontal = 9.dp, vertical = 8.dp)) {
                if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = scheme.onSurfaceVariant)
                field()
            }
            if (value.isNotEmpty()) IconButton(onClick = { onChange("") }, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.Close, "清除搜索", Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
            }
        }
    }
}

package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import org.paw.app.model.Typed
import kotlin.math.abs

/**
 * The value of a knob, typed. It goes the way of one turn of it: begun,
 * changed and let go, so that one undo takes it back.
 *
 * @param shown what stands under the knob
 * @param at where the knob stands, 0 to 1
 */
@Composable
internal fun TypeValue(
    label: String, shown: String, typed: Typed, at: Float, onStart: () -> Unit, onChange: (Float) -> Unit, onCommit: () -> Unit, onClose: () -> Unit,
) = Dialog(onDismissRequest = onClose) { TypeCard(label, shown, typed, at, onStart, onChange, onCommit, onClose) }

/** What the window holds. By itself for the tests on a JVM, whose windows
 *  never come to rest around a field that is being typed in. */
@Composable
internal fun TypeCard(
    label: String, shown: String, typed: Typed, at: Float, onStart: () -> Unit, onChange: (Float) -> Unit, onCommit: () -> Unit, onClose: () -> Unit,
) {
    // As it was when it opened: the field is about that one.
    val was = remember { shown }
    var words by remember { mutableStateOf(typed.number(was).let { TextFieldValue(it, TextRange(0, it.length)) }) }
    val value = typed.read(words.text, was)
    val field = remember { FocusRequester() }
    fun set() {
        val to = typed.place(value ?: return).coerceIn(0f, 1f)
        onClose()
        if (abs(to - at) < 1e-6f) return
        onStart(); onChange(to); onCommit()
    }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    Column(Modifier.widthIn(max = 340.dp).fillMaxWidth().card().padding(18.dp).testTag("type-value"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = TitleStyle.copy(fontSize = 20.sp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BasicTextField(
                words, { if (it.text.length <= 12) words = it }, singleLine = true, textStyle = NumberStyle.copy(fontSize = 22.sp), cursorBrush = SolidColor(Colors.accent),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { set() }),
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(Dimens.corner)).background(Colors.well).padding(horizontal = 12.dp, vertical = 12.dp)
                    .focusRequester(field).semantics { contentDescription = "$label value" }.testTag("typed"),
            )
            typed.unitShown(was).let { if (it.isNotEmpty()) Text(it, style = NumberStyle.copy(fontSize = 16.sp, color = Colors.dim)) }
            if (typed.signed) AppButton(
                if (typed.unit == Typed.PAN) "L / R" else "+ / −", height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.testTag("typed-sign"),
                onClick = { words = typed.flipped(words.text, was).let { TextFieldValue(it, TextRange(it.length)) } },
            )
        }
        Text(if (value == null) "Type a number" else typed.ends, style = DimStyle.copy(color = if (value == null) Colors.warn else Colors.dim))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppButton("Cancel", height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.weight(1f), onClick = onClose)
            AppButton("Set", accent = Colors.accent, filled = true, enabled = value != null, height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.weight(1f), onClick = ::set)
        }
    }
}

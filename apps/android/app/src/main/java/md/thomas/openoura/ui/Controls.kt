package md.thomas.openoura.ui

import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Everything a finger can use. One look each, so a button is known as a button and a field as a
// field: both have an outline that stands at least 3:1 from the paper, in light and in dark
// (ControlContrastTest), since a tint of the paper alone cannot be seen.

private val corner = RoundedCornerShape(10.dp)

/** A button of the second rank; with [go], a row that leads somewhere else. */
@Composable
internal fun ActionRow(label: String, danger: Boolean = false, go: Boolean = false, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = Obs.colors
    val color = if (!enabled) colors.muted else if (danger) colors.alert else colors.ink
    Row(
        modifier.fillMaxWidth().heightIn(min = 50.dp).clip(corner)
            .background(colors.raised)
            .border(BorderStroke(1.dp, if (!enabled) colors.rule else if (danger) colors.alert else colors.edge), corner)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label, Modifier.weight(1f), fontFamily = Obs.prose, fontSize = 15.sp, fontWeight = FontWeight.Medium,
            color = color, textAlign = if (go) TextAlign.Start else TextAlign.Center,
        )
        if (go) Text("›", Modifier.clearAndSetSemantics { }, fontFamily = Obs.prose, fontSize = 20.sp, color = colors.ink2)
    }
}

/** The one thing a page is for. */
@Composable
internal fun BigButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = Obs.colors
    Text(
        label,
        Modifier.fillMaxWidth().padding(top = 6.dp).clip(corner)
            .background(if (enabled) colors.ink else colors.rule)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 16.dp, horizontal = 12.dp),
        fontFamily = Obs.prose, fontSize = 16.sp, fontWeight = FontWeight.Medium,
        color = if (enabled) colors.paper else colors.ink2, textAlign = TextAlign.Center,
    )
}

/** One of a few choices, all in sight. */
@Composable
fun Segmented(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    Row(
        // Scrolls when large text makes the choices wider than the screen.
        modifier.clip(corner).background(colors.raised).border(BorderStroke(1.dp, colors.edge), corner)
            .horizontalScroll(rememberScrollState()).padding(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val selected = i == selectedIndex
            Box(
                Modifier.heightIn(min = 40.dp).widthIn(min = 40.dp).clip(RoundedCornerShape(7.dp))
                    .background(if (selected) colors.ink else Color.Transparent)
                    .selectable(selected, role = Role.RadioButton) { onSelect(i) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, fontFamily = Obs.prose, fontSize = 14.sp, maxLines = 1,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    color = if (selected) colors.paper else colors.ink2,
                )
            }
        }
    }
}

/** Something that is on or off. The whole row can be tapped. */
@Composable
internal fun Toggle(label: String, about: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    val colors = Obs.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, fontFamily = Obs.prose, fontSize = 15.sp, color = colors.ink)
            if (about != null) Said(about)
        }
        // The knob's side says it as well as the colour does.
        Canvas(Modifier.size(50.dp, 30.dp)) {
            val round = CornerRadius(size.height / 2)
            if (on) drawRoundRect(colors.good, cornerRadius = round)
            else drawRoundRect(
                colors.edge, Offset(1.dp.toPx(), 1.dp.toPx()), size.copy(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()), round,
                style = Stroke(2.dp.toPx()),
            )
            val knob = if (on) size.height / 2 - 4.dp.toPx() else size.height / 2 - 8.dp.toPx()
            drawCircle(if (on) colors.paper else colors.edge, knob, Offset(if (on) size.width - size.height / 2 else size.height / 2, size.height / 2))
        }
    }
}

/** A place to type. The outline turns to ink while it is the one being typed in. */
@Composable
internal fun Field(
    value: String,
    onChange: (String) -> Unit,
    says: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    shownAs: VisualTransformation = VisualTransformation.None,
    align: TextAlign = TextAlign.Start,
    /** A tap takes the whole of it, so that typing replaces it: for a number, where nobody edits a digit. */
    whole: Boolean = false,
) {
    val colors = Obs.colors
    var here by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(TextFieldValue(value)) }
    if (held.text != value) held = TextFieldValue(value, TextRange(value.length))
    // The tap that gives the focus places the cursor after it, so the whole is taken once that is done.
    if (whole) LaunchedEffect(here) { if (here) { delay(60); held = held.copy(selection = TextRange(0, held.text.length)) } }
    BasicTextField(
        value = held, onValueChange = { held = it; if (it.text != value) onChange(it.text) }, singleLine = true,
        keyboardOptions = keyboard, visualTransformation = shownAs,
        textStyle = TextStyle(fontFamily = Obs.mono, fontSize = 16.sp, color = colors.ink, textAlign = align),
        cursorBrush = SolidColor(colors.ink),
        modifier = modifier.semantics { contentDescription = says }.onFocusChanged { here = it.isFocused }
            .background(colors.field, corner)
            .border(BorderStroke(if (here) 2.dp else 1.dp, if (here) colors.ink else colors.edge), corner)
            .padding(horizontal = 12.dp, vertical = 14.dp),
    )
}

/** One line that opens to the rest, and remembers it across a rotation. [status] is what it holds, for one who does not open it. */
@Composable
internal fun Folded(title: String, status: String? = null, startOpen: Boolean = false, content: @Composable () -> Unit) {
    val colors = Obs.colors
    var open by rememberSaveable(title) { mutableStateOf(startOpen) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClickLabel = if (open) "fold" else "open") { open = !open }
                .semantics { stateDescription = if (open) "open" else "folded" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontFamily = Obs.prose, fontSize = 15.sp, color = colors.ink)
                if (status != null) Said(status)
            }
            Chevron(open)
        }
        if (open) content()
    }
}

@Composable
internal fun Chevron(open: Boolean) {
    val color = Obs.colors.ink2
    Canvas(Modifier.size(18.dp)) {
        val high = size.height * if (open) 0.62f else 0.38f
        val low = size.height * if (open) 0.38f else 0.62f
        val tip = Offset(size.width / 2, low)
        for (x in listOf(0.15f, 0.85f)) drawLine(color, Offset(size.width * x, high), tip, 2.dp.toPx(), StrokeCap.Round)
    }
}

/** A cog, drawn: a ring with eight teeth. */
@Composable
internal fun Cog(size: Dp = 22.dp) {
    val color = Obs.colors.ink
    Canvas(Modifier.size(size)) {
        val out = this.size.minDimension / 2
        for (i in 0 until 8) {
            val a = Math.PI * i / 4
            val way = Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat())
            drawLine(color, center + way * (out * 0.66f), center + way * (out * 0.93f), out * 0.34f, StrokeCap.Butt)
        }
        drawCircle(color, out * 0.56f, style = Stroke(out * 0.28f))
    }
}

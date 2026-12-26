package com.github.tvbox.osc.mobile.ext.demo

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class KeyKind { Digit, Operator, Function, Science, Equals }

private enum class CalcMode(val label: String) { Calc("计算"), Units("换算"), Base("进制") }

private val binaryOps = setOf('+', '-', '×', '÷', '^')

private val basicRows = listOf(
    listOf("AC", "()", "%", "÷"),
    listOf("7", "8", "9", "×"),
    listOf("4", "5", "6", "-"),
    listOf("1", "2", "3", "+"),
    listOf("0", ".", "⌫", "="),
)

private val inverseInsert = mapOf(
    "sin⁻¹" to "asin(", "cos⁻¹" to "acos(", "tan⁻¹" to "atan(",
    "sin" to "sin(", "cos" to "cos(", "tan" to "tan(",
    "ln" to "ln(", "log" to "log(", "eˣ" to "e^(", "10ˣ" to "10^(",
    "xʸ" to "^", "x²" to "²", "√" to "√", "n!" to "!",
)

private val functionTokens = listOf("asin(", "acos(", "atan(", "sin(", "cos(", "tan(", "ln(", "log(", "e^(", "10^(")

@Composable
internal fun CalculatorScreen(bottomPadding: Dp) {
    var mode by rememberSaveable { mutableStateOf(CalcMode.Calc) }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp)
                .padding(top = 12.dp, bottom = bottomPadding + 12.dp),
        ) {
            PillTabs(CalcMode.entries.map { it.label }, mode.ordinal, Modifier.fillMaxWidth()) { mode = CalcMode.entries[it] }
            Box(Modifier.fillMaxWidth().weight(1f).padding(top = 10.dp)) {
                when (mode) {
                    CalcMode.Calc -> ScientificCalculator()
                    CalcMode.Units -> UnitConverter()
                    CalcMode.Base -> BaseConverter()
                }
            }
        }
    }
}

@Composable
private fun ScientificCalculator() {
    var expression by rememberSaveable { mutableStateOf("") }
    var committed by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var degrees by rememberSaveable { mutableStateOf(true) }
    var inverse by rememberSaveable { mutableStateOf(false) }
    var showSci by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var historyText by rememberSaveable { mutableStateOf("") }
    var memory by rememberSaveable { mutableStateOf<String?>(null) }
    val haptic = LocalHapticFeedback.current
    val history = remember(historyText) { historyText.lines().filter { it.isNotBlank() } }

    val preview = remember(expression, committed, degrees) {
        if (committed || expression.isBlank() || expression.all { it.isDigit() || it == '.' }) null
        else runCatching { CalculatorEngine.evaluate(expression, degrees) }.getOrNull()?.takeIf { it != expression }
    }

    fun currentValue(): Double? =
        runCatching { CalculatorEngine.evaluateValue(expression.ifBlank { "0" }, degrees) }.getOrNull()

    fun insert(text: String) {
        val first = text.first()
        if (committed && (first.isLetterOrDigit() || first in ".√(")) expression = ""
        committed = false
        val last = expression.lastOrNull()
        if (last == null && first in binaryOps && text != "-") return
        expression = if (text.length == 1 && first in binaryOps && last != null && last in binaryOps && text != "-") {
            expression.dropLast(1) + text
        } else {
            expression + text
        }
    }

    fun press(label: String) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        error = null
        when (label) {
            "AC" -> { expression = ""; committed = false }
            "⌫" -> {
                expression = if (committed) "" else functionTokens.firstOrNull { expression.endsWith(it) }
                    ?.let { expression.dropLast(it.length) } ?: expression.dropLast(1)
                committed = false
            }
            "=" -> {
                if (expression.isBlank()) return
                runCatching { CalculatorEngine.evaluate(expression, degrees) }
                    .onSuccess { r ->
                        historyText = (listOf("$expression = $r") + history).take(100).joinToString("\n")
                        expression = r
                        committed = true
                    }
                    .onFailure { error = it.message ?: "无法计算" }
            }
            "()" -> {
                val open = expression.count { it == '(' } - expression.count { it == ')' }
                val last = expression.lastOrNull()
                val close = open > 0 && last != null && (last.isDigit() || last in ")!%²πe")
                insert(if (close) ")" else "(")
            }
            "±" -> {
                committed = false
                expression = when {
                    expression.isEmpty() -> "-"
                    expression.startsWith("-(") && expression.endsWith(")") -> expression.substring(2, expression.length - 1)
                    else -> "-($expression)"
                }
            }
            "1/x" -> if (expression.isNotBlank()) { expression = "1÷($expression)"; committed = false }
            "2nd" -> inverse = !inverse
            "DEG", "RAD" -> degrees = !degrees
            "MC" -> memory = null
            "M+" -> currentValue()?.let { memory = ((memory?.toDoubleOrNull() ?: 0.0) + it).toString() }
            "M−" -> currentValue()?.let { memory = ((memory?.toDoubleOrNull() ?: 0.0) - it).toString() }
            "MR" -> memory?.toDoubleOrNull()?.let { insert(CalculatorEngine.format(it)) }
            "Rand" -> insert(CalculatorEngine.format(Math.random()))
            in inverseInsert -> insert(inverseInsert.getValue(label))
            else -> insert(label)
        }
    }

    val sciRows = listOf(
        listOf("2nd", if (degrees) "DEG" else "RAD", if (inverse) "sin⁻¹" else "sin", if (inverse) "cos⁻¹" else "cos", if (inverse) "tan⁻¹" else "tan"),
        listOf("xʸ", "x²", "√", if (inverse) "eˣ" else "ln", if (inverse) "10ˣ" else "log"),
        listOf("±", "n!", "π", "e", "1/x"),
        listOf("MC", "M+", "M−", "MR", "Rand"),
    )

    fun kindOf(label: String): KeyKind = when {
        label == "=" || (label == "2nd" && inverse) -> KeyKind.Equals
        label in setOf("÷", "×", "-", "+") -> KeyKind.Operator
        label in setOf("AC", "()", "%", "⌫") -> KeyKind.Function
        label == "." || (label.length == 1 && label[0].isDigit()) -> KeyKind.Digit
        else -> KeyKind.Science
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().weight(if (landscape) 0.3f else 0.34f)) {
                if (showHistory) {
                    HistoryPanel(
                        entries = history,
                        modifier = Modifier.fillMaxSize(),
                        onPick = { item ->
                            expression = item.substringAfterLast(" = ")
                            committed = true
                            showHistory = false
                        },
                        onClear = { historyText = "" },
                    )
                } else {
                    Display(
                        expression = expression,
                        preview = preview,
                        error = error,
                        previous = if (committed) history.firstOrNull()?.substringBeforeLast(" = ") else null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ToolChip(if (showHistory) "返回" else "历史", showHistory) { showHistory = !showHistory }
                if (!landscape) ToolChip(if (showSci) "收起科学" else "科学", showSci) { showSci = !showSci }
                Spacer(Modifier.weight(1f))
                if (memory != null) Text("M", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Text(if (degrees) "DEG" else "RAD", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            if (landscape) {
                Row(Modifier.fillMaxWidth().weight(0.7f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Keypad(sciRows, Modifier.weight(1.25f).fillMaxHeight(), small = true, kind = ::kindOf, onPress = ::press)
                    Keypad(basicRows, Modifier.weight(1f).fillMaxHeight(), small = true, kind = ::kindOf, onPress = ::press)
                }
            } else {
                Column(Modifier.fillMaxWidth().weight(0.66f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showSci) Keypad(sciRows, Modifier.fillMaxWidth().weight(0.75f), small = true, kind = ::kindOf, onPress = ::press)
                    Keypad(basicRows, Modifier.fillMaxWidth().weight(1.25f), kind = ::kindOf, onPress = ::press)
                }
            }
        }
    }
}

@Composable
private fun Display(expression: String, preview: String?, error: String?, previous: String?, modifier: Modifier) {
    val scroll = rememberScrollState()
    LaunchedEffect(expression) { scroll.animateScrollTo(scroll.maxValue) }
    val shown = expression.ifEmpty { "0" }
    val size = when {
        shown.length <= 8 -> 64.sp
        shown.length <= 12 -> 50.sp
        shown.length <= 18 -> 38.sp
        else -> 30.sp
    }
    Column(
        modifier = modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.Bottom,
    ) {
        if (previous != null) {
            Text(previous, maxLines = 1, fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Text(
                text = shown,
                modifier = Modifier.horizontalScroll(scroll),
                textAlign = TextAlign.End,
                maxLines = 1,
                fontSize = size,
                lineHeight = size,
                fontWeight = FontWeight.Light,
                color = if (expression.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
        }
        AnimatedContent(
            targetState = error ?: preview.orEmpty(),
            transitionSpec = { (fadeIn() + slideInVertically { it / 2 }) togetherWith (fadeOut() + slideOutVertically { -it / 2 }) },
            label = "preview",
        ) { text ->
            Text(
                text = text,
                modifier = Modifier.heightIn(min = 34.dp),
                maxLines = 1,
                fontSize = 28.sp,
                fontWeight = FontWeight.Light,
                color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HistoryPanel(entries: List<String>, modifier: Modifier, onPick: (String) -> Unit, onClear: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.clip(RoundedCornerShape(24.dp)).background(scheme.surfaceVariant.copy(alpha = 0.5f)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("历史记录", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (entries.isNotEmpty()) {
                Text("清除", color = scheme.primary, modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClear).padding(8.dp))
            }
        }
        if (entries.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("暂无记录", color = scheme.onSurfaceVariant) }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(entries) { item ->
                    Column(
                        modifier = Modifier.fillMaxWidth().clickable { onPick(item) }.padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.End,
                    ) {
                        Text(item.substringBeforeLast(" = "), color = scheme.onSurfaceVariant, fontSize = 14.sp, maxLines = 1)
                        Text("= " + item.substringAfterLast(" = "), fontSize = 22.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolChip(label: String, active: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) scheme.primaryContainer else scheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(label, fontSize = 13.sp, color = if (active) scheme.onPrimaryContainer else scheme.onSurfaceVariant)
    }
}

@Composable
internal fun PillTabs(labels: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.clip(RoundedCornerShape(50)).background(scheme.surfaceVariant).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(if (on) scheme.primary else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (on) scheme.onPrimary else scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun Keypad(
    rows: List<List<String>>,
    modifier: Modifier,
    small: Boolean = false,
    enabled: (String) -> Boolean = { true },
    kind: (String) -> KeyKind,
    onPress: (String) -> Unit,
) {
    val gap = if (small) 6.dp else 10.dp
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { label ->
                    KeyButton(label, kind(label), Modifier.weight(1f).fillMaxHeight(), small, enabled(label)) { onPress(label) }
                }
            }
        }
    }
}

@Composable
private fun KeyButton(label: String, kind: KeyKind, modifier: Modifier, small: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val (bg, fg) = when (kind) {
        KeyKind.Digit -> scheme.surfaceVariant to scheme.onSurfaceVariant
        KeyKind.Operator -> scheme.secondaryContainer to scheme.onSecondaryContainer
        KeyKind.Function -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        KeyKind.Science -> scheme.secondaryContainer.copy(alpha = 0.45f) to scheme.onSurface
        KeyKind.Equals -> scheme.primary to scheme.onPrimary
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val radius by animateDpAsState(if (pressed) 14.dp else 40.dp, spring(stiffness = 600f), label = "radius")
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.35f)
            .clip(RoundedCornerShape(radius))
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            maxLines = 1,
            fontSize = when {
                small -> 17.sp
                kind == KeyKind.Digit -> 28.sp
                else -> 24.sp
            },
            fontWeight = if (kind == KeyKind.Digit) FontWeight.Normal else FontWeight.Medium,
            color = fg,
        )
    }
}

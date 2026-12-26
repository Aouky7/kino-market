package com.github.tvbox.osc.mobile.ext.demo

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI

private class UnitDef(val name: String, val symbol: String, val toBase: (Double) -> Double, val fromBase: (Double) -> Double)

private class Category(val name: String, val units: List<UnitDef>)

private fun linear(name: String, symbol: String, factor: Double) = UnitDef(name, symbol, { it * factor }, { it / factor })

private val categories = listOf(
    Category("长度", listOf(
        linear("米", "m", 1.0), linear("千米", "km", 1000.0), linear("厘米", "cm", 0.01), linear("毫米", "mm", 0.001),
        linear("微米", "μm", 1e-6), linear("英寸", "in", 0.0254), linear("英尺", "ft", 0.3048), linear("码", "yd", 0.9144),
        linear("英里", "mi", 1609.344), linear("海里", "nmi", 1852.0), linear("里", "里", 500.0), linear("尺", "尺", 1 / 3.0),
    )),
    Category("面积", listOf(
        linear("平方米", "m²", 1.0), linear("平方千米", "km²", 1e6), linear("公顷", "ha", 1e4), linear("亩", "亩", 10000 / 15.0),
        linear("平方厘米", "cm²", 1e-4), linear("平方英尺", "ft²", 0.09290304), linear("平方英寸", "in²", 0.00064516),
        linear("英亩", "ac", 4046.8564224), linear("平方英里", "mi²", 2589988.110336),
    )),
    Category("体积", listOf(
        linear("升", "L", 1.0), linear("毫升", "mL", 0.001), linear("立方米", "m³", 1000.0), linear("立方厘米", "cm³", 0.001),
        linear("美制加仑", "gal", 3.785411784), linear("英制加仑", "imp gal", 4.54609), linear("美制液盎司", "fl oz", 0.0295735295625),
        linear("杯", "cup", 0.2365882365), linear("汤匙", "tbsp", 0.01478676478125), linear("茶匙", "tsp", 0.00492892159375),
    )),
    Category("重量", listOf(
        linear("千克", "kg", 1.0), linear("克", "g", 0.001), linear("毫克", "mg", 1e-6), linear("吨", "t", 1000.0),
        linear("磅", "lb", 0.45359237), linear("盎司", "oz", 0.028349523125), linear("斤", "斤", 0.5), linear("两", "两", 0.05),
        linear("克拉", "ct", 0.0002), linear("英石", "st", 6.35029318),
    )),
    Category("温度", listOf(
        UnitDef("摄氏度", "°C", { it }, { it }),
        UnitDef("华氏度", "°F", { (it - 32) * 5 / 9 }, { it * 9 / 5 + 32 }),
        UnitDef("开尔文", "K", { it - 273.15 }, { it + 273.15 }),
        UnitDef("兰氏度", "°R", { (it - 491.67) * 5 / 9 }, { it * 9 / 5 + 491.67 }),
    )),
    Category("速度", listOf(
        linear("米/秒", "m/s", 1.0), linear("千米/时", "km/h", 1 / 3.6), linear("英里/时", "mph", 0.44704),
        linear("节", "kn", 1852 / 3600.0), linear("英尺/秒", "ft/s", 0.3048), linear("马赫", "Ma", 340.3), linear("光速", "c", 299792458.0),
    )),
    Category("时间", listOf(
        linear("秒", "s", 1.0), linear("毫秒", "ms", 0.001), linear("分钟", "min", 60.0), linear("小时", "h", 3600.0),
        linear("天", "d", 86400.0), linear("周", "wk", 604800.0), linear("月", "mo", 2629746.0), linear("年", "yr", 31556952.0),
    )),
    Category("数据", listOf(
        linear("字节", "B", 1.0), linear("比特", "bit", 0.125), linear("千字节", "KB", 1024.0), linear("兆字节", "MB", 1048576.0),
        linear("吉字节", "GB", 1073741824.0), linear("太字节", "TB", 1099511627776.0), linear("拍字节", "PB", 1125899906842624.0),
    )),
    Category("能量", listOf(
        linear("焦耳", "J", 1.0), linear("千焦", "kJ", 1000.0), linear("卡", "cal", 4.184), linear("千卡", "kcal", 4184.0),
        linear("瓦时", "Wh", 3600.0), linear("千瓦时", "kWh", 3.6e6), linear("电子伏", "eV", 1.602176634e-19), linear("英热单位", "BTU", 1055.05585),
    )),
    Category("压强", listOf(
        linear("帕", "Pa", 1.0), linear("千帕", "kPa", 1000.0), linear("兆帕", "MPa", 1e6), linear("巴", "bar", 1e5),
        linear("标准大气压", "atm", 101325.0), linear("毫米汞柱", "mmHg", 133.322387415), linear("磅/平方英寸", "psi", 6894.757293168),
    )),
    Category("功率", listOf(
        linear("瓦", "W", 1.0), linear("千瓦", "kW", 1000.0), linear("英制马力", "hp", 745.69987158227),
        linear("公制马力", "PS", 735.49875), linear("英热/时", "BTU/h", 0.29307107),
    )),
    Category("角度", listOf(
        linear("度", "°", 1.0), linear("弧度", "rad", 180 / PI), linear("梯度", "grad", 0.9),
        linear("角分", "′", 1 / 60.0), linear("角秒", "″", 1 / 3600.0),
    )),
)

private val unitRows = listOf(
    listOf("7", "8", "9", "AC"),
    listOf("4", "5", "6", "⌫"),
    listOf("1", "2", "3", "±"),
    listOf("00", "0", ".", "⇅"),
)

private fun toolKind(label: String): KeyKind = when (label) {
    "AC", "⌫" -> KeyKind.Function
    "±" -> KeyKind.Operator
    "⇅" -> KeyKind.Equals
    else -> KeyKind.Digit
}

@Composable
internal fun UnitConverter() {
    var catIndex by rememberSaveable { mutableStateOf(0) }
    var fromIndex by rememberSaveable { mutableStateOf(0) }
    var toIndex by rememberSaveable { mutableStateOf(1) }
    var input by rememberSaveable { mutableStateOf("1") }
    val haptic = LocalHapticFeedback.current
    val category = categories[catIndex]
    val from = category.units[fromIndex.coerceIn(category.units.indices)]
    val to = category.units[toIndex.coerceIn(category.units.indices)]
    val result = input.toDoubleOrNull()?.let { CalculatorEngine.format(to.fromBase(from.toBase(it))) } ?: "0"
    val rate = CalculatorEngine.format(to.fromBase(from.toBase(1.0)))

    fun press(label: String) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        input = when (label) {
            "AC" -> ""
            "⌫" -> input.dropLast(1)
            "±" -> if (input.startsWith("-")) input.drop(1) else "-$input"
            "⇅" -> { val f = fromIndex; fromIndex = toIndex; toIndex = f; input }
            "." -> if ('.' in input) input else input.ifEmpty { "0" } + "."
            else -> if (input.length >= 15) input else if (input == "0") label.trimStart('0').ifEmpty { "0" } else input + label
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val fields: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    categories.forEachIndexed { i, c ->
                        Chip(c.name, i == catIndex) {
                            catIndex = i
                            fromIndex = 0
                            toIndex = 1
                        }
                    }
                }
                UnitField(category.units, fromIndex, input.ifEmpty { "0" }, true) { fromIndex = it }
                UnitField(category.units, toIndex, result, false) { toIndex = it }
                Text(
                    "1 ${from.symbol} = $rate ${to.symbol}",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.End,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (landscape) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                fields(Modifier.weight(1f))
                Keypad(unitRows, Modifier.weight(1f).fillMaxHeight(), small = true, kind = ::toolKind, onPress = ::press)
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                fields(Modifier.fillMaxWidth())
                Keypad(unitRows, Modifier.fillMaxWidth().weight(1f), kind = ::toolKind, onPress = ::press)
            }
        }
    }
}

@Composable
private fun UnitField(units: List<UnitDef>, selected: Int, value: String, highlighted: Boolean, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val unit = units[selected.coerceIn(units.indices)]
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (highlighted) scheme.primaryContainer.copy(alpha = 0.6f) else scheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box {
            Text(
                "${unit.name}  ${unit.symbol}  ▾",
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { open = true }.padding(4.dp),
                color = scheme.primary,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
            )
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                units.forEachIndexed { i, u ->
                    DropdownMenuItem(text = { Text("${u.name}  ${u.symbol}") }, onClick = { onSelect(i); open = false })
                }
            }
        }
        Text(value, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End, maxLines = 1, fontSize = 32.sp, fontWeight = FontWeight.Light)
    }
}

@Composable
private fun Chip(label: String, active: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) scheme.secondaryContainer else scheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(label, fontSize = 13.sp, color = if (active) scheme.onSecondaryContainer else scheme.onSurfaceVariant)
    }
}

private val radixes = listOf(16 to "HEX", 10 to "DEC", 8 to "OCT", 2 to "BIN")

private val baseRows = listOf(
    listOf("A", "B", "C", "AC"),
    listOf("D", "E", "F", "⌫"),
    listOf("7", "8", "9", "±"),
    listOf("4", "5", "6", "00"),
    listOf("1", "2", "3", "0"),
)

private fun groupDigits(text: String, radix: Int): String {
    val negative = text.startsWith("-")
    val digits = text.removePrefix("-")
    val size = if (radix == 10 || radix == 8) 3 else 4
    val grouped = digits.reversed().chunked(size).joinToString(if (radix == 10) "," else " ").reversed()
    return if (negative) "-$grouped" else grouped
}

@Composable
internal fun BaseConverter() {
    var radixIndex by rememberSaveable { mutableStateOf(1) }
    var input by rememberSaveable { mutableStateOf("") }
    val haptic = LocalHapticFeedback.current
    val radix = radixes[radixIndex].first
    val value = if (input.isEmpty() || input == "-") 0L else input.toLongOrNull(radix)

    fun press(label: String) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        when (label) {
            "AC" -> input = ""
            "⌫" -> input = input.dropLast(1)
            "±" -> input = if (input.startsWith("-")) input.drop(1) else "-$input"
            else -> {
                val next = (if (input == "0") "" else input) + label
                if (next.removePrefix("-").toLongOrNull(radix) != null) input = next
            }
        }
    }

    fun keyEnabled(label: String): Boolean =
        label.length > 1 || label == "±" || Character.digit(label[0], 16).let { it < 0 || it < radix }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val fields: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                radixes.forEachIndexed { i, (r, name) ->
                    val selected = i == radixIndex
                    val scheme = MaterialTheme.colorScheme
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) scheme.primaryContainer.copy(alpha = 0.6f) else scheme.surfaceVariant.copy(alpha = 0.5f))
                            .clickable {
                                if (value != null && input.isNotEmpty()) input = value.toString(r).uppercase()
                                radixIndex = i
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = if (selected) scheme.primary else scheme.onSurfaceVariant)
                        Text(
                            text = value?.let { groupDigits(it.toString(r).uppercase(), r) } ?: "溢出",
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.End,
                            maxLines = 2,
                            fontSize = if (r == 2) 16.sp else 24.sp,
                            fontWeight = FontWeight.Light,
                        )
                    }
                }
            }
        }
        if (landscape) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                fields(Modifier.weight(1f))
                Keypad(baseRows, Modifier.weight(1f).fillMaxHeight(), small = true, enabled = ::keyEnabled, kind = ::toolKind, onPress = ::press)
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                fields(Modifier.fillMaxWidth())
                Keypad(baseRows, Modifier.fillMaxWidth().weight(1f), enabled = ::keyEnabled, kind = ::toolKind, onPress = ::press)
            }
        }
    }
}

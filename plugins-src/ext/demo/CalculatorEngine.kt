package com.github.tvbox.osc.mobile.ext.demo

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.E
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

/**
 * 科学表达式引擎，纯 Kotlin，不依赖 Android 或宿主 API。
 */
internal object CalculatorEngine {
    private val functions = listOf("asin", "acos", "atan", "sinh", "cosh", "tanh", "sin", "cos", "tan", "ln", "log", "abs")

    fun evaluate(expression: String, degrees: Boolean = false): String = format(evaluateValue(expression, degrees))

    fun evaluateValue(expression: String, degrees: Boolean = false): Double {
        val parser = Parser(expression, degrees)
        val value = parser.parseExpression()
        parser.skipWhitespace()
        require(parser.atEnd()) { "表达式后有多余内容" }
        require(value.isFinite()) { "结果不是有限数值" }
        return value
    }

    fun format(value: Double): String {
        if (value == 0.0 || value.isNaN()) return "0"
        val magnitude = abs(value)
        if (magnitude >= 1e15 || magnitude < 1e-9) {
            val rounded = BigDecimal(value).round(MathContext(10))
            val exponent = rounded.precision() - rounded.scale() - 1
            val mantissa = rounded.movePointLeft(exponent).stripTrailingZeros().toPlainString()
            return "$mantissa×10^$exponent"
        }
        val text = BigDecimal(value).round(MathContext(12)).setScale(10, RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString()
        return if (text == "-0") "0" else text
    }

    private class Parser(private val source: String, private val degrees: Boolean) {
        private var index = 0

        fun parseExpression(): Double {
            var value = parseTerm()
            while (true) {
                skipWhitespace()
                value = when {
                    take('+') -> value + parseTerm()
                    take('-') || take('−') -> value - parseTerm()
                    else -> return value
                }
            }
        }

        private fun parseTerm(): Double {
            var value = parseUnary()
            while (true) {
                skipWhitespace()
                value = when {
                    take('*') || take('×') -> value * parseUnary()
                    take('/') || take('÷') -> {
                        val divisor = parseUnary()
                        require(divisor != 0.0) { "不能除以零" }
                        value / divisor
                    }
                    startsOperand() -> value * parsePower()
                    else -> return value
                }
            }
        }

        private fun parseUnary(): Double {
            skipWhitespace()
            if (take('+')) return parseUnary()
            if (take('-') || take('−')) return -parseUnary()
            return parsePower()
        }

        private fun parsePower(): Double {
            val base = parsePostfix()
            skipWhitespace()
            if (take('^')) {
                val result = base.pow(parseUnary())
                require(!result.isNaN()) { "结果无定义" }
                return result
            }
            return base
        }

        private fun parsePostfix(): Double {
            var value = parsePrimary()
            while (true) {
                skipWhitespace()
                value = when {
                    take('!') -> factorial(value)
                    take('%') -> value / 100
                    take('²') -> value * value
                    take('³') -> value * value * value
                    else -> return value
                }
            }
        }

        private fun parsePrimary(): Double {
            skipWhitespace()
            if (take('(')) return group()
            if (take('π')) return PI
            if (take('√')) {
                val value = parsePostfix()
                require(value >= 0) { "负数不能开平方" }
                return sqrt(value)
            }
            for (name in functions) {
                if (source.startsWith(name, index)) {
                    index += name.length
                    skipWhitespace()
                    val arg = if (take('(')) group() else parsePostfix()
                    return call(name, arg)
                }
            }
            if (take('e')) return E
            val start = index
            var dots = 0
            while (index < source.length) {
                val char = source[index]
                when {
                    char.isDigit() -> index++
                    char == '.' -> {
                        dots++
                        require(dots <= 1) { "数字格式无效" }
                        index++
                    }
                    else -> break
                }
            }
            require(index > start) { "需要数字" }
            return source.substring(start, index).toDoubleOrNull() ?: error("数字格式无效")
        }

        private fun group(): Double {
            val value = parseExpression()
            skipWhitespace()
            if (!take(')')) require(atEnd()) { "缺少右括号" }
            return value
        }

        private fun call(name: String, x: Double): Double {
            val unit = if (degrees) PI / 180 else 1.0
            return when (name) {
                "sin" -> clean(sin(x * unit))
                "cos" -> clean(cos(x * unit))
                "tan" -> {
                    require(!(degrees && abs((x % 180 + 180) % 180 - 90) < 1e-9)) { "tan 在此处无定义" }
                    clean(tan(x * unit))
                }
                "asin" -> { require(x in -1.0..1.0) { "超出定义域" }; asin(x) / unit }
                "acos" -> { require(x in -1.0..1.0) { "超出定义域" }; acos(x) / unit }
                "atan" -> atan(x) / unit
                "sinh" -> sinh(x)
                "cosh" -> cosh(x)
                "tanh" -> tanh(x)
                "ln" -> { require(x > 0) { "超出定义域" }; ln(x) }
                "log" -> { require(x > 0) { "超出定义域" }; log10(x) }
                "abs" -> abs(x)
                else -> error("未知函数")
            }
        }

        private fun clean(value: Double) = if (abs(value) < 1e-12) 0.0 else value

        private fun factorial(x: Double): Double {
            require(x >= 0 && x == floor(x) && x <= 170) { "阶乘仅支持 0~170 的整数" }
            var result = 1.0
            for (i in 2..x.toInt()) result *= i
            return result
        }

        private fun startsOperand(): Boolean {
            if (index >= source.length) return false
            val c = source[index]
            return c.isDigit() || c == '.' || c == '(' || c == '√' || c.isLetter()
        }

        fun skipWhitespace() {
            while (index < source.length && source[index].isWhitespace()) index++
        }

        fun atEnd(): Boolean = index >= source.length

        private fun take(expected: Char): Boolean {
            if (index < source.length && source[index] == expected) {
                index++
                return true
            }
            return false
        }
    }
}

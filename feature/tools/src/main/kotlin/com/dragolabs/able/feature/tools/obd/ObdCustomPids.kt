package com.dragolabs.able.feature.tools.obd

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

class ExprException(message: String, val position: Int) : IllegalArgumentException(message)

/**
 * Small, safe arithmetic expression language for custom PID formulas (no reflection, no code
 * execution). Variables are the answer data bytes: A, B, C ... Z, AA, AB ... (Torque-style).
 *
 * Supported: numbers, + - * / ^, parentheses, unary minus, `&` `|` `<<` `>>` on integers,
 * bit access `{A:7}`, functions SIGNED(x) (8-bit two's complement), SIGNED16(x), ABS, MIN, MAX,
 * INT, ROUND.
 */
class ObdExpression private constructor(val source: String, private val root: Node) {

    /** Highest byte index referenced (-1 when the formula uses no byte). */
    val maxByteIndex: Int = root.maxVar()

    fun evaluate(bytes: IntArray): Double {
        if (maxByteIndex >= bytes.size) throw ExprException("Answer too short: needs ${maxByteIndex + 1} bytes", 0)
        return root.eval(bytes)
    }

    companion object {
        fun compile(source: String): ObdExpression {
            val parser = Parser(source)
            val node = parser.parseAll()
            return ObdExpression(source, node)
        }

        /** A=0, B=1 ... Z=25, AA=26, AB=27 ... */
        fun variableIndex(name: String): Int? {
            if (name.isEmpty() || name.length > 2 || !name.all { it in 'A'..'Z' }) return null
            return if (name.length == 1) name[0] - 'A' else 26 + (name[0] - 'A') * 26 + (name[1] - 'A')
        }
    }

    private sealed interface Node {
        fun eval(v: IntArray): Double
        fun maxVar(): Int
    }

    private class Num(val value: Double) : Node {
        override fun eval(v: IntArray) = value
        override fun maxVar() = -1
    }

    private class Var(val index: Int) : Node {
        override fun eval(v: IntArray) = v[index].toDouble()
        override fun maxVar() = index
    }

    private class Bit(val index: Int, val bit: Int) : Node {
        override fun eval(v: IntArray) = ((v[index] shr bit) and 1).toDouble()
        override fun maxVar() = index
    }

    private class Unary(val child: Node) : Node {
        override fun eval(v: IntArray) = -child.eval(v)
        override fun maxVar() = child.maxVar()
    }

    private class Bin(val op: String, val l: Node, val r: Node) : Node {
        override fun eval(v: IntArray): Double {
            val a = l.eval(v)
            val b = r.eval(v)
            return when (op) {
                "+" -> a + b
                "-" -> a - b
                "*" -> a * b
                "/" -> if (b == 0.0) Double.NaN else a / b
                "^" -> a.pow(b)
                "&" -> (a.toLong() and b.toLong()).toDouble()
                "|" -> (a.toLong() or b.toLong()).toDouble()
                "<<" -> (a.toLong() shl b.toInt().coerceIn(0, 62)).toDouble()
                ">>" -> (a.toLong() shr b.toInt().coerceIn(0, 62)).toDouble()
                else -> Double.NaN
            }
        }

        override fun maxVar() = maxOf(l.maxVar(), r.maxVar())
    }

    private class Call(val name: String, val args: List<Node>) : Node {
        override fun eval(v: IntArray): Double {
            val x = args.map { it.eval(v) }
            return when (name) {
                "SIGNED" -> x[0].toLong().let { val b = it and 0xFF; if (b >= 0x80) (b - 0x100).toDouble() else b.toDouble() }
                "SIGNED16" -> x[0].toLong().let { val b = it and 0xFFFF; if (b >= 0x8000) (b - 0x10000).toDouble() else b.toDouble() }
                "ABS" -> abs(x[0])
                "MIN" -> x.min()
                "MAX" -> x.max()
                "INT" -> x[0].toLong().toDouble()
                "ROUND" -> x[0].roundToLong().toDouble()
                else -> Double.NaN
            }
        }

        override fun maxVar() = args.maxOfOrNull { it.maxVar() } ?: -1
    }

    private class Parser(private val s: String) {
        private var pos = 0
        private var depth = 0

        fun parseAll(): Node {
            if (s.isBlank()) throw ExprException("Empty formula", 0)
            if (s.length > 512) throw ExprException("Formula too long", 512)
            val node = parseOr()
            skip()
            if (pos < s.length) throw ExprException("Unexpected '${s[pos]}'", pos)
            return node
        }

        private fun skip() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        private fun peek(token: String): Boolean {
            skip()
            return s.startsWith(token, pos)
        }

        private fun eat(token: String): Boolean {
            if (peek(token)) {
                pos += token.length
                return true
            }
            return false
        }

        private fun parseOr(): Node {
            var left = parseAnd()
            while (eat("|")) left = Bin("|", left, parseAnd())
            return left
        }

        private fun parseAnd(): Node {
            var left = parseShift()
            while (eat("&")) left = Bin("&", left, parseShift())
            return left
        }

        private fun parseShift(): Node {
            var left = parseAdd()
            while (true) {
                left = when {
                    eat("<<") -> Bin("<<", left, parseAdd())
                    eat(">>") -> Bin(">>", left, parseAdd())
                    else -> return left
                }
            }
        }

        private fun parseAdd(): Node {
            var left = parseMul()
            while (true) {
                left = when {
                    eat("+") -> Bin("+", left, parseMul())
                    eat("-") -> Bin("-", left, parseMul())
                    else -> return left
                }
            }
        }

        private fun parseMul(): Node {
            var left = parseUnary()
            while (true) {
                left = when {
                    eat("*") -> Bin("*", left, parseUnary())
                    eat("/") -> Bin("/", left, parseUnary())
                    else -> return left
                }
            }
        }

        private fun parseUnary(): Node {
            if (eat("-")) return Unary(parseUnary())
            if (eat("+")) return parseUnary()
            val base = parsePrimary()
            return if (eat("^")) Bin("^", base, parseUnary()) else base
        }

        private fun parsePrimary(): Node {
            skip()
            if (pos >= s.length) throw ExprException("Unexpected end of formula", pos)
            if (++depth > 64) throw ExprException("Formula nested too deeply", pos)
            try {
                val c = s[pos]
                return when {
                    c == '(' -> {
                        pos++
                        val inner = parseOr()
                        if (!eat(")")) throw ExprException("Missing ')'", pos)
                        inner
                    }
                    c == '{' -> {
                        pos++
                        skip()
                        val name = ident()
                        val index = variableIndex(name) ?: throw ExprException("Unknown byte '$name'", pos)
                        if (!eat(":")) throw ExprException("Expected ':' in bit access", pos)
                        skip()
                        val bitStart = pos
                        while (pos < s.length && s[pos].isDigit()) pos++
                        val bit = s.substring(bitStart, pos).toIntOrNull()?.takeIf { it in 0..7 }
                            ?: throw ExprException("Bit must be 0-7", bitStart)
                        if (!eat("}")) throw ExprException("Missing '}'", pos)
                        Bit(index, bit)
                    }
                    c.isDigit() || c == '.' -> number()
                    c.isLetter() -> {
                        val start = pos
                        val name = ident()
                        if (peek("(")) {
                            eat("(")
                            val args = mutableListOf(parseOr())
                            while (eat(",")) args += parseOr()
                            if (!eat(")")) throw ExprException("Missing ')'", pos)
                            val arity = when (name) {
                                "SIGNED", "SIGNED16", "ABS", "INT", "ROUND" -> 1..1
                                "MIN", "MAX" -> 2..8
                                else -> throw ExprException("Unknown function '$name'", start)
                            }
                            if (args.size !in arity) throw ExprException("Wrong number of arguments for $name", start)
                            Call(name, args)
                        } else {
                            Var(variableIndex(name) ?: throw ExprException("Unknown variable '$name'", start))
                        }
                    }
                    else -> throw ExprException("Unexpected '$c'", pos)
                }
            } finally {
                depth--
            }
        }

        private fun ident(): String {
            val start = pos
            while (pos < s.length && (s[pos].isLetterOrDigit() || s[pos] == '_')) pos++
            return s.substring(start, pos).uppercase()
        }

        private fun number(): Node {
            val start = pos
            if (s.startsWith("0x", pos, ignoreCase = true)) {
                pos += 2
                while (pos < s.length && s[pos].isLetterOrDigit()) pos++
                val v = s.substring(start + 2, pos).toLongOrNull(16) ?: throw ExprException("Bad hex number", start)
                return Num(v.toDouble())
            }
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
            val v = s.substring(start, pos).toDoubleOrNull() ?: throw ExprException("Bad number", start)
            return Num(v)
        }
    }
}

/**
 * A user-defined PID (brand-specific sensors). Able ships none: users type them or import a list.
 * [request] is the request hex (e.g. "015C", "221234"); [header] the optional CAN header for ATSH
 * (e.g. "7E0" or "DA10F1"); bytes after the echoed request are the formula variables A, B, C...
 */
data class CustomPid(
    val id: String,
    val name: String,
    val shortName: String,
    val request: String,
    val formula: String,
    val unit: String,
    val min: Double,
    val max: Double,
    val header: String = "",
) {
    val channelId: String get() = "C:$id"

    fun validate(): String? {
        if (name.isBlank()) return "name"
        if (!REQUEST.matches(request.uppercase())) return "request"
        if (header.isNotEmpty() && !HEADER.matches(header.uppercase())) return "header"
        if (min >= max) return "range"
        return try {
            ObdExpression.compile(formula)
            null
        } catch (_: ExprException) {
            "formula"
        }
    }

    /** Request bytes repeated by a positive answer (service id excluded). */
    val echoLength: Int get() {
        val bytes = request.length / 2
        return Elm327Session.echoLength(request.substring(0, 2).toInt(16), bytes).coerceAtLeast(bytes - 1)
    }

    companion object {
        val REQUEST = Regex("^([0-9A-F]{2}){2,4}$")
        val HEADER = Regex("^([0-9A-F]{3}|[0-9A-F]{6}|[0-9A-F]{8})$")
    }
}

/** Import/export of PID lists in the widespread Torque-style CSV layout. */
object TorqueCsv {
    const val HEADER_LINE = "Name,ShortName,ModeAndPID,Equation,Min Value,Max Value,Units,Header"

    data class ImportResult(val pids: List<CustomPid>, val skipped: Int)

    fun import(text: String, idFactory: () -> String): ImportResult {
        val out = mutableListOf<CustomPid>()
        var skipped = 0
        text.lineSequence().map { it.trimEnd('\r') }.forEachIndexed { index, line ->
            if (line.isBlank() || line.trimStart().startsWith("#")) return@forEachIndexed
            val cols = splitCsv(line)
            if (index == 0 && cols.firstOrNull()?.trim()?.equals("Name", ignoreCase = true) == true) return@forEachIndexed
            if (cols.size < 4) {
                skipped++
                return@forEachIndexed
            }
            val request = cols[2].trim().removePrefix("0x").removePrefix("0X").replace(" ", "").uppercase()
            val pid = CustomPid(
                id = idFactory(),
                name = cols[0].trim(),
                shortName = cols.getOrNull(1)?.trim().orEmpty().ifEmpty { cols[0].trim().take(8) },
                request = request,
                formula = cols[3].trim(),
                unit = cols.getOrNull(6)?.trim().orEmpty(),
                min = cols.getOrNull(4)?.trim()?.replace(',', '.')?.toDoubleOrNull() ?: 0.0,
                max = cols.getOrNull(5)?.trim()?.replace(',', '.')?.toDoubleOrNull() ?: 100.0,
                header = cols.getOrNull(7)?.trim()?.removePrefix("0x")?.uppercase().orEmpty(),
            )
            if (pid.validate() == null) out += pid else skipped++
        }
        return ImportResult(out, skipped)
    }

    fun export(pids: List<CustomPid>): String = buildString {
        append(HEADER_LINE).append('\n')
        pids.forEach { p ->
            listOf(p.name, p.shortName, p.request, p.formula, fmt(p.min), fmt(p.max), p.unit, p.header)
                .joinTo(this, ",") { quote(it) }
            append('\n')
        }
    }

    private fun fmt(v: Double) = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

    private fun quote(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    fun splitCsv(line: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quoted && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { out += sb.toString(); sb.clear() }
                else -> sb.append(c)
            }
            i++
        }
        out += sb.toString()
        return out
    }
}

/*
 * 轻量 LaTeX 公式渲染。
 *
 * 为什么不引第三方库：成熟的 Android 方案里 JLaTeXMath 是 GPL-2.0，会传染整个
 * Apache-2.0 工程；KaTeX/MathJax 要拖 WebView 和几 MB 字体。课堂总结里的公式
 * 其实是有限子集，这里用纯 Compose Canvas 自己排版，零依赖、离线、无许可证风险。
 *
 * 支持：分式 \frac、上下标 ^ _、根号 \sqrt[n]、求和/连乘/积分（上下限在正上下方）、
 *      \left( \right) 自动放大括号、希腊字母、常用关系/运算符号、\text{} 中文、
 *      \mathbb{N} 等双线体。未知命令不抛异常，按字面文本降级。
 */
package io.github.ztfang.eye.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min

// ============================== 语法树 ==============================

private sealed interface MathNode

private class RowNode(val items: List<MathNode>) : MathNode

private class TextNode(val text: String, val style: MathAtomStyle) : MathNode

private class FracNode(val num: MathNode, val den: MathNode) : MathNode

private class ScriptNode(val base: MathNode, val sup: MathNode?, val sub: MathNode?) : MathNode

private class SqrtNode(val index: MathNode?, val body: MathNode) : MathNode

/** 求和/连乘/积分/lim：上下限排在符号正上方和正下方。 */
private class BigOpNode(
    val symbol: String,
    val lower: MathNode?,
    val upper: MathNode?,
    val large: Boolean,
) : MathNode

private class DelimNode(val left: String, val body: MathNode, val right: String) : MathNode

private class SpaceNode(val em: Float) : MathNode

private enum class MathAtomStyle { VARIABLE, NUMBER, OPERATOR, PUNCT, FUNCTION, TEXT }

// ============================== 解析器 ==============================

private object LatexParser {
    fun parse(latex: String): MathNode {
        val clean = unwrap(latex)
        val parser = Cursor(clean)
        val row = parser.parseRow(inGroup = false, stopAtRight = false)
        return if (isEmptyRow(row)) TextNode(clean.trim(), MathAtomStyle.TEXT) else row
    }

    /** 去掉 $...$ / \[...\] / \(...\) 外壳；裸公式原样返回。 */
    private fun unwrap(raw: String): String {
        var s = raw.trim()
        val pairs =
            listOf(
                "\$\$" to "\$\$",
                "\\[" to "\\]",
                "\\(" to "\\)",
                "$" to "$",
            )
        for ((open, close) in pairs) {
            if (s.length >= open.length + close.length && s.startsWith(open) && s.endsWith(close)) {
                s = s.substring(open.length, s.length - close.length).trim()
                break
            }
        }
        return s
    }

    private fun isEmptyRow(node: MathNode): Boolean = node is RowNode && node.items.isEmpty()

    private class Cursor(val s: String) {
        var i = 0

        fun eof(): Boolean = i >= s.length

        fun peek(): Char? = if (i < s.length) s[i] else null

        fun skipSpaces() {
            while (i < s.length && s[i] == ' ') i++
        }

        fun parseRow(
            inGroup: Boolean,
            stopAtRight: Boolean,
        ): MathNode {
            val items = mutableListOf<MathNode>()
            while (!eof()) {
                val c = s[i]
                if (c == '}') {
                    if (inGroup) break
                    i++
                    continue
                }
                if (c == '&') {
                    i++
                    items.add(SpaceNode(0.8f))
                    continue
                }
                if (c == '~') {
                    i++
                    items.add(SpaceNode(0.35f))
                    continue
                }
                if (c == '\\') {
                    if (stopAtRight && s.startsWith("\\right", i)) break
                    items.add(parseCommand())
                    continue
                }
                if (c == '{') {
                    i++
                    val inner = parseRow(inGroup = true, stopAtRight = false)
                    if (peek() == '}') i++
                    items.add(inner)
                    continue
                }
                if (c == '^' || c == '_') {
                    i++
                    val arg = parseArgument()
                    val base = if (items.isNotEmpty()) items.removeAt(items.size - 1) else RowNode(emptyList())
                    val merged =
                        if (base is ScriptNode) {
                            if (c == '^') ScriptNode(base.base, arg, base.sub) else ScriptNode(base.base, base.sup, arg)
                        } else {
                            ScriptNode(base, if (c == '^') arg else null, if (c == '_') arg else null)
                        }
                    items.add(merged)
                    continue
                }
                if (c == '\'') {
                    // 撇号：v' 视作上标 prime
                    i++
                    val base = if (items.isNotEmpty()) items.removeAt(items.size - 1) else RowNode(emptyList())
                    items.add(ScriptNode(base, TextNode("\u2032", MathAtomStyle.OPERATOR), null))
                    continue
                }
                if (c.isWhitespace()) {
                    i++
                    continue
                }
                items.add(parseAtom())
            }
            return RowNode(items)
        }

        private fun parseAtom(): MathNode {
            val c = s[i]
            if (c.isDigit()) {
                val start = i
                while (i < s.length && (s[i].isDigit() || (s[i] == '.' && i + 1 < s.length && s[i + 1].isDigit()))) i++
                return TextNode(s.substring(start, i), MathAtomStyle.NUMBER)
            }
            i++
            return when {
                c in 'a'..'z' || c in 'A'..'Z' -> TextNode(c.toString(), MathAtomStyle.VARIABLE)
                c == ',' || c == ';' || c == ':' -> TextNode(c.toString(), MathAtomStyle.PUNCT)
                c == '+' || c == '-' || c == '=' || c == '<' || c == '>' || c == '/' || c == '*' ->
                    TextNode(operatorGlyph(c), MathAtomStyle.OPERATOR)
                c == '(' || c == ')' || c == '[' || c == ']' || c == '|' ->
                    TextNode(c.toString(), MathAtomStyle.OPERATOR)
                else -> TextNode(c.toString(), MathAtomStyle.TEXT)
            }
        }

        private fun operatorGlyph(c: Char): String =
            when (c) {
                '-' -> "\u2212"
                '*' -> "\u2217"
                else -> c.toString()
            }

        /** 解析一个参数：{...} / \command / 单个原子。 */
        private fun parseArgument(): MathNode {
            skipSpaces()
            if (eof()) return RowNode(emptyList())
            return when (s[i]) {
                '{' -> {
                    i++
                    val inner = parseRow(inGroup = true, stopAtRight = false)
                    if (peek() == '}') i++
                    inner
                }
                '\\' -> parseCommand()
                else -> parseAtom()
            }
        }

        private fun parseCommand(): MathNode {
            i++ // 跳过反斜杠
            val name = readCommandName()
            return when (name) {
                "frac", "dfrac", "tfrac" -> {
                    val num = parseArgument()
                    val den = parseArgument()
                    FracNode(num, den)
                }
                "sqrt" -> {
                    var index: MathNode? = null
                    skipSpaces()
                    if (peek() == '[') {
                        i++
                        val start = i
                        while (i < s.length && s[i] != ']') i++
                        index = TextNode(s.substring(start, min(i, s.length)), MathAtomStyle.NUMBER)
                        if (peek() == ']') i++
                    }
                    SqrtNode(index, parseArgument())
                }
                "left" -> {
                    val left = readDelimiter()
                    val body = parseRow(inGroup = false, stopAtRight = true)
                    var right = ""
                    if (s.startsWith("\\right", i)) {
                        i += "\\right".length
                        right = readDelimiter()
                    }
                    DelimNode(left, body, right)
                }
                "right" -> {
                    readDelimiter()
                    RowNode(emptyList())
                }
                "sum" -> parseBigOp("\u2211", large = true)
                "prod" -> parseBigOp("\u220F", large = true)
                "coprod" -> parseBigOp("\u2210", large = true)
                "int" -> parseBigOp("\u222B", large = true)
                "iint" -> parseBigOp("\u222C", large = true)
                "iiint" -> parseBigOp("\u222D", large = true)
                "oint" -> parseBigOp("\u222E", large = true)
                "bigcup" -> parseBigOp("\u22C3", large = true)
                "bigcap" -> parseBigOp("\u22C2", large = true)
                "lim", "max", "min", "sup", "inf", "det", "gcd" -> parseBigOp(name, large = false)
                "text", "textrm", "mbox" -> TextNode(readRawGroup(), MathAtomStyle.TEXT)
                "mathrm", "operatorname" -> TextNode(readRawGroup(), MathAtomStyle.TEXT)
                "mathbf", "textbf", "boldsymbol" -> TextNode(readRawGroup(), MathAtomStyle.TEXT)
                "mathit" -> TextNode(readRawGroup(), MathAtomStyle.VARIABLE)
                "mathbb" -> TextNode(doubleStruck(readRawGroup()), MathAtomStyle.TEXT)
                "mathcal" -> TextNode(readRawGroup(), MathAtomStyle.VARIABLE)
                "vec", "overrightarrow" -> parseArgument()
                "hat", "widehat", "bar", "overline", "underline", "tilde" -> parseArgument()
                "quad" -> SpaceNode(1f)
                "qquad" -> SpaceNode(2f)
                "," -> SpaceNode(0.17f)
                ";" -> SpaceNode(0.28f)
                ":" -> SpaceNode(0.22f)
                "!" -> SpaceNode(-0.17f)
                " " -> SpaceNode(0.25f)
                "\\" -> SpaceNode(0.9f)
                "begin", "end" -> {
                    // 环境名（matrix/aligned/cases…）直接丢掉，内容按普通行排版
                    readRawGroup()
                    RowNode(emptyList())
                }
                else -> commandAtom(name)
            }
        }

        private fun commandAtom(name: String): MathNode {
            GREEK[name]?.let { return TextNode(it, MathAtomStyle.VARIABLE) }
            SYMBOLS[name]?.let { return TextNode(it, MathAtomStyle.OPERATOR) }
            FUNCTIONS[name]?.let { return TextNode(it, MathAtomStyle.FUNCTION) }
            // 未知命令：按字面降级，至少不会丢内容
            return TextNode(name, MathAtomStyle.TEXT)
        }

        private fun parseBigOp(
            symbol: String,
            large: Boolean,
        ): MathNode {
            var lower: MathNode? = null
            var upper: MathNode? = null
            var guard = 0
            while (guard++ < 4) {
                skipSpaces()
                when (peek()) {
                    '_' -> {
                        i++
                        lower = parseArgument()
                    }
                    '^' -> {
                        i++
                        upper = parseArgument()
                    }
                    else -> return BigOpNode(symbol, lower, upper, large)
                }
            }
            return BigOpNode(symbol, lower, upper, large)
        }

        private fun readCommandName(): String {
            if (eof()) return ""
            val c = s[i]
            if (c in 'a'..'z' || c in 'A'..'Z') {
                val start = i
                while (i < s.length && (s[i] in 'a'..'z' || s[i] in 'A'..'Z')) i++
                return s.substring(start, i)
            }
            i++
            return c.toString()
        }

        private fun readRawGroup(): String {
            skipSpaces()
            if (eof() || s[i] != '{') {
                if (eof()) return ""
                return s[i++].toString()
            }
            i++
            val sb = StringBuilder()
            var depth = 1
            while (i < s.length && depth > 0) {
                val c = s[i++]
                when (c) {
                    '{' -> {
                        depth++
                        sb.append(c)
                    }
                    '}' -> {
                        depth--
                        if (depth > 0) sb.append(c)
                    }
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun readDelimiter(): String {
            skipSpaces()
            if (eof()) return ""
            if (s[i] == '\\') {
                i++
                return when (val name = readCommandName()) {
                    "{" -> "{"
                    "}" -> "}"
                    "|" -> "\u2016"
                    "langle" -> "\u27E8"
                    "rangle" -> "\u27E9"
                    "lfloor" -> "\u230A"
                    "rfloor" -> "\u230B"
                    "lceil" -> "\u2308"
                    "rceil" -> "\u2309"
                    else -> DELIM_ALIASES[name] ?: ""
                }
            }
            val c = s[i++]
            return if (c == '.') "" else c.toString()
        }
    }

    private fun doubleStruck(raw: String): String =
        raw.map {
            when (it) {
                'R' -> '\u211D'
                'N' -> '\u2115'
                'Z' -> '\u2124'
                'Q' -> '\u211A'
                'C' -> '\u2102'
                else -> it
            }
        }.joinToString("")

    private val DELIM_ALIASES =
        mapOf(
            "vert" to "|",
            "Vert" to "\u2016",
            "lbrack" to "[",
            "rbrack" to "]",
        )

    private val GREEK =
        mapOf(
            "alpha" to "\u03B1",
            "beta" to "\u03B2",
            "gamma" to "\u03B3",
            "delta" to "\u03B4",
            "epsilon" to "\u03B5",
            "varepsilon" to "\u03F5",
            "zeta" to "\u03B6",
            "eta" to "\u03B7",
            "theta" to "\u03B8",
            "vartheta" to "\u03D1",
            "iota" to "\u03B9",
            "kappa" to "\u03BA",
            "lambda" to "\u03BB",
            "mu" to "\u03BC",
            "nu" to "\u03BD",
            "xi" to "\u03BE",
            "pi" to "\u03C0",
            "rho" to "\u03C1",
            "sigma" to "\u03C3",
            "tau" to "\u03C4",
            "upsilon" to "\u03C5",
            "phi" to "\u03C6",
            "varphi" to "\u03D5",
            "chi" to "\u03C7",
            "psi" to "\u03C8",
            "omega" to "\u03C9",
            "Gamma" to "\u0393",
            "Delta" to "\u0394",
            "Theta" to "\u0398",
            "Lambda" to "\u039B",
            "Xi" to "\u039E",
            "Pi" to "\u03A0",
            "Sigma" to "\u03A3",
            "Upsilon" to "\u03A5",
            "Phi" to "\u03A6",
            "Psi" to "\u03A8",
            "Omega" to "\u03A9",
        )

    private val SYMBOLS =
        mapOf(
            "times" to "\u00D7",
            "cdot" to "\u00B7",
            "div" to "\u00F7",
            "pm" to "\u00B1",
            "mp" to "\u2213",
            "leq" to "\u2264",
            "le" to "\u2264",
            "geq" to "\u2265",
            "ge" to "\u2265",
            "neq" to "\u2260",
            "ne" to "\u2260",
            "approx" to "\u2248",
            "equiv" to "\u2261",
            "sim" to "\u223C",
            "propto" to "\u221D",
            "infty" to "\u221E",
            "to" to "\u2192",
            "rightarrow" to "\u2192",
            "leftarrow" to "\u2190",
            "Rightarrow" to "\u21D2",
            "Leftarrow" to "\u21D0",
            "leftrightarrow" to "\u2194",
            "in" to "\u2208",
            "notin" to "\u2209",
            "subset" to "\u2282",
            "subseteq" to "\u2286",
            "supset" to "\u2283",
            "cup" to "\u222A",
            "cap" to "\u2229",
            "forall" to "\u2200",
            "exists" to "\u2203",
            "partial" to "\u2202",
            "nabla" to "\u2207",
            "angle" to "\u2220",
            "degree" to "\u00B0",
            "circ" to "\u00B0",
            "ldots" to "\u2026",
            "dots" to "\u2026",
            "cdots" to "\u22EF",
            "therefore" to "\u2234",
            "because" to "\u2235",
            "prime" to "\u2032",
            "ast" to "\u2217",
            "star" to "\u22C6",
            "perp" to "\u22A5",
            "parallel" to "\u2225",
        )

    private val FUNCTIONS =
        mapOf(
            "sin" to "sin",
            "cos" to "cos",
            "tan" to "tan",
            "cot" to "cot",
            "sec" to "sec",
            "csc" to "csc",
            "arcsin" to "arcsin",
            "arccos" to "arccos",
            "arctan" to "arctan",
            "sinh" to "sinh",
            "cosh" to "cosh",
            "tanh" to "tanh",
            "log" to "log",
            "ln" to "ln",
            "lg" to "lg",
            "exp" to "exp",
            "mod" to "mod",
        )
}

// ============================== 排版盒 ==============================

/** 一个排版完成的公式片段：宽度 + 基线上/下的高度 + 绘制动作。 */
private class MathBox(
    val width: Float,
    val ascent: Float,
    val descent: Float,
    val draw: DrawScope.(left: Float, baseline: Float) -> Unit,
) {
    val height: Float get() = ascent + descent
}

private class MathMeasurer(
    private val measurer: TextMeasurer,
    private val density: Density,
    private val color: Color,
) {
    fun measure(
        node: MathNode,
        sizePx: Float,
    ): MathBox =
        when (node) {
            is RowNode -> rowBox(node.items.map { measure(it, sizePx) }, node.items, sizePx)
            is TextNode -> textBox(node, sizePx)
            is FracNode -> fracBox(node, sizePx)
            is ScriptNode -> scriptBox(node, sizePx)
            is SqrtNode -> sqrtBox(node, sizePx)
            is BigOpNode -> bigOpBox(node, sizePx)
            is DelimNode -> delimBox(node, sizePx)
            is SpaceNode -> MathBox(max(0f, node.em * sizePx), 0f, 0f) { _, _ -> }
        }

    private fun textBox(
        node: TextNode,
        sizePx: Float,
    ): MathBox {
        if (node.text.isEmpty()) return MathBox(0f, 0f, 0f) { _, _ -> }
        val style =
            TextStyle(
                color = color,
                fontSize = with(density) { sizePx.toSp() },
                fontFamily = if (node.style == MathAtomStyle.TEXT) FontFamily.Default else FontFamily.Serif,
                fontStyle = if (node.style == MathAtomStyle.VARIABLE) FontStyle.Italic else FontStyle.Normal,
                fontWeight = if (node.style == MathAtomStyle.FUNCTION) FontWeight.Medium else FontWeight.Normal,
            )
        val layout = measurer.measure(AnnotatedString(node.text), style, maxLines = 1)
        val w = layout.size.width.toFloat()
        val ascent = if (layout.lineCount > 0) layout.firstBaseline else sizePx * 0.75f
        val safeAscent = if (ascent.isFinite() && ascent > 0f) ascent else sizePx * 0.75f
        val descent = max(0f, layout.size.height - safeAscent)
        return MathBox(w, safeAscent, descent) { left, baseline ->
            drawText(layout, topLeft = Offset(left, baseline - safeAscent))
        }
    }

    private fun rowBox(
        boxes: List<MathBox>,
        nodes: List<MathNode>,
        sizePx: Float,
    ): MathBox {
        if (boxes.isEmpty()) return MathBox(0f, 0f, 0f) { _, _ -> }
        val gaps = FloatArray(boxes.size)
        var width = 0f
        var ascent = 0f
        var descent = 0f
        for (idx in boxes.indices) {
            if (idx > 0) {
                gaps[idx] = gapBetween(nodes[idx - 1], nodes[idx], sizePx)
                width += gaps[idx]
            }
            width += boxes[idx].width
            ascent = max(ascent, boxes[idx].ascent)
            descent = max(descent, boxes[idx].descent)
        }
        return MathBox(width, ascent, descent) { left, baseline ->
            var x = left
            for (idx in boxes.indices) {
                x += gaps[idx]
                boxes[idx].draw(this, x, baseline)
                x += boxes[idx].width
            }
        }
    }

    /** 数学间距：二元运算符两侧、逗号后面留白，函数名和变量之间留一点。 */
    private fun gapBetween(
        prev: MathNode,
        next: MathNode,
        sizePx: Float,
    ): Float {
        val a = (prev as? TextNode)?.style
        val b = (next as? TextNode)?.style
        // 分式/根号/求和/括号这类结构盒与邻字符之间必须留缝，否则会贴在一起
        val heavyNeighbour = prev !is TextNode || next !is TextNode
        return when {
            a == MathAtomStyle.OPERATOR || b == MathAtomStyle.OPERATOR -> sizePx * 0.18f
            a == MathAtomStyle.PUNCT -> sizePx * 0.14f
            a == MathAtomStyle.FUNCTION && b == MathAtomStyle.VARIABLE -> sizePx * 0.08f
            heavyNeighbour -> sizePx * 0.08f
            a == MathAtomStyle.TEXT && b != MathAtomStyle.TEXT -> sizePx * 0.07f
            else -> 0f
        }
    }

    private fun fracBox(
        node: FracNode,
        sizePx: Float,
    ): MathBox {
        val inner = sizePx * FRAC_SCALE
        val num = measure(node.num, inner)
        val den = measure(node.den, inner)
        val axis = sizePx * AXIS_HEIGHT
        val gap = sizePx * FRAC_GAP
        val rule = max(1f, sizePx * RULE_THICKNESS)
        val pad = sizePx * 0.12f
        val width = max(num.width, den.width) + pad * 2
        // 分子必须整体落在分数线之上、分母整体落在之下：
        // 基线上移量 = 轴高 + 半条线 + 间隙 + 字形自身下降高度（只按 gap 平移会让分子压到线上）。
        val numBaseline = -(axis + rule / 2f + gap + num.descent)
        val denBaseline = -axis + rule / 2f + gap + den.ascent
        val ascent = axis + rule / 2f + gap + num.height
        val descent = max(0f, den.height + gap + rule / 2f - axis)
        return MathBox(width, ascent, descent) { left, baseline ->
            num.draw(this, left + (width - num.width) / 2f, baseline + numBaseline)
            den.draw(this, left + (width - den.width) / 2f, baseline + denBaseline)
            drawRect(
                color = color,
                topLeft = Offset(left, baseline - axis - rule / 2f),
                size = Size(width, rule),
            )
        }
    }

    private fun scriptBox(
        node: ScriptNode,
        sizePx: Float,
    ): MathBox {
        val base = measure(node.base, sizePx)
        val scriptSize = sizePx * SCRIPT_SCALE
        val sup = node.sup?.let { measure(it, scriptSize) }
        val sub = node.sub?.let { measure(it, scriptSize) }
        val kern = sizePx * 0.05f
        val scriptWidth = max(sup?.width ?: 0f, sub?.width ?: 0f)
        val width = base.width + if (scriptWidth > 0f) kern + scriptWidth else 0f
        // 底数是大盒子（分式、括号、根号）时上标要贴到它的顶部，否则会吊在中间
        val upShift = max(sizePx * SCRIPT_UP, base.ascent - sizePx * 0.62f)
        val downShift = sizePx * SCRIPT_DOWN
        val ascent = max(base.ascent, if (sup != null) upShift + sup.ascent else 0f)
        val descent = max(base.descent, if (sub != null) downShift + sub.descent else 0f)
        return MathBox(width, ascent, descent) { left, baseline ->
            base.draw(this, left, baseline)
            sup?.draw(this, left + base.width + kern, baseline - upShift)
            sub?.draw(this, left + base.width + kern, baseline + downShift)
        }
    }

    private fun sqrtBox(
        node: SqrtNode,
        sizePx: Float,
    ): MathBox {
        val body = measure(node.body, sizePx)
        val index = node.index?.let { measure(it, sizePx * 0.52f) }
        val padTop = sizePx * 0.16f
        val padRight = sizePx * 0.10f
        val hook = sizePx * 0.62f
        val rule = max(1f, sizePx * RULE_THICKNESS)
        val indexWidth = index?.width ?: 0f
        val width = hook + indexWidth + body.width + padRight
        val ascent = body.ascent + padTop
        val descent = body.descent + sizePx * 0.04f
        return MathBox(width, ascent, descent) { left, baseline ->
            val top = baseline - body.ascent - padTop
            val bottom = baseline + body.descent + sizePx * 0.04f
            val x0 = left + indexWidth
            val path =
                Path().apply {
                    moveTo(x0 + hook * 0.10f, top + (bottom - top) * 0.62f)
                    lineTo(x0 + hook * 0.34f, bottom)
                    lineTo(x0 + hook, top)
                    lineTo(left + width, top)
                }
            drawPath(path, color = color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = rule))
            index?.let { it.draw(this, left, top + it.ascent) }
            body.draw(this, x0 + hook + padRight, baseline)
        }
    }

    private fun bigOpBox(
        node: BigOpNode,
        sizePx: Float,
    ): MathBox {
        val opSize = if (node.large) sizePx * 1.55f else sizePx
        val op = textBox(TextNode(node.symbol, MathAtomStyle.FUNCTION), opSize)
        val limitSize = sizePx * 0.62f
        val upper = node.upper?.let { measure(it, limitSize) }
        val lower = node.lower?.let { measure(it, limitSize) }
        val gap = sizePx * 0.14f
        val width = max(op.width, max(upper?.width ?: 0f, lower?.width ?: 0f))
        val ascent = op.ascent + (if (upper != null) gap + upper.height else 0f)
        val descent = op.descent + (if (lower != null) gap + lower.height else 0f)
        return MathBox(width, ascent, descent) { left, baseline ->
            op.draw(this, left + (width - op.width) / 2f, baseline)
            upper?.draw(this, left + (width - upper.width) / 2f, baseline - op.ascent - gap - upper.descent)
            lower?.draw(this, left + (width - lower.width) / 2f, baseline + op.descent + gap + lower.ascent)
        }
    }

    private fun delimBox(
        node: DelimNode,
        sizePx: Float,
    ): MathBox {
        val body = measure(node.body, sizePx)
        if (node.left.isEmpty() && node.right.isEmpty()) return body
        // 圆括号用路径画：按内容高度精确取高，线宽恒定，避免放大字号后笔画变得又粗又笨。
        val height = body.height * 1.06f
        val extra = (height - body.height) / 2f
        val rule = max(1.2f, sizePx * 0.06f)
        val parenW = sizePx * 0.34f
        val leftParen = node.left == "(" || node.left == ")"
        val rightParen = node.right == "(" || node.right == ")"
        // 方括号、花括号等仍用字形，但限制放大倍数，防止字重失控
        val glyphSize = min(sizePx * 1.75f, max(sizePx, height * 0.92f))
        val leftGlyph =
            if (node.left.isNotEmpty() && !leftParen) {
                textBox(TextNode(node.left, MathAtomStyle.OPERATOR), glyphSize)
            } else {
                null
            }
        val rightGlyph =
            if (node.right.isNotEmpty() && !rightParen) {
                textBox(TextNode(node.right, MathAtomStyle.OPERATOR), glyphSize)
            } else {
                null
            }
        val leftW = if (leftParen) parenW else leftGlyph?.width ?: 0f
        val rightW = if (rightParen) parenW else rightGlyph?.width ?: 0f
        val width = leftW + body.width + rightW
        val contentCenter = (body.ascent - body.descent) / 2f
        val leftShift = leftGlyph?.let { contentCenter - (it.ascent - it.descent) / 2f } ?: 0f
        val rightShift = rightGlyph?.let { contentCenter - (it.ascent - it.descent) / 2f } ?: 0f
        val ascent = max(body.ascent + extra, leftGlyph?.let { it.ascent + leftShift } ?: 0f)
        val descent = max(body.descent + extra, rightGlyph?.let { it.descent - rightShift } ?: 0f)
        return MathBox(width, ascent, descent) { leftPos, baseline ->
            var x = leftPos
            val top = baseline - ascent
            if (leftParen) {
                val p =
                    Path().apply {
                        moveTo(x + parenW, top)
                        quadraticBezierTo(x, top + height / 2f, x + parenW, top + height)
                    }
                drawPath(p, color = color, style = Stroke(width = rule, cap = StrokeCap.Round))
            } else {
                leftGlyph?.draw(this, x, baseline - leftShift)
            }
            x += leftW
            body.draw(this, x, baseline)
            x += body.width
            if (rightParen) {
                val p =
                    Path().apply {
                        moveTo(x, top)
                        quadraticBezierTo(x + parenW, top + height / 2f, x, top + height)
                    }
                drawPath(p, color = color, style = Stroke(width = rule, cap = StrokeCap.Round))
            } else {
                rightGlyph?.draw(this, x, baseline - rightShift)
            }
        }
    }

    private companion object {
        const val AXIS_HEIGHT = 0.27f
        const val RULE_THICKNESS = 0.045f
        const val FRAC_SCALE = 0.94f
        const val FRAC_GAP = 0.13f
        const val SCRIPT_SCALE = 0.68f
        const val SCRIPT_UP = 0.42f
        const val SCRIPT_DOWN = 0.20f
    }
}

// ============================== 对外组件 ==============================

/**
 * 独占一行的公式（总结里的「公式」区）。
 * 宽度不够时整体等比缩小，绝不横向溢出；解析失败退回原文。
 */
@Composable
fun LatexFormula(
    latex: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 17.sp,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val sizePx = with(density) { fontSize.toPx() }
    val box =
        remember(latex, sizePx, color) {
            runCatching {
                MathMeasurer(measurer, density, color).measure(LatexParser.parse(latex), sizePx)
            }.getOrNull()
        }
    if (box == null || box.width <= 0.5f || box.height <= 0.5f) {
        Text(text = latex, modifier = modifier, fontSize = fontSize, color = color)
        return
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val maxWidth = constraints.maxWidth.toFloat()
        val factor = if (maxWidth > 0f && box.width > maxWidth) maxWidth / box.width else 1f
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(with(density) { (box.height * factor).toDp() }),
        ) {
            scale(factor, pivot = Offset.Zero) {
                box.draw(this, 0f, box.ascent)
            }
        }
    }
}

/** 文本里的公式片段。 */
internal sealed interface MathSegment {
    data class Plain(val text: String) : MathSegment

    data class Formula(val latex: String, val display: Boolean) : MathSegment
}

/**
 * 把一段文本按 $...$ / $$...$$ / \(...\) / \[...\] 切开。
 * 未闭合或像价格（$ 后紧跟空格/数字结尾）的不算公式，原样保留。
 */
internal fun splitMathSegments(text: String): List<MathSegment> {
    val out = mutableListOf<MathSegment>()
    val plain = StringBuilder()
    var i = 0

    fun flush() {
        if (plain.isNotEmpty()) {
            out.add(MathSegment.Plain(plain.toString()))
            plain.clear()
        }
    }

    while (i < text.length) {
        val marker =
            when {
                text.startsWith("$$", i) -> "$$"
                text.startsWith("\\[", i) -> "\\["
                text.startsWith("\\(", i) -> "\\("
                text[i] == '$' -> "$"
                else -> null
            }
        if (marker == null) {
            plain.append(text[i])
            i++
            continue
        }
        val close =
            when (marker) {
                "$$" -> "$$"
                "\\[" -> "\\]"
                "\\(" -> "\\)"
                else -> "$"
            }
        val end = text.indexOf(close, i + marker.length)
        if (end < 0) {
            plain.append(text[i])
            i++
            continue
        }
        val body = text.substring(i + marker.length, end)
        // 价格/货币误判防护：单 $ 且内容空白或像数字金额，不当公式
        val looksLikeMoney = marker == "$" && (body.isBlank() || body.trim().all { it.isDigit() || it == '.' || it == ',' })
        if (looksLikeMoney) {
            plain.append(text[i])
            i++
            continue
        }
        flush()
        out.add(MathSegment.Formula(body, marker == "$$" || marker == "\\["))
        i = end + close.length
    }
    flush()
    return out
}

/**
 * 文本 + 行内公式混排。没有公式时等价于普通 Text，
 * 有公式时用 InlineTextContent 把公式嵌进文字流，换行交给 Compose。
 */
@Composable
fun MathText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = Color.Unspecified,
    maxInlineWidth: Dp = 260.dp,
) {
    val segments = remember(text) { splitMathSegments(text) }
    val resolvedColor = if (color == Color.Unspecified) LocalContentColor.current else color
    if (segments.none { it is MathSegment.Formula }) {
        Text(text = text, modifier = modifier, style = style, color = resolvedColor)
        return
    }

    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val fontSize = if (style.fontSize == TextUnit.Unspecified) 16.sp else style.fontSize
    val sizePx = with(density) { fontSize.toPx() }
    val capPx = with(density) { maxInlineWidth.toPx() }

    val boxes =
        remember(segments, sizePx, resolvedColor, capPx) {
            segments.map { segment ->
                if (segment !is MathSegment.Formula) {
                    null
                } else {
                    runCatching {
                        val box = MathMeasurer(measurer, density, resolvedColor).measure(LatexParser.parse(segment.latex), sizePx)
                        val factor = if (box.width > capPx && box.width > 0f) capPx / box.width else 1f
                        box to factor
                    }.getOrNull()
                }
            }
        }

    val inlineContent = mutableMapOf<String, InlineTextContent>()
    boxes.forEachIndexed { index, pair ->
        if (pair == null) return@forEachIndexed
        val (box, factor) = pair
        val widthDp = with(density) { (box.width * factor).toDp() }
        val heightDp = with(density) { (box.height * factor).toDp() }
        // Placeholder 的宽高是 TextUnit（sp），用 density 把像素换算过去，避免字体缩放时错位
        val widthSp = with(density) { (box.width * factor).toSp() }
        val heightSp = with(density) { (box.height * factor).toSp() }
        inlineContent["math_$index"] =
            InlineTextContent(
                Placeholder(
                    width = widthSp,
                    height = heightSp,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextBottom,
                ),
            ) {
                Canvas(Modifier.width(widthDp).height(heightDp)) {
                    scale(factor, pivot = Offset.Zero) {
                        box.draw(this, 0f, box.ascent)
                    }
                }
            }
    }

    val annotated =
        buildAnnotatedString {
            segments.forEachIndexed { index, segment ->
                when (segment) {
                    is MathSegment.Plain -> append(segment.text)
                    is MathSegment.Formula ->
                        if (boxes[index] != null) {
                            appendInlineContent("math_$index", segment.latex)
                        } else {
                            append(segment.latex)
                        }
                }
            }
        }
    Text(
        text = annotated,
        modifier = modifier,
        style = style,
        color = resolvedColor,
        inlineContent = inlineContent,
    )
}

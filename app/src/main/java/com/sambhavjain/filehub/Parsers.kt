package com.sambhavjain.filehub

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.math.BigDecimal
import java.math.MathContext
import java.util.zip.ZipFile

private fun XmlPullParser.ln(): String = (name ?: "").substringAfter(':')
private fun XmlPullParser.attr(key: String): String? {
    for (i in 0 until attributeCount) if (getAttributeName(i).substringAfter(':') == key) return getAttributeValue(i)
    return null
}
private fun parserOf(s: InputStream): XmlPullParser = Xml.newPullParser().also { it.setInput(s, null) }
private fun XmlPullParser.skip() {
    var d = 1
    while (d > 0) when (next()) { XmlPullParser.START_TAG -> d++; XmlPullParser.END_TAG -> d--; XmlPullParser.END_DOCUMENT -> return }
}

// ---------------- Spreadsheet ----------------
class Sheet(val name: String, val rows: List<List<String>>, val truncated: Boolean)

const val MAX_ROWS = 5000
const val MAX_COLS = 60

object Sheets {
    fun sheetNames(f: File): List<String> = ZipFile(f).use { z -> workbook(z).map { it.first } }

    private fun workbook(z: ZipFile): List<Pair<String, String>> {
        val rels = HashMap<String, String>()
        z.getEntry("xl/_rels/workbook.xml.rels")?.let { e ->
            val p = parserOf(z.getInputStream(e))
            while (p.next() != XmlPullParser.END_DOCUMENT) if (p.eventType == XmlPullParser.START_TAG && p.ln() == "Relationship")
                rels[p.attr("Id") ?: ""] = p.attr("Target") ?: ""
        }
        val out = ArrayList<Pair<String, String>>()
        val e = z.getEntry("xl/workbook.xml") ?: throw IllegalStateException("Not a valid xlsx file")
        val p = parserOf(z.getInputStream(e))
        while (p.next() != XmlPullParser.END_DOCUMENT) if (p.eventType == XmlPullParser.START_TAG && p.ln() == "sheet") {
            val rid = p.attr("id") ?: ""
            var t = rels[rid] ?: "worksheets/sheet${out.size + 1}.xml"
            t = if (t.startsWith("/")) t.trimStart('/') else "xl/$t"
            out += (p.attr("name") ?: "Sheet${out.size + 1}") to t
        }
        return out
    }

    private fun sharedStrings(z: ZipFile): List<String> {
        val e = z.getEntry("xl/sharedStrings.xml") ?: return emptyList()
        val out = ArrayList<String>()
        val p = parserOf(z.getInputStream(e))
        var sb: StringBuilder? = null
        var inRPh = false
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.ln()) {
                    "si" -> sb = StringBuilder()
                    "rPh" -> inRPh = true
                    "t" -> { val s = p.nextText(); if (!inRPh) sb?.append(s) }
                }
                XmlPullParser.END_TAG -> when (p.ln()) {
                    "si" -> { out += sb.toString(); sb = null }
                    "rPh" -> inRPh = false
                }
            }
        }
        return out
    }

    private fun dateStyles(z: ZipFile): Set<Int> {
        val e = z.getEntry("xl/styles.xml") ?: return emptySet()
        val custom = HashMap<Int, String>()
        val xfs = ArrayList<Int>()
        val p = parserOf(z.getInputStream(e))
        var inXfs = false
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG) when (p.ln()) {
                "numFmt" -> custom[p.attr("numFmtId")?.toIntOrNull() ?: -1] = p.attr("formatCode") ?: ""
                "cellXfs" -> inXfs = true
                "xf" -> if (inXfs) xfs += p.attr("numFmtId")?.toIntOrNull() ?: 0
            } else if (p.eventType == XmlPullParser.END_TAG && p.ln() == "cellXfs") inXfs = false
        }
        val res = HashSet<Int>()
        xfs.forEachIndexed { i, id ->
            val code = custom[id]
            val isDate = if (code != null) Regex("(?i)(?<![\\[\"])[dmyhs]").containsMatchIn(code.replace(Regex("\"[^\"]*\""), "").replace(Regex("\\[[^\\]]*\\]"), "")) && !code.contains("0.0")
            else id in 14..22 || id in 45..47
            if (isDate) res += i
        }
        return res
    }

    private fun colIndex(ref: String): Int {
        var n = 0
        for (c in ref) { if (c in 'A'..'Z') n = n * 26 + (c - 'A' + 1) else if (c in 'a'..'z') n = n * 26 + (c - 'a' + 1) else break }
        return n - 1
    }

    private fun fmtNum(v: String): String {
        val d = v.toDoubleOrNull() ?: return v
        if (d == Math.floor(d) && Math.abs(d) < 1e15) return d.toLong().toString()
        return BigDecimal(d).round(MathContext(10)).stripTrailingZeros().toPlainString()
    }

    private fun fmtDate(v: String): String {
        val d = v.toDoubleOrNull() ?: return v
        val ms = ((d - 25569.0) * 86400000.0).toLong()
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = ms }
        val hasTime = d != Math.floor(d)
        val s = "%04d-%02d-%02d".format(cal.get(1), cal.get(2) + 1, cal.get(5))
        return if (hasTime) s + " %02d:%02d".format(cal.get(11), cal.get(12)) else s
    }

    fun readSheet(f: File, index: Int): Sheet = ZipFile(f).use { z ->
        val wb = workbook(z)
        val (name, path) = wb.getOrNull(index) ?: throw IllegalStateException("Sheet not found")
        val ss = sharedStrings(z)
        val dates = dateStyles(z)
        val e = z.getEntry(path) ?: throw IllegalStateException("Sheet data missing")
        val rows = ArrayList<List<String>>()
        var truncated = false
        val p = parserOf(z.getInputStream(e))
        var cur: MutableList<String>? = null
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG) when (p.ln()) {
                "row" -> {
                    val r = (p.attr("r")?.toIntOrNull() ?: (rows.size + 1)) - 1
                    if (r >= MAX_ROWS) { truncated = true; break }
                    while (rows.size < r) rows += emptyList<String>()
                    cur = ArrayList()
                }
                "c" -> {
                    val col = colIndex(p.attr("r") ?: "")
                    val t = p.attr("t"); val s = p.attr("s")?.toIntOrNull()
                    var v = ""; var inline = StringBuilder()
                    val depth = p.depth
                    while (!(p.next() == XmlPullParser.END_TAG && p.depth == depth)) {
                        if (p.eventType == XmlPullParser.START_TAG) when (p.ln()) {
                            "v" -> v = p.nextText()
                            "t" -> inline.append(p.nextText())
                        }
                        if (p.eventType == XmlPullParser.END_DOCUMENT) break
                    }
                    val text = when (t) {
                        "s" -> ss.getOrElse(v.toIntOrNull() ?: -1) { "" }
                        "inlineStr" -> inline.toString()
                        "b" -> if (v == "1") "TRUE" else "FALSE"
                        "str", "e" -> v
                        else -> if (v.isEmpty()) "" else if (s != null && s in dates) fmtDate(v) else fmtNum(v)
                    }
                    if (col in 0 until MAX_COLS) {
                        val c = cur ?: ArrayList<String>().also { cur = it }
                        while (c.size < col) c += ""
                        c += text
                    }
                }
            } else if (p.eventType == XmlPullParser.END_TAG && p.ln() == "row") { rows += cur ?: emptyList<String>(); cur = null }
        }
        Sheet(name, rows, truncated)
    }

    fun readCsv(f: File): Sheet {
        val text = f.inputStream().use { it.readUpTo(8_000_000) }.toString(Charsets.UTF_8).removePrefix("﻿")
        val first = text.lineSequence().firstOrNull() ?: ""
        val delim = listOf(',', ';', '\t', '|').maxBy { d -> first.count { it == d } }
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>(); val sb = StringBuilder(); var q = false; var i = 0
        var truncated = false
        while (i < text.length) {
            val c = text[i]
            when {
                q -> if (c == '"') { if (i + 1 < text.length && text[i + 1] == '"') { sb.append('"'); i++ } else q = false } else sb.append(c)
                c == '"' -> q = true
                c == delim -> { row += sb.toString(); sb.setLength(0) }
                c == '\n' || c == '\r' -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    row += sb.toString(); sb.setLength(0)
                    rows += row.take(MAX_COLS); row = ArrayList()
                    if (rows.size >= MAX_ROWS) { truncated = true; break }
                }
                else -> sb.append(c)
            }
            i++
        }
        if (!truncated && (sb.isNotEmpty() || row.isNotEmpty())) { row += sb.toString(); rows += row.take(MAX_COLS) }
        return Sheet(f.name, rows, truncated)
    }
}

// ---------------- Word ----------------
class Run(val text: String, val bold: Boolean, val italic: Boolean, val underline: Boolean, val strike: Boolean, val halfPt: Int?, val color: Int?)
sealed class Block
class Para(val runs: List<Run>, val heading: Int, val listPrefix: String?, val level: Int, val align: String?, val images: List<String>) : Block()
class Table(val rows: List<List<String>>) : Block()

class DocxDoc(val blocks: List<Block>)

object Docx {
    fun parse(f: File): DocxDoc = ZipFile(f).use { z ->
        val docEntry = z.getEntry("word/document.xml") ?: throw IllegalStateException("Not a valid docx file")
        val rels = HashMap<String, String>()
        z.getEntry("word/_rels/document.xml.rels")?.let { e ->
            val p = parserOf(z.getInputStream(e))
            while (p.next() != XmlPullParser.END_DOCUMENT) if (p.eventType == XmlPullParser.START_TAG && p.ln() == "Relationship")
                rels[p.attr("Id") ?: ""] = p.attr("Target") ?: ""
        }
        val styles = HashMap<String, String>()   // styleId -> lower-case name
        z.getEntry("word/styles.xml")?.let { e ->
            val p = parserOf(z.getInputStream(e)); var id: String? = null
            while (p.next() != XmlPullParser.END_DOCUMENT) if (p.eventType == XmlPullParser.START_TAG) when (p.ln()) {
                "style" -> id = p.attr("styleId")
                "name" -> id?.let { styles[it] = (p.attr("val") ?: "").lowercase() }
            }
        }
        val numFmt = HashMap<Int, HashMap<Int, String>>()   // abstractNumId -> ilvl -> fmt
        val numMap = HashMap<Int, Int>()
        z.getEntry("word/numbering.xml")?.let { e ->
            val p = parserOf(z.getInputStream(e)); var abs = -1; var lvl = -1; var num = -1
            while (p.next() != XmlPullParser.END_DOCUMENT) if (p.eventType == XmlPullParser.START_TAG) when (p.ln()) {
                "abstractNum" -> abs = p.attr("abstractNumId")?.toIntOrNull() ?: -1
                "lvl" -> lvl = p.attr("ilvl")?.toIntOrNull() ?: 0
                "numFmt" -> numFmt.getOrPut(abs) { HashMap() }[lvl] = p.attr("val") ?: ""
                "num" -> num = p.attr("numId")?.toIntOrNull() ?: -1
                "abstractNumId" -> if (num >= 0) numMap[num] = p.attr("val")?.toIntOrNull() ?: -1
            }
        }
        val counters = HashMap<String, IntArray>()
        val blocks = ArrayList<Block>()
        val p = parserOf(z.getInputStream(docEntry))
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG) when (p.ln()) {
                "p" -> blocks += readPara(p, rels, styles, numFmt, numMap, counters)
                "tbl" -> blocks += readTable(p, rels, styles, numFmt, numMap, counters)
            }
            if (blocks.size > 20000) break
        }
        DocxDoc(blocks)
    }



    fun imageBytes(f: File, target: String): ByteArray? = runCatching {
        ZipFile(f).use { z ->
            val path = if (target.startsWith("/")) target.trimStart('/') else "word/" + target
            val e = z.getEntry(path) ?: z.getEntry(java.net.URI(path).normalize().path) ?: return null
            if (e.size > 15_000_000) return null
            z.getInputStream(e).readBytes()
        }
    }.getOrNull()

    private fun readPara(p: XmlPullParser, rels: Map<String, String>, styles: Map<String, String>, numFmt: Map<Int, Map<Int, String>>,
                         numMap: Map<Int, Int>, counters: HashMap<String, IntArray>): Para {
        val runs = ArrayList<Run>(); val images = ArrayList<String>()
        var style: String? = null; var numId = -1; var ilvl = 0; var jc: String? = null
        val depth = p.depth
        while (!(p.next() == XmlPullParser.END_TAG && p.depth == depth)) {
            if (p.eventType == XmlPullParser.END_DOCUMENT) break
            if (p.eventType != XmlPullParser.START_TAG) continue
            when (p.ln()) {
                "pStyle" -> style = p.attr("val")
                "numId" -> numId = p.attr("val")?.toIntOrNull() ?: -1
                "ilvl" -> ilvl = p.attr("val")?.toIntOrNull() ?: 0
                "jc" -> jc = p.attr("val")
                "r" -> readRun(p, runs, images, rels)
            }
        }
        val sname = styles[style] ?: (style ?: "").lowercase()
        var heading = 0
        Regex("heading\\s*(\\d)").find(sname)?.let { heading = it.groupValues[1].toInt().coerceIn(1, 6) }
        if (sname == "title") heading = 1 else if (sname == "subtitle") heading = 3
        var prefix: String? = null
        if (numId > 0 || sname.contains("list")) {
            val fmt = numFmt[numMap[numId]]?.get(ilvl)
            if (numId > 0 && fmt != null && fmt != "bullet" && fmt != "none") {
                val c = counters.getOrPut("$numId") { IntArray(10) }
                c[ilvl.coerceIn(0, 9)]++
                for (k in ilvl + 1..9) c[k] = 0
                val n = c[ilvl.coerceIn(0, 9)]
                prefix = when (fmt) {
                    "lowerLetter" -> ('a' + (n - 1) % 26) + "."
                    "upperLetter" -> ('A' + (n - 1) % 26) + "."
                    "lowerRoman", "upperRoman" -> roman(n, fmt == "lowerRoman") + "."
                    else -> "$n."
                }
            } else prefix = "•"
        }
        return Para(runs, heading, prefix, ilvl, jc, images.distinct())
    }

    private fun roman(n: Int, lower: Boolean): String {
        val v = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val s = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
        var x = n; val sb = StringBuilder()
        for (i in v.indices) while (x >= v[i]) { sb.append(s[i]); x -= v[i] }
        return if (lower) sb.toString().lowercase() else sb.toString()
    }

    private fun readRun(p: XmlPullParser, out: MutableList<Run>, images: MutableList<String>, rels: Map<String, String>) {
        var b = false; var i = false; var u = false; var s = false; var sz: Int? = null; var col: Int? = null
        val sb = StringBuilder()
        val depth = p.depth
        fun flag(): Boolean { val v = p.attr("val"); return v == null || (v != "0" && v != "false" && v != "none") }
        while (!(p.next() == XmlPullParser.END_TAG && p.depth == depth)) {
            if (p.eventType == XmlPullParser.END_DOCUMENT) break
            if (p.eventType != XmlPullParser.START_TAG) continue
            when (p.ln()) {
                "b" -> b = flag(); "i" -> i = flag(); "u" -> u = flag(); "strike" -> s = flag()
                "sz" -> sz = p.attr("val")?.toIntOrNull()
                "color" -> col = p.attr("val")?.takeIf { it.length == 6 }?.toIntOrNull(16)?.let { 0xFF000000.toInt() or it }
                "t" -> sb.append(p.nextText())
                "tab" -> sb.append('\t')
                "br", "cr" -> sb.append('\n')
                "blip" -> p.attr("embed")?.let { rid -> rels[rid]?.let { images += it } }
            }
        }
        if (sb.isNotEmpty()) out += Run(sb.toString(), b, i, u, s, sz, col)
    }

    private fun readTable(p: XmlPullParser, rels: Map<String, String>, styles: Map<String, String>, numFmt: Map<Int, Map<Int, String>>,
                          numMap: Map<Int, Int>, counters: HashMap<String, IntArray>): Table {
        val rows = ArrayList<List<String>>(); var row = ArrayList<String>(); var cell = StringBuilder()
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            if (ev == XmlPullParser.START_TAG) when (p.ln()) {
                "tbl" -> depth++
                "tc" -> cell = StringBuilder()
                "p" -> { val para = readPara(p, rels, styles, numFmt, numMap, counters); if (cell.isNotEmpty()) cell.append('\n'); cell.append(para.runs.joinToString("") { it.text }) }
            } else if (ev == XmlPullParser.END_TAG) when (p.ln()) {
                "tbl" -> depth--
                "tc" -> row += cell.toString()
                "tr" -> { rows += row; row = ArrayList() }
            }
        }
        return Table(rows)
    }

    /** Relationship map for image lookup by the viewer is not needed: paragraphs already carry targets. */
}

// ---------------- Old .doc (basic) ----------------
object OldDoc {
    fun text(f: File): String {
        val b = f.inputStream().use { it.readUpTo(6_000_000) }
        val sb = StringBuilder()
        // Word 97 stores body text mostly as 8-bit (cp1252) or UTF-16 runs; collect long readable runs.
        val cur = StringBuilder()
        fun flush() { if (cur.length >= 25) sb.append(cur).append('\n'); cur.setLength(0) }
        for (x in b) {
            val c = x.toInt() and 0xFF
            if (c in 32..126 || c >= 160 || c == 9) cur.append(c.toChar())
            else if (c == 13 || c == 10 || c == 7) { if (cur.isNotEmpty()) cur.append('\n') }
            else flush()
        }
        flush()
        return sb.toString().lines().filter { l -> l.isNotBlank() && l.count { it.isLetter() } * 2 > l.length }.joinToString("\n").ifBlank { "" }
    }
}

fun InputStream.readUpTo(n: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(65536)
    var left = n
    while (left > 0) { val r = read(buf, 0, minOf(buf.size, left)); if (r < 0) break; out.write(buf, 0, r); left -= r }
    return out.toByteArray()
}


/** PowerPoint (.pptx): the text of every slide in order. Pictures and layout are not kept. */
object Pptx {
    fun text(f: File): String = ZipFile(f).use { z ->
        val slides = z.entries().asSequence().map { it.name }
            .filter { Regex("""ppt/slides/slide\d+\.xml""").matches(it) }
            .sortedBy { Regex("""\d+""").find(it.substringAfterLast('/'))!!.value.toInt() }.toList()
        if (slides.isEmpty()) throw IllegalArgumentException("No slides found")
        val sb = StringBuilder()
        slides.forEachIndexed { i, n ->
            sb.append("Slide ").append(i + 1).append("\n")
            val p = parserOf(z.getInputStream(z.getEntry(n)))
            var inT = false
            while (true) {
                when (p.next()) {
                    XmlPullParser.START_TAG -> if (p.name == "t") inT = true
                    XmlPullParser.TEXT -> if (inT) sb.append(p.text)
                    XmlPullParser.END_TAG -> { if (p.name == "t") inT = false else if (p.name == "p") sb.append('\n') }
                    XmlPullParser.END_DOCUMENT -> break
                }
            }
            sb.append("\n")
        }
        sb.toString().trim()
    }
}

/** OpenDocument text / presentation / spreadsheet: paragraphs of content.xml. */
object OpenDoc {
    fun text(f: File): String = ZipFile(f).use { z ->
        val e = z.getEntry("content.xml") ?: throw IllegalArgumentException("Not an OpenDocument file")
        val p = parserOf(z.getInputStream(e))
        val sb = StringBuilder()
        var depth = 0
        while (true) {
            when (p.next()) {
                XmlPullParser.START_TAG -> when (p.name) { "p", "h" -> depth++; "tab" -> sb.append('\t'); "line-break" -> sb.append('\n'); "s" -> sb.append(' ') }
                XmlPullParser.TEXT -> if (depth > 0) sb.append(p.text)
                XmlPullParser.END_TAG -> if (p.name == "p" || p.name == "h") { depth--; sb.append('\n') } else if (p.name == "table-cell") sb.append('\t')
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        sb.toString().trim()
    }
}

/** Very small RTF reader: keeps the words, drops the formatting codes. */
object Rtf {
    fun text(rtf: String): String {
        val sb = StringBuilder()
        var i = 0
        var skip = 0 // depth of a {\*...} or font / color table group we ignore
        var depth = 0
        val ignored = ArrayDeque<Int>()
        while (i < rtf.length) {
            val c = rtf[i]
            when {
                c == '{' -> { depth++; i++
                    if (rtf.startsWith("\\*", i) || rtf.startsWith("\\fonttbl", i) || rtf.startsWith("\\colortbl", i) || rtf.startsWith("\\stylesheet", i) || rtf.startsWith("\\info", i) || rtf.startsWith("\\pict", i)) { ignored.addLast(depth); skip++ } }
                c == '}' -> { if (ignored.isNotEmpty() && ignored.last() == depth) { ignored.removeLast(); skip-- }; depth--; i++ }
                c == '\\' -> {
                    i++
                    if (i >= rtf.length) break
                    val d = rtf[i]
                    if (d == '\'' && i + 2 < rtf.length) { rtf.substring(i + 1, i + 3).toIntOrNull(16)?.let { if (skip == 0) sb.append(it.toChar()) }; i += 3 }
                    else if (d.isLetter()) {
                        var j = i; while (j < rtf.length && rtf[j].isLetter()) j++
                        val word = rtf.substring(i, j)
                        var k = j; if (k < rtf.length && (rtf[k] == '-' || rtf[k].isDigit())) { k++; while (k < rtf.length && rtf[k].isDigit()) k++ }
                        if (skip == 0) when (word) { "par", "line" -> sb.append('\n'); "tab" -> sb.append('\t'); "u" -> rtf.substring(j, k).toIntOrNull()?.let { sb.append((if (it < 0) it + 65536 else it).toChar()) } }
                        i = if (k < rtf.length && rtf[k] == ' ') k + 1 else k
                        if (word == "u" && i < rtf.length) i++ // the fallback character after \uN
                    } else { if (skip == 0 && (d == '{' || d == '}' || d == '\\')) sb.append(d); i++ }
                }
                c == '\r' || c == '\n' -> i++
                else -> { if (skip == 0) sb.append(c); i++ }
            }
        }
        return sb.toString().trim()
    }
}

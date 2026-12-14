package com.tiebatoolbox.android.desk.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

object WorkbookReport {
    private val DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private const val OA_EPOCH_OFFSET_DAYS = 25569.0

    fun save(
        templateStream: InputStream,
        records: List<ReplyRecord>,
        output: OutputStream,
        sortMode: ForumSortMode = ForumSortMode.BY_LEVEL
    ) {
        if (records.size > 1_048_571) {
            throw IOException("数据超过单个 Excel 工作表的行数上限。")
        }
        val groups = Reports.groups(records, sortMode)
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(templateStream).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entries[entry.name] = zis.readBytes()
                zis.closeEntry()
            }
        }

        val sheet1Src = entries["xl/worksheets/sheet1.xml"]
            ?: throw IOException("模板缺少 sheet1.xml。")
        val sheet2Src = entries["xl/worksheets/sheet2.xml"]
            ?: throw IOException("模板缺少 sheet2.xml。")

        val (sheet1Xml, _) = buildSheetXml(sheet1Src, isDetail = false, groups = groups, totalCount = records.size, sortMode = sortMode)
        val (sheet2Xml, sheet2Rels) = buildSheetXml(sheet2Src, isDetail = true, groups = groups, totalCount = records.size, sortMode = sortMode)

        entries["xl/worksheets/sheet1.xml"] = sheet1Xml.toByteArray(Charsets.UTF_8)
        entries["xl/worksheets/sheet2.xml"] = sheet2Xml.toByteArray(Charsets.UTF_8)
        if (sheet2Rels != null) {
            entries["xl/worksheets/_rels/sheet2.xml.rels"] = sheet2Rels.toByteArray(Charsets.UTF_8)
        } else {
            entries.remove("xl/worksheets/_rels/sheet2.xml.rels")
        }

        ZipOutputStream(output).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }

    private fun extractTemplateStyles(sheetXmlBytes: ByteArray): Pair<String, Array<Array<String>>> {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(sheetXmlBytes))
        val rows = doc.getElementsByTagNameNS("*", "row")
        var subtitleStyle = "6"
        val sampleStyles = ArrayList<Array<String>>()

        for (i in 0 until rows.length) {
            val rowEl = rows.item(i) as? org.w3c.dom.Element ?: continue
            val rNum = rowEl.getAttribute("r").toIntOrNull() ?: continue
            val cells = rowEl.getElementsByTagNameNS("*", "c")
            if (rNum == 3 && cells.length > 0) {
                val c0 = cells.item(0) as? org.w3c.dom.Element
                subtitleStyle = c0?.getAttribute("s")?.ifEmpty { "6" } ?: "6"
            } else if (rNum >= 6) {
                val styles = Array(cells.length) { idx ->
                    val cel = cells.item(idx) as? org.w3c.dom.Element
                    cel?.getAttribute("s")?.ifEmpty { "0" } ?: "0"
                }
                sampleStyles.add(styles)
            }
        }
        return subtitleStyle to sampleStyles.toTypedArray()
    }

    private fun buildSheetXml(
        templateBytes: ByteArray,
        isDetail: Boolean,
        groups: List<ForumGroup>,
        totalCount: Int,
        sortMode: ForumSortMode
    ): Pair<String, String?> {
        val raw = String(templateBytes, Charsets.UTF_8)
        val (subtitleStyle, styles) = extractTemplateStyles(templateBytes)
        val sheetDataStart = raw.indexOf("<x:sheetData>")
        val row6Start = raw.indexOf("<x:row r=\"6\"")
        val sheetDataEnd = raw.indexOf("</x:sheetData>")
        val colsStart = raw.indexOf("<x:cols>")
        val pageMarginsStart = raw.indexOf("<x:pageMargins")

        if (sheetDataStart < 0 || row6Start < 0 || sheetDataEnd < 0 || colsStart < 0) {
            throw IOException("工作簿模板结构异常。")
        }

        val colsAndHeader = raw.substring(colsStart, row6Start)
        val nGrade = groups.sumOf { it.gradedCount }
        val forumCount = groups.count { it.name.isNotEmpty() }
        val subtitleText = if (isDetail) {
            "发言明细（${sortMode.label}）   /   按列筛选可查看单个吧或缺失等级的发言"
        } else {
            "按吧汇总（${sortMode.label}）   /   $totalCount 条发言     $forumCount 个吧     $nGrade 条有等级"
        }

        val updatedHeader = colsAndHeader.replace(
            Regex("<x:c r=\"B3\"[^>]*>.*?</x:c>"),
            Regex.escapeReplacement(inlineCell("B3", subtitleStyle, subtitleText))
        )

        val rowsSb = StringBuilder()
        val linksSb = StringBuilder()
        val relsSb = StringBuilder()
        var hasLinks = false
        var rowNum = 6

        for (group in groups) {
            if (!isDetail) {
                val st = styles[(rowNum - 6) % styles.size]
                val fRange = "'发言明细'!\$B\$6:\$B\$${totalCount + 5}"
                val levelRange = "'发言明细'!\$D\$6:\$D\$${totalCount + 5}"
                rowsSb.append("<x:row r=\"").append(rowNum).append("\" ht=\"21\" customHeight=\"1\">")
                rowsSb.append(inlineCell("B$rowNum", st[0], group.name))
                rowsSb.append(formulaCell("C$rowNum", st[1], "SUMPRODUCT(--EXACT($fRange,B$rowNum))", group.replies.size))
                rowsSb.append(formulaCell("D$rowNum", st[2], "SUMPRODUCT(--EXACT($fRange,B$rowNum),--ISNUMBER($levelRange))", group.gradedCount))
                rowsSb.append(formulaCell("E$rowNum", st[3], "C$rowNum-D$rowNum", group.missingCount))
                rowsSb.append(inlineCell("F$rowNum", st[4], group.levelsText))
                rowsSb.append(dateOrTextCell("G$rowNum", st[5], group.latestTime))
                rowsSb.append("</x:row>")
                rowNum++
            } else {
                for (reply in group.replies) {
                    val st = styles[(rowNum - 6) % styles.size]
                    var lines = 0
                    for (line in reply.content.replace("\r", "").split('\n')) {
                        var units = 0.0
                        for (ch in line) units += if (ch.code > 255) 1.85 else 1.0
                        lines += max(1, ceil(units / 72.0).toInt())
                    }
                    val height = min(409, max(24, lines * 16 + 5))
                    val isLink = Reports.isPublicTiebaLink(reply.url)
                    rowsSb.append("<x:row r=\"").append(rowNum).append("\" ht=\"").append(height).append("\" customHeight=\"1\">")
                    rowsSb.append(inlineCell("B$rowNum", st[0], reply.forum))
                    rowsSb.append(dateOrTextCell("C$rowNum", st[1], reply.time))
                    val lv = reply.gradeInt
                    rowsSb.append(if (lv != null) numberCell("D$rowNum", st[2], lv.toString()) else emptyCell("D$rowNum", st[2]))
                    rowsSb.append(inlineCell("E$rowNum", st[3], reply.content))
                    rowsSb.append(inlineCell("F$rowNum", st[4], if (isLink) "查看原帖" else reply.url))
                    rowsSb.append(inlineCell("G$rowNum", st[5], reply.type))
                    rowsSb.append(inlineCell("H$rowNum", st[6], reply.author))
                    rowsSb.append(inlineCell("I$rowNum", st[7], reply.title))
                    rowsSb.append(inlineCell("J$rowNum", st[8], reply.levelSource))
                    rowsSb.append(dateOrTextCell("K$rowNum", st[9], reply.observedAt))
                    rowsSb.append(inlineCell("L$rowNum", st[10], reply.pid))
                    rowsSb.append("</x:row>")

                    if (isLink) {
                        hasLinks = true
                        val rId = "rId$rowNum"
                        linksSb.append("<x:hyperlink ref=\"F").append(rowNum).append("\" r:id=\"").append(rId).append("\" />")
                        relsSb.append("<Relationship Id=\"").append(rId)
                            .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink\" Target=\"")
                            .append(xmlEscape(reply.url))
                            .append("\" TargetMode=\"External\" />")
                    }
                    rowNum++
                }
            }
        }

        val lastRow = max(5, rowNum - 1)
        val filterCol = if (isDetail) "L" else "G"
        val tail = if (pageMarginsStart >= 0) raw.substring(pageMarginsStart) else "</x:worksheet>"

        val outXml = StringBuilder().apply {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
            append("<x:worksheet xmlns:x=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">")
            append("<x:sheetViews><x:sheetView showGridLines=\"0\" workbookViewId=\"0\">")
            append("<x:pane xSplit=\"2\" ySplit=\"5\" topLeftCell=\"C6\" activePane=\"bottomRight\" state=\"frozen\" />")
            append("</x:sheetView></x:sheetViews>")
            append("<x:sheetFormatPr defaultRowHeight=\"15\" />")
            append(updatedHeader)
            append(rowsSb)
            append("</x:sheetData>")
            append("<x:autoFilter ref=\"B5:").append(filterCol).append(lastRow).append("\" />")
            if (hasLinks) {
                append("<x:hyperlinks>").append(linksSb).append("</x:hyperlinks>")
            }
            append(tail)
        }.toString()

        val relsXml = if (hasLinks) {
            "<?xml version=\"1.0\" encoding=\"utf-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">$relsSb</Relationships>"
        } else null

        return outXml to relsXml
    }

    private fun safeXmlText(s: String): String {
        val clean = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (Character.isHighSurrogate(ch) && i + 1 < s.length && Character.isLowSurrogate(s[i + 1])) {
                clean.append(ch).append(s[i + 1])
                i += 2
                continue
            }
            val code = ch.code
            if (code == 0x9 || code == 0xA || code == 0xD || (code in 0x20..0xD7FF) || (code in 0xE000..0xFFFD)) {
                clean.append(ch)
            }
            i++
        }
        val text = if (clean.length > 32767) clean.substring(0, 32760) + "…（已截断）" else clean.toString()
        return xmlEscape(text)
    }

    private fun xmlEscape(s: String): String {
        val out = StringBuilder(s.length)
        for (ch in s) {
            when (ch) {
                '&' -> out.append("&amp;")
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                '"' -> out.append("&quot;")
                '\'' -> out.append("&apos;")
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    private fun emptyCell(addr: String, style: String): String = "<x:c r=\"$addr\" s=\"$style\" />"

    private fun numberCell(addr: String, style: String, value: String): String =
        "<x:c r=\"$addr\" s=\"$style\"><x:v>$value</x:v></x:c>"

    private fun inlineCell(addr: String, style: String, text: String): String =
        "<x:c r=\"$addr\" s=\"$style\" t=\"inlineStr\"><x:is><x:t xml:space=\"preserve\">${safeXmlText(text)}</x:t></x:is></x:c>"

    private fun formulaCell(addr: String, style: String, formula: String, cachedValue: Int): String =
        "<x:c r=\"$addr\" s=\"$style\"><x:f>${xmlEscape(formula)}</x:f><x:v>$cachedValue</x:v></x:c>"

    private fun dateOrTextCell(addr: String, style: String, text: String): String {
        if (text.isEmpty()) return emptyCell(addr, style)
        return try {
            val ldt = LocalDateTime.parse(text, DATE_FMT)
            if (ldt.year >= 1900) {
                val epochSec = ldt.toEpochSecond(ZoneOffset.UTC)
                val oaDate = epochSec / 86400.0 + OA_EPOCH_OFFSET_DAYS
                numberCell(addr, style, oaDate.toString())
            } else {
                inlineCell(addr, style, text)
            }
        } catch (_: Exception) {
            inlineCell(addr, style, text)
        }
    }
}

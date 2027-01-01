package com.hongtai.qimao.data

import android.database.Cursor
import androidx.core.database.sqlite.transaction
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml."
private const val REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
private const val SHEET = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
private const val PACKAGE = "http://schemas.openxmlformats.org/package/2006/relationships"
private val controls = Regex("[\\u0000-\\u0008\\u000b\\u000c\\u000e-\\u001f\\ufffe\\uffff]")

/** All cells, including phone numbers and content starting with '=', are literal inline strings. */
private fun ZipOutputStream.row(values: List<String>) {
    val row = buildString {
        append("<row>")
        for (value in values) {
            append("""<c t="inlineStr"><is><t xml:space="preserve">""")
            append(value.replace(controls, "").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"))
            append("</t></is></c>")
        }
        append("</row>")
    }
    write(row.toByteArray())
}

private fun ZipOutputStream.sheet(index: Int, labels: List<String>, cursor: Cursor, cells: Cursor.() -> List<String>) {
    cursor.use { c ->
        putNextEntry(ZipEntry("xl/worksheets/sheet$index.xml"))
        write("""<worksheet xmlns="$SHEET"><cols><col min="1" max="${labels.size}" width="22" customWidth="1"/></cols><sheetData>""".toByteArray())
        row(labels)
        while (c.moveToNext()) row(cells(c))
        write("</sheetData></worksheet>".toByteArray())
        closeEntry()
    }
}

private fun ZipOutputStream.part(path: String, text: String) {
    putNextEntry(ZipEntry(path))
    write(text.trimIndent().toByteArray())
    closeEntry()
}

fun Store.exportExcel(output: OutputStream) {
    ZipOutputStream(output.buffered()).use { zip ->
        zip.part("[Content_Types].xml", """
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
              <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
              <Default Extension="xml" ContentType="application/xml"/>
              <Override PartName="/xl/workbook.xml" ContentType="${MIME}sheet.main+xml"/>
              <Override PartName="/xl/worksheets/sheet1.xml" ContentType="${MIME}worksheet+xml"/>
              <Override PartName="/xl/worksheets/sheet2.xml" ContentType="${MIME}worksheet+xml"/>
            </Types>
        """)
        zip.part("_rels/.rels", """
            <Relationships xmlns="$PACKAGE">
              <Relationship Id="rId1" Type="$REL/officeDocument" Target="xl/workbook.xml"/>
            </Relationships>
        """)
        zip.part("xl/workbook.xml", """
            <workbook xmlns="$SHEET" xmlns:r="$REL"><sheets>
              <sheet name="进店记录" sheetId="1" r:id="rId1"/>
              <sheet name="跟进记录" sheetId="2" r:id="rId2"/>
            </sheets></workbook>
        """)
        zip.part("xl/_rels/workbook.xml.rels", """
            <Relationships xmlns="$PACKAGE">
              <Relationship Id="rId1" Type="$REL/worksheet" Target="worksheets/sheet1.xml"/>
              <Relationship Id="rId2" Type="$REL/worksheet" Target="worksheets/sheet2.xml"/>
            </Relationships>
        """)
        readableDatabase.transaction {
            val visits = rawQuery("""SELECT $PEOPLE,$VISITS FROM visits v JOIN people p ON p.id=v.person
                WHERE p.removed IS NULL ORDER BY v.at DESC,v.id DESC""", null)
            zip.sheet(1, listOf("姓名","电话","标签","星标","进店时间","登记时间","客户类型","意向车型","预算","备注"), visits) {
                val p = person()
                val v = visit(6)
                listOf(p.name, p.phone, p.tag, if (p.star) "是" else "否", v.at.format(stampFormat),
                    v.created.localTime().format(stampFormat), v.kind.title, v.model, v.budget, v.note)
            }
            val tasks = rawQuery("SELECT $PEOPLE,$TASKS FROM $ACTIVE_TASKS ORDER BY t.due DESC", null)
            zip.sheet(2, listOf("姓名","电话","计划时间","完成时间","结果","备注"), tasks) {
                val p = person()
                val t = task(6)
                listOf(p.name, p.phone, t.due.localTime().format(stampFormat),
                    t.done?.localTime()?.format(stampFormat).orEmpty(), t.result.ifBlank { "待跟进" }, t.note)
            }
        }
    }
}

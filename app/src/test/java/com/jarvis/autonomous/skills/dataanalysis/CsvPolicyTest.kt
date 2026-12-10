package com.jarvis.autonomous.skills.dataanalysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvPolicyTest {

    private val csv = """
        item,amount,qty
        rice,500,2
        dal,300,1
        oil,1200,1
        sugar,250,3
    """.trimIndent()

    @Test
    fun `quoted fields with commas and escaped quotes parse`() {
        assertEquals(
            listOf("a", "b,c", "d\"e"),
            CsvPolicy.splitCsvLine("a,\"b,c\",\"d\"\"e\"")
        )
    }

    @Test
    fun `simple sheet totals and averages`() {
        val s = CsvPolicy.parse(csv)!!
        assertEquals(listOf("item", "amount", "qty"), s.headers)
        assertEquals(4, s.rowCount)
        val amount = s.numericColumns.first { it.name == "amount" }
        assertEquals(2250.0, amount.sum, 0.001)
        assertEquals(562.5, amount.avg, 0.001)
        assertEquals(250.0, amount.min, 0.001)
        assertEquals(1200.0, amount.max, 0.001)
        val qty = s.numericColumns.first { it.name == "qty" }
        assertEquals(7.0, qty.sum, 0.001)
    }

    @Test
    fun `trend compares first half to second half`() {
        // amount: first half (500, 300) avg 400; second (1200, 250) avg 725 → +81%.
        val s = CsvPolicy.parse(csv)!!
        assertEquals("amount", s.trendColumn)
        assertEquals(81.25, s.trendPct!!, 0.01)
    }

    @Test
    fun `top rows are the biggest values first`() {
        val s = CsvPolicy.parse(csv)!!
        assertEquals(4, s.topRows.size)
        // Rows render as header=value pairs: "item=oil, amount=1200, qty=1".
        assertTrue(s.topRows[0].contains("item=oil"))
        assertTrue(s.topRows[0].contains("amount=1200"))
    }

    @Test
    fun `question names the lead column`() {
        val s = CsvPolicy.parse(csv, "qty kitni hai")!!
        assertEquals("qty", s.trendColumn)
    }

    @Test
    fun `non-sheet text returns null`() {
        assertNull(CsvPolicy.parse("sirf ek line"))
        assertNull(CsvPolicy.parse("a,b\n"))
        assertNull(CsvPolicy.parse("name,city\nraj,patna\namit,delhi\n"))
        assertNull(CsvPolicy.parse(""))
    }

    @Test
    fun `numbers parse with commas, rupee sign and brackets`() {
        assertEquals(1234.5, CsvPolicy.parseNumber("1,234.50")!!, 0.001)
        assertEquals(500.0, CsvPolicy.parseNumber("₹500")!!, 0.001)
        assertEquals(-120.0, CsvPolicy.parseNumber("(120)")!!, 0.001)
        assertNull(CsvPolicy.parseNumber("abc"))
        assertNull(CsvPolicy.parseNumber(""))
    }

    @Test
    fun `filename is found in free text`() {
        assertEquals("sales.csv", CsvPolicy.fileNameFromText("sales.csv analyse karo"))
        assertEquals("data.tsv", CsvPolicy.fileNameFromText("meri data.tsv ka total batao"))
        assertNull(CsvPolicy.fileNameFromText("kuch nahi"))
    }

    @Test
    fun `format uses indian grouping`() {
        assertEquals("12,34,567", CsvPolicy.formatNum(1234567.0))
        assertEquals("1,234.50", CsvPolicy.formatNum(1234.5))
        assertEquals("500", CsvPolicy.formatNum(500.0))
    }

    @Test
    fun `summary names rows columns and trend`() {
        val s = CsvPolicy.parse(csv)!!
        val line = CsvPolicy.formatSummary(s, "sales.csv")
        assertTrue(line.contains("sales.csv"))
        assertTrue(line.contains("4 rows"))
        assertTrue(line.contains("amount"))
        assertTrue(line.contains("₹") || line.contains("2,250"))
        assertTrue(line.contains("Trend"))
    }
}

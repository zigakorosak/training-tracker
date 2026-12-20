package training.syntax

import kotlin.test.*

class BodyTest {
    private val d = Day(2026, 12, 13)

    @Test fun addSeveralValues() {
        assertEquals("1213 80.5 88\n", addBodyEntry(null, d, mapOf("bw" to 80.5, "waist" to 88.0)))
        // waist only: bw left as -, nothing after waist
        assertEquals("# bw waist arm\n1208 80 88 36\n1213 - 87.5\n", addBodyEntry("# bw waist arm\n1208 80 88 36", d, mapOf("waist" to 87.5)))
        // a new column: a new header keeps the old ones in order
        assertEquals("# bw waist\n1208 80 88\n# bw waist arm\n1213 81 - 36.5\n", addBodyEntry("# bw waist\n1208 80 88", d, mapOf("arm" to 36.5, "bw" to 81.0)))
        assertEquals("1213 - - 101\n".let { "# bw waist chest\n$it" }, addBodyEntry(null, d, mapOf("Chest" to 101.0)))
    }

    @Test fun sameDayKeepsOtherValues() {
        val text = addBodyEntry(addBodyEntry(null, d, mapOf("bw" to 80.0)), d, mapOf("waist" to 88.0))
        val ws = Workspace.load(mapOf("body/bw-2026.md" to text))
        val s = bodySeries(ws).associateBy { it.name }
        assertEquals(listOf(d to 80.0), s.getValue("bw").points)
        assertEquals(listOf(d to 88.0), s.getValue("waist").points)
    }

    @Test fun seriesOrderAndUnits() {
        val ws = Workspace.load(mapOf("body/bw-2026.md" to "# grip arm bw\n1201 50 36 80\n1203 52 - 79.5\n1203 53\n"))
        val s = bodySeries(ws)
        assertEquals(listOf("bw", "arm", "grip"), s.map { it.name })
        assertEquals(listOf("kg", "cm", ""), s.map { it.unit })
        // two lines on one day: the last value wins
        assertEquals(listOf(Day(2026, 12, 1) to 50.0, Day(2026, 12, 3) to 53.0), s[2].points)
        assertEquals("Bodyweight", s[0].label)
    }

    @Test fun keepsDecimalsUsedBefore() {
        val d = Day(2026, 12, 13)
        val old = "# bw waist\n1208 79.5 88\n1210 80.25 87.5"
        assertEquals("$old\n1213 80.00 88.0\n", addBodyEntry(old, d, mapOf("bw" to 80.0, "waist" to 88.0)))
        assertEquals("$old\n1213 80.50\n", addBodyEntry(old, d, mapOf("bw" to 80.5)))
        val jan = Day(2027, 1, 1)
        assertEquals("0101 80.00\n", addBodyEntry(null, jan, mapOf("bw" to 80.0), previous = old))
        assertEquals("0101 80\n", addBodyEntry(null, jan, mapOf("bw" to 80.0)))
    }
}

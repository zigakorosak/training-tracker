package training.syntax

import training.common.*

import kotlin.test.*

class CombinedTest {
    private val programs = mapOf(
        "programs/t.md" to "---\nprogram: T\nmaxes:\n  - Snatch @100 sn\n---\n## Base\n### A\nSquat @ 3x5\n### B\nPress @ 3x5\n",
        "programs/u.md" to "---\nprogram: U\n---\n## Base\n### A\nDeadlift @ 3x5\n",
    )
    private val logs = mapOf(
        "logs/1.md" to "# 2026-01-01 A\nSquat @ 3x5 [@100 5]\n\n# 2026-01-03 B\nPress @ 3x5 [@50 5]\n",
        "logs/2.md" to "---\nnocount: true\n---\n# 2026-01-04 A\nSquat @110\n",
        "logs/3.md" to "# 2026-01-05 A\nDeadlift @ 3x5 [@140 5]\n// a comment\n\n!max Snatch @105\n",
        "logs/4.md" to "# 2026-03-01 A\nDeadlift @ 3x5 [@150 5]\n",
        "logs/5.md" to "# 2026-03-02 legacy\nCurl 3x10 [@20 10]\n",
    )
    private val files = programs + logs
    private val ws = Workspace.load(files)

    @Test fun sessionsMatchProgramsByNameAndExercises() {
        assertEquals("T", programOf(ws, ws.sessions[0])?.name)
        assertEquals("U", programOf(ws, ws.sessions.single { it.date == Day.parse("2026-01-05") })?.name)
        assertNull(programOf(ws, ws.sessions.last()))
    }

    @Test fun runsSplitOnProgramAndLongGaps() {
        val runs = programRuns(ws).map { "${it.label} ${it.from} ${it.to} ${it.sessions}" }
        assertEquals(listOf(
            "T 2026-01-01 2026-01-03 2",
            "U 2026-01-05 2026-01-05 1",
            "U 2026-03-01 2026-03-01 1",
            "legacy 2026-03-02 2026-03-02 1",
        ), runs)
    }

    @Test fun combinedLogCopiesBlocksWithStateOnTop() {
        val text = combinedLog(ws, files, Day.parse("2026-01-01")!!, Day.parse("2026-01-05")!!, Day.parse("2026-12-13")!!)
        assertTrue(text.startsWith("// generated on 2026-12-13"), text)
        assertContains(text, "- Sessions: 3 (T, U)")
        // T's own max wins over the logged one, as in the resolver
        assertContains(text, "  - Snatch @100")
        assertContains(text, "  - Squat @110 (2026-01-04)")
        assertContains(text, "# 2026-01-04 A nocount\nSquat @110\n")
        assertContains(text, "# 2026-01-05 A\nDeadlift @ 3x5 [@140 5]\n// a comment\n\n!max Snatch @105\n")
        assertFalse("2026-03-01" in text)
        // the session part parses back to the same sessions
        val back = parseLog(text.substringAfter("\n---\n"), "logs/c.md")
        assertEquals(emptyList(), back.diagnostics)
        assertEquals(4, back.value.size)
    }
}

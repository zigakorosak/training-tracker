package training.syntax

import training.common.*

import kotlin.test.*

class StateTest {
    @Test fun maxesForProgram() {
        val ws = Workspace.load(mapOf(
            "programs/p.md" to "---\nmaxes:\n  - Snatch @100 sn\n---\n## Base\n### A\nSnatch @70% 3x2\nBack squat @80% 3x5\nClean @70%/75% 3x2\nPress @ 3x5\n",
            "logs/l.md" to "# 2026-01-01\n!max Snatch @110\n!max Back squat @150 tm85%\n!max Deadlift @200\n",
        ))
        val d = Day.parse("2026-01-02")!!
        assertEquals(listOf(
            MaxInfo("Snatch", 100.0, null, true),
            MaxInfo("Back squat", 150.0, 85.0, false),
            MaxInfo("Clean", null, null, false),
            MaxInfo("Deadlift", 200.0, null, false),
        ), maxesFor(ws, ws.programs.single(), d))
    }

    @Test fun bodyweightGoesInTheBwColumn() {
        val d = Day.parse("2026-12-13")!!
        assertEquals("1213 80.5\n", addBodyweight(null, d, 80.5))
        assertEquals("# bw waist\n1208 80.4 88\n1213 80\n", addBodyweight("# bw waist\n1208 80.4 88\n\n", d, 80.0))
        assertEquals("# waist bw\n1208 88 80\n1213 - 81\n", addBodyweight("# waist bw\n1208 88 80", d, 81.0))
        assertEquals("# waist\n1208 88\n# waist bw\n1213 - 81\n", addBodyweight("# waist\n1208 88", d, 81.0))
        val parsed = parseBodyLog(addBodyweight("# waist bw\n1208 88 80", d, 81.0), "body/bw-2026.md", 2026)
        assertEquals(81.0, parsed.value.last().values["bw"])
    }
}

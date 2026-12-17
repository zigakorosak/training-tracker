package training.syntax

import training.common.*

import kotlin.test.*

/** A log created and not filled in is a plan: no history, no volume, does not move the program on. */
class PlanTest {
    private val program = "---\nprogram: T\njump: 2.5\n---\n## Base\n### A\nSquat @ 3x5 #quads\n### B\nPress @ 3x5\n"
    private fun ws(logs: String) = Workspace.load(mapOf("programs/t.md" to program, "logs/l.md" to logs))
    private val done = "# 2026-01-01 A\nSquat @ 3x5 [@100 5,5,5]\n"

    @Test fun untouchedTemplateIsAPlan() {
        val w = ws(done + "# 2026-01-03 B\nPress @ 3x5 [@50]\n")
        val r = Resolver(w, w.programs.single())
        assertEquals("B", r.nextPosition(Day.parse("2026-01-04")!!).first.session)
        assertEquals(emptyList(), history(w, "press"))
        assertEquals(listOf("Squat"), loggedExercises(w).map { it.first })
    }

    @Test fun skippedLineIsNotHistoryButTheSessionCounts() {
        val w = ws(done + "# 2026-01-03 B\nPress @ 3x5 [@50 5,5,5]\n# 2026-01-05 A\nSquat @ 3x5 [@102.5 -,-,-]\n")
        val r = Resolver(w, w.programs.single())
        assertEquals(1, history(w, "squat").size)
        // the A session with only skipped sets is a plan too, so A is still next, from 100 again
        val n = r.next(Day.parse("2026-01-06")!!)
        assertEquals("A", n.position.session)
        assertEquals(listOf(102.5), (n.lines.single().load as ResolvedLoad.Value).kg)
    }

    @Test fun partlyDoneLineCounts() {
        val w = ws(done + "# 2026-01-03 A\nSquat @ 3x5 [@102.5 5,5,-]\n")
        assertEquals(2, history(w, "squat").size)
        assertEquals(2, setsDone(w.sessions.last().exercises.single()))
        assertEquals(listOf(102.5), (Resolver(w, w.programs.single()).next(Day.parse("2026-01-06")!!, Position(1, 1, "A")).lines.single().load as ResolvedLoad.Value).kg)
    }
}

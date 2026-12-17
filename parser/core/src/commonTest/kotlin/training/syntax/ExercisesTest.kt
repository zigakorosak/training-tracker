package training.syntax

import kotlin.test.*

class ExercisesTest {
    private val program = """
        ---
        program: T
        jump: 2.5
        ---
        ## Base
        ### A
        A. Squat @ 3x5 #quads
        ### B
        A. Bench press @ 3x5 #chest
    """.trimIndent()

    private val logs = """
        # 2026-01-05 A
        !alias Squat = sq
        A. Squat @100 3x5 [@100 5,5,5]

        # 2026-01-07 B
        A. Bench press @80 3x5 [@80 5,5,4]

        # 2026-01-08
        Curl @20 2x10 #biceps [@20 10,10]
    """.trimIndent()

    @Test
    fun oneNotePerExerciseWithNextLoadAndHistory() {
        val ws = Workspace.load(mapOf("programs/t.md" to program, "logs/l.md" to logs))
        val notes = exerciseNotes(ws, Day(2026, 1, 10))
        assertEquals(setOf("exercises/Bench press.md", "exercises/Curl.md", "exercises/Squat.md"), notes.keys)

        val squat = notes["exercises/Squat.md"]!!
        assertTrue(isExerciseNote(squat))
        assertTrue("next: \"@102.5 3x5\"" in squat, squat) // all reps hit: up one jump
        assertTrue("jump: 2.5" in squat, squat)
        assertTrue("aliases: [sq]" in squat, squat)
        assertTrue("tags: [quads]" in squat, squat)
        assertTrue("| 2026-01-05 | A | [@100 5,5,5] | 100 x 5 |" in squat, squat)

        val bench = notes["exercises/Bench press.md"]!!
        assertTrue("next: \"@80 3x5\"" in bench, bench) // a missed rep: same weight

        val curl = notes["exercises/Curl.md"]!!
        assertTrue("Not in the current program (T)" in curl, curl)
        assertTrue("tags: [biceps]" in curl, curl)
        assertFalse(isExerciseNote("# Curl\nmy own note"))
    }

    @Test
    fun fileNamesDropCharactersObsidianRefuses() {
        assertEquals("Clean - jerk.md", exerciseFileName("Clean / jerk"))
        assertEquals("Clean + jerk.md", exerciseFileName("Clean + jerk"))
    }
}

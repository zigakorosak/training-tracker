package training.syntax

import training.common.*

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ResetAllTest {
    private val log = """
        # 2026-01-01
        !max Back Squat @140 tm85%
        !jump Back Squat j5
        !tm 80%
        !rest 3min
        !alias Back Squat = sq
        !tags Back Squat #quads

        # 2026-02-01
        !all

    """.trimIndent()

    @Test fun allClearsEveryLoggedSetting() {
        val ws = Workspace.load(mapOf("logs/l.md" to log))
        assertEquals(emptyList(), ws.diagnostics)
        val before = LoggedSettings(ws, Day.parse("2026-01-15")!!)
        assertEquals(140.0 to 85.0, before.maxes["back squat"])
        assertEquals(5.0, before.jumps["back squat"])
        val after = LoggedSettings(ws, Day.parse("2026-02-02")!!)
        assertTrue(after.maxes.isEmpty() && after.jumps.isEmpty() && after.liftTm.isEmpty())
        assertNull(after.tm); assertNull(after.rest)
        assertEquals("sq", ws.canonical("sq"))
    }

    @Test fun programAliasesStay() {
        val prog = "---\nprogram: P\nmaxes:\n  - Back Squat @140 sq\n---\n## A\n### A\nBack Squat @70%sq 3x5\n"
        val ws = Workspace.load(mapOf("programs/p.md" to prog, "logs/l.md" to log))
        assertEquals("Back Squat", ws.canonical("sq"))
    }

    @Test fun allTakesNoArguments() {
        val ws = Workspace.load(mapOf("logs/l.md" to "# 2026-01-01\n!all maxes\n"))
        assertEquals(Severity.WARNING, ws.diagnostics.single().severity)
    }
}

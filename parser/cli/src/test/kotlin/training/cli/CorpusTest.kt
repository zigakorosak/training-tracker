package training.cli

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import training.common.Severity

/** Every file in examples/ (logs/, programs/, body/) must parse without errors. */
class CorpusTest {
    @Test fun corpusParsesCleanly() {
        val root = File(System.getProperty("corpus"))
        val ws = loadDir(root)
        val errors = ws.diagnostics.filter { it.severity == Severity.ERROR }
        assertEquals(emptyList(), errors.map { it.toString() })
        assertTrue(ws.sessions.size >= 7, "sessions: ${ws.sessions.size}")
        assertTrue(ws.body.size >= 14)
        assertTrue(ws.programs.isNotEmpty())
    }
}

package training.syntax

import kotlin.test.*

class LadderTest {
    private fun line(s: String): Pair<ExerciseLine?, List<Diagnostic>> {
        val r = Reporter("t")
        return parseExerciseLine(s, 1, r) to r.diagnostics
    }

    private fun ok(s: String): ExerciseLine {
        val (ex, d) = line(s)
        assertEquals(emptyList(), d, s)
        return ex!!
    }

    private fun ladder(s: String) = ok(s).sets!!.targets.single() as Target.Ladder

    @Test fun downLadder() {
        val ex = ok("Pushup @bw 1x10..1 #chest")
        assertEquals("Pushup", ex.name)
        assertEquals(1, ex.sets!!.count)
        assertEquals((10 downTo 1).toList(), (ex.sets!!.targets.single() as Target.Ladder).rungs)
    }

    @Test fun upStepAndPyramid() {
        assertEquals(listOf(1, 2, 3, 4, 5), ladder("Pullup @bw 1x1..5").rungs)
        assertEquals(listOf(20, 18, 16, 14, 12, 10), ladder("Squat @60 1x20..10:2").rungs)
        assertEquals(listOf(1, 2, 3, 2, 1), ladder("Dip @bw 2x1..3..1").rungs)
        assertEquals(2, ok("Dip @bw 2x1..3..1").sets!!.count)
    }

    @Test fun inheritedCountInGroup() {
        val sets = ok("B. Row @40 x10..1").sets!!
        assertTrue(sets.inherited)
        assertEquals(10, (sets.targets.single() as Target.Ladder).rungs.size)
    }

    @Test fun noRestByDefault() {
        val t = ladder("Pushup @bw 1x5..1")
        assertEquals(listOf(0L, 0L, 0L, 0L, 0L), (0..4).map { t.restAfter(it) })
    }

    @Test fun fixedRest() {
        val t = ladder("Pushup @bw 1x5..1(r20s)")
        assertEquals(listOf(20L, 20L, 20L, 20L, 0L), (0..4).map { t.restAfter(it) })
    }

    @Test fun shorteningRestRoundsToTheSecond() {
        // 10..1: 9 gaps from 30 s to 5 s
        val t = ladder("Pushup @bw 1x10..1(r30..5s)")
        val rests = (0..9).map { t.restAfter(it) }
        assertEquals(30L, rests.first())
        assertEquals(5L, rests[8])
        assertEquals(0L, rests.last())
        assertEquals(listOf(30L, 27L, 24L, 21L), rests.take(4))
        assertTrue(rests.dropLast(1).zipWithNext().all { (a, b) -> b <= a })
        assertEquals(Duration(60.0), ladder("Squat @60 1x5..1(r1min..30s)").restFrom)
        assertEquals(Duration(30.0), ladder("Squat @60 1x5..1(r1min..30s)").restTo)
    }

    @Test fun lineRestStaysBetweenLadders() {
        val ex = ok("Pushup @bw 2x10..1(r15s) r3min")
        assertEquals(180.0, ex.settings.rest?.seconds)
        assertEquals(15L, (ex.sets!!.targets.single() as Target.Ladder).restAfter(0))
    }

    @Test fun badLadders() {
        assertTrue(line("Squat @60 1x20..1:2").second.isNotEmpty(), "does not land on 1")
        assertTrue(line("Squat @60 1x5..5").second.isNotEmpty())
        assertTrue(line("Squat @60 1x5..0").second.isNotEmpty())
        assertTrue(line("Squat @60 1x5..1(t30)").second.isNotEmpty())
        assertTrue(line("Squat @60 2x5..1,5").second.isNotEmpty(), "ladders and plain sets mixed")
    }

    @Test fun stagesStillUseDash() {
        assertEquals(Target.Stages(8, 12), ok("Curl @ 3x8-12").sets!!.targets.single())
    }

    @Test fun loggedLadders() {
        val ex = ok("Pushup @bw 2x10..1 [@bw 10..1,10..4]")
        assertEquals(
            listOf(SetResult.Parts((10 downTo 1).toList()), SetResult.Parts((10 downTo 4).toList())),
            ex.result!!.sets,
        )
        assertEquals(SetResult.Parts(listOf(10, 9, 7)), ok("Pushup @bw 1x10..1 [@bw 10+9+7]").result!!.sets.single())
        assertTrue(line("Pushup @bw 1x10..1 [@bw 10..10]").second.isNotEmpty())
    }

    @Test fun textRoundTrip() {
        assertEquals("10..1", ladderText((10 downTo 1).toList()))
        assertEquals("1..5..1", ladderText(listOf(1, 2, 3, 4, 5, 4, 3, 2, 1)))
        assertEquals("20..10:2", ladderText(listOf(20, 18, 16, 14, 12, 10)))
        assertEquals("10+9+7", ladderText(listOf(10, 9, 7)))
        assertEquals("10+9", ladderText(listOf(10, 9)))
        assertEquals("3..1", describeTarget(Target.Ladder(listOf(3, 2, 1))))
    }

    @Test fun obsidianFormTakesLadders() {
        val f = logForm("# 2026-01-07 A\nPushup @bw 2x10..1 [@bw]", "l.md").single().lines.single()
        assertEquals(listOf("10..1", "10..1"), f.quick)
        assertEquals("Pushup @bw 2x10..1 [@bw 10..1,10..5]", fillLine("Pushup @bw 2x10..1 [@bw]", "bw", listOf("10..1", "10..5")))
    }

    @Test fun hitNeedsEveryRung() {
        assertTrue(fullHit(ok("Pushup @bw 1x10..1 [@bw 10..1]")))
        assertFalse(fullHit(ok("Pushup @bw 1x10..1 [@bw 10..2]")))
        assertFalse(fullHit(ok("Pushup @bw 2x10..1 [@bw 10..1,10..5]")))
        assertTrue(fullHit(ok("Pushup @bw 2x10..1 [@bw 10..1]")), "one value = every ladder")
    }

    @Test fun ladderCountsThreeSets() {
        assertEquals(3, setsDone(ok("Pushup @bw 1x10..1 [@bw 10..1]")))
        assertEquals(6, setsDone(ok("Pushup @bw 2x10..1 [@bw 10..1,10..6]")))
        assertEquals(3, setsDone(ok("Pushup @bw 2x10..1 [@bw 10..1,-]")))
    }

    @Test fun progressesWhenDoneAndHoldsWithPhold() {
        val program = """
            ---
            program: T
            jump: 2.5
            ---
            ## Base
            ### A
            A. Squat @ 1x10..1
            B. Lunge @ 1x5..1 phold
        """.trimIndent()
        fun next(logs: String): NextSession {
            val w = Workspace.load(mapOf("programs/t.md" to program, "logs/l.md" to logs))
            assertEquals(emptyList(), w.diagnostics)
            return Resolver(w, w.programs.single()).next(Day.parse("2026-02-01")!!)
        }
        val done = next("# 2026-01-07 A\nA. Squat @ 1x10..1 [@60 10..1]\nB. Lunge @ 1x5..1 phold [@20 5..1]")
        assertEquals(62.5, (done.lines[0].load as ResolvedLoad.Value).kg.single())
        assertEquals(20.0, (done.lines[1].load as ResolvedLoad.Value).kg.single())
        val short = next("# 2026-01-07 A\nA. Squat @ 1x10..1 [@60 10..3]")
        assertEquals(60.0, (short.lines[0].load as ResolvedLoad.Value).kg.single())
    }
}

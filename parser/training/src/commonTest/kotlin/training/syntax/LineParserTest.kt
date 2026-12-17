package training.syntax

import training.common.*

import kotlin.test.*

class LineParserTest {
    private fun line(s: String): Pair<ExerciseLine?, List<Diagnostic>> {
        val r = Reporter("t")
        return parseExerciseLine(s, 1, r) to r.diagnostics
    }

    private fun ok(s: String): ExerciseLine {
        val (ex, d) = line(s)
        assertEquals(emptyList(), d, s)
        return ex!!
    }

    @Test fun basicLine() {
        val ex = ok("A. Back Squat @100 3x5 r3min t30X1 j2.5 #quads // comment")
        assertEquals('A', ex.group)
        assertEquals("Back Squat", ex.name)
        assertEquals(Load.Fixed(listOf(100.0)), ex.load)
        assertEquals(SetSpec(3, false, false, listOf(Target.Reps(5))), ex.sets)
        assertEquals(180.0, ex.settings.rest?.seconds)
        assertEquals("30X1", ex.settings.tempo)
        assertEquals(2.5, ex.settings.jump)
        assertEquals(listOf("quads"), ex.tags)
        assertEquals("comment", ex.comment)
    }

    @Test fun inheritedCountWithMyoOrRpe() {
        assertEquals(SetSpec(null, false, true, listOf(Target.Myo(12, null))), ok("D. Pushup @ xmyo12 #chest").sets)
        assertEquals(SetSpec(null, false, true, listOf(Target.RpeTarget(8.0))), ok("D. Pushup @ xrpe8").sets)
    }

    @Test fun count() {
        val e = ok("Squat @100 3x5 count #quads")
        assertEquals("Squat", e.name)
        assertTrue(e.settings.count)
    }

    @Test fun noAsk() {
        val e = ok("Neck curl @10 2x20 noask #neck")
        assertEquals("Neck curl", e.name)
        assertTrue(e.settings.noAsk)
        assertEquals(listOf("neck"), e.tags)
    }

    @Test fun myoNeedsTarget() {
        assertEquals(Target.Myo(10, Duration(20.0)), ok("Leg curl @ 2xmyo10(r20s)").sets!!.targets[0])
        assertTrue(line("Leg curl @ 1xmyo").second.isNotEmpty())
    }

    @Test fun stages() {
        assertEquals(Target.Stages(2, 3), ok("Snatch @60 3x2-3").sets!!.targets[0])
        assertTrue(line("Snatch @60 3x3-2").second.isNotEmpty())
    }

    @Test fun setCountMustMatch() {
        assertTrue(line("Curl @20 3x10,8").second.isNotEmpty())
        assertEquals(3, ok("Curl @20 3x10,8,6").sets!!.targets.size)
    }

    @Test fun loads() {
        assertEquals(Load.Bodyweight(null, 20.0), ok("Dip @bw+20 3x8").load)
        assertEquals(Load.Bodyweight(65.0, 0.0), ok("Push-up @bw65% x10").load)
        assertEquals(Load.Percent(110.0, "sn"), ok("Snatch pull @110%sn 3x3").load)
        assertTrue(line("Dip @bw20 3x8").second.isNotEmpty())
        assertEquals(Load.Wave(listOf("70%", "+5%", "+5%", "60%")), ok("A. Snatch @70%/+5%*2/60% 5x3").load)
    }

    @Test fun alternativesInherit() {
        val ex = ok("C. Leg press (Hack squat | Split Squat 3x8) @ 1xmyo10 #quads")
        assertEquals("Leg press", ex.name)
        assertEquals(listOf("Hack squat", "Split Squat"), ex.alternatives.map { it.name })
        assertEquals(listOf("quads"), ex.alternatives[0].tags)
        assertEquals(ex.sets, ex.alternatives[0].sets)
        assertEquals(Target.Reps(8), ex.alternatives[1].sets!!.targets[0])
    }

    @Test fun result() {
        val ex = ok("Leg extension @50 1xmyo10 [@50 10+5+3+2 #pain/knee // cramp]")
        val r = ex.result!!
        assertEquals(listOf<Load>(Load.Fixed(listOf(50.0))), r.loads)
        assertEquals(listOf<SetResult>(SetResult.Parts(listOf(10, 5, 3, 2))), r.sets)
        assertEquals(listOf("pain/knee"), r.tags)
        assertEquals("cramp", r.note)
        assertEquals(3, setsDone(ex))
    }

    @Test fun substituteAndMarks() {
        assertEquals("Leg Press", ok("D. Back Squat @ 3x10 [Leg Press @140 10,10,9]").result!!.substitute)
        assertEquals(SetResult.MakeMiss("x"), ok("Snatch @60 3x1 [@60 o,o,x]").result!!.sets[2])
        assertEquals(SetResult.MakeMiss("oox"), ok("Snatch + OHS @60 2x1+2 [@60 ooo,oox]").result!!.sets[1])
    }

    @Test fun legacyOneValueMeansAllSets() {
        assertEquals(3, setsDone(ok("Bs @110 3x6 [@110 6]")))
        assertEquals(2, setsDone(ok("Curl @15 3x10 [@15 10,9]")))
        assertEquals(1, setsDone(ok("Curl @15 3x10 [@15 10,-,-]")))
        assertFalse(fullHit(ok("Curl @15 3x10 [@15 10,-,10]")))
    }

    @Test fun nameStopsAtTokens() {
        assertEquals("45deg hyper back extension", ok("45deg hyper back extension @ 3x12").name)
        assertEquals("Clean + jerk", ok("Clean + jerk @70 4x2+1").name)
        assertEquals("Curl", ok("Curl x8").name)
        assertEquals("Box jump", ok("Box jump 3x5").name)
        assertEquals(2.5, ok("Curl jump 2.5 3x10").settings.jump)
    }
}

class FileParserTest {
    @Test fun logHeaderAndInheritance() {
        val p = parseLog(
            """
            # 2026-12-11 Full r120s pdouble #fasted
            !max Back Squat 140
            A. Curl @20 3x10
            A. Curl @14 x8 [@14 8]
            """.trimIndent(), "t"
        )
        assertEquals(emptyList(), p.diagnostics)
        val s = p.value.single()
        assertEquals(Day(2026, 12, 11), s.date)
        assertEquals("Full", s.name)
        assertEquals(120.0, s.settings.rest?.seconds)
        assertEquals("double", s.settings.progression)
        assertEquals(listOf("fasted"), s.tags)
        assertEquals(3, s.exercises[1].sets!!.count)
        assertEquals(3, setsDone(s.exercises[1]))
    }

    @Test fun groupMayNotReturn() {
        val p = parseLog("# 2026-12-11 A\nA. X @1 3x1\nB. Y @1 3x1\nA. Z @1 3x1", "t")
        assertEquals(1, p.diagnostics.size)
    }

    @Test fun bodyLog() {
        val p = parseBodyLog("# bw waist arm\n1208 80.4 84 36.5\n1215 80.0 - 36", "bw-2026.md", 2026)
        assertEquals(emptyList(), p.diagnostics)
        assertEquals(mapOf("bw" to 80.0, "arm" to 36.0), p.value[1].values)
    }

    @Test fun weekStartsMonday() {
        assertEquals(Day(2026, 12, 7), Day(2026, 12, 11).weekStart())
        assertEquals(Day(2026, 12, 7), Day(2026, 12, 7).weekStart())
        assertEquals(Day(2026, 12, 7), Day(2026, 12, 13).weekStart())
    }
}

class TagsTest {
    @Test fun tagsSettingAndNone() {
        val ws = Workspace.load(
            mapOf(
                "logs/a.md" to """
                    # 2026-01-05
                    !alias Pullup = pull-up
                    !tags Pullup #back #biceps
                    !tags Snatch #none
                    # 2026-01-06 Full
                    Pull-up @bw+10 3x8 [@bw+10 8]
                    Snatch @60 3x2 [@60 2]
                    Curl @15 2x10 [@15 10]
                """.trimIndent()
            )
        )
        assertEquals(emptyList(), ws.diagnostics)
        val w = weeklyVolume(ws).single()
        assertEquals(mapOf("back" to 3, "biceps" to 3), w.sets)
        assertEquals(mapOf("Curl" to 2), w.untagged)
    }

    @Test fun maxReps() {
        val r = Reporter("t")
        val all = parseSets("3x?", 1, r)!!
        assertEquals(3, all.count)
        assertEquals(listOf<Target>(Target.Max), all.targets)
        assertEquals(listOf(Target.Reps(5), Target.Reps(5), Target.Max), parseSets("3x5,5,?", 1, r)!!.targets)
        assertTrue(r.diagnostics.isEmpty())
        val open = parseSets("?x5", 1, r)!!
        assertTrue(open.open, "?x stays an open number of sets")
        assertEquals(listOf<Target>(Target.Reps(5)), open.targets)
    }

    @Test fun maxRepsProgression() {
        fun hit(line: String) = fullHit(parseExerciseLine(line, 1, Reporter("t"))!!)
        assertTrue(hit("A. Squat @100 3x5,5,? [@100 5,5,9]"), "a done ? set counts")
        assertFalse(hit("A. Squat @100 3x5,5,? [@100 5,4,9]"))
        assertFalse(hit("A. Pull-up @bw 3x? [@bw 12,10,9]"), "only ? sets: no automatic step up")
    }
}

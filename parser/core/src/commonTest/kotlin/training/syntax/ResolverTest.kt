package training.syntax

import kotlin.test.*

class ResolverTest {
    private val program = """
        ---
        program: T
        rest: 90s
        rotation: [A, B]
        jump: 2.5
        maxes:
          - Snatch @100 tm100%
        progressions:
          - saw steps +1 +1 -2
        ---
        ## Base
        ### A
        A. Squat @ 3x5-7 r3min #quads
        B. Curl @ 2x10 #biceps
        C. Leg curl @ 1xmyo10 #hamstrings
        ### B
        A. Press @ 3x5 psaw
        B. Row @ 3x8 phold
        C. Dip @bw+10 3x8
    """.trimIndent()

    private fun ws(logs: String) = Workspace.load(mapOf("programs/t.md" to program, "logs/l.md" to logs, "body/bw-2026.md" to "0101 80"))

    private fun next(logs: String, date: String = "2026-02-01"): NextSession {
        val w = ws(logs)
        assertEquals(emptyList(), w.diagnostics)
        return Resolver(w, w.programs.single()).next(Day.parse(date)!!)
    }

    private fun NextSession.line(name: String) = lines.single { it.name == name }
    private fun ResolvedLoad?.kg() = (this as ResolvedLoad.Value).kg.single()

    @Test fun ignoreFolderIsSkipped() {
        val ws = Workspace.load(mapOf(
            "programs/ignore/old.md" to "---\nprogram: Old\n---\n### A\nA. Squat @ ???\n",
            "programs/Ignore/sub/older.md" to "### A\nA. Squat @100 3x5\n",
            "programs/now.md" to "---\nprogram: Now\n---\n### A\nA. Squat @100 3x5\n",
            "logs/ignore/2026-01-01.md" to "# 2026-01-01 A\nA. Squat @100 3x5 [5]\n",
            "logs/ignored-name.md" to "# 2026-01-02 A\nA. Squat @100 3x5 [5]\n",
        ))
        assertEquals(listOf("Now"), ws.programs.map { it.name })
        assertEquals(listOf(Day(2026, 1, 2)), ws.sessions.map { it.date }, "only a folder named ignore counts, not a file name")
        assertTrue(ws.diagnostics.isEmpty())
    }

    @Test fun ignoredProgramIsSkipped() {
        val ws = Workspace.load(mapOf(
            "programs/draft.md" to "---\nprogram: Draft\nignore: true\n---\n### A\nA. Squat @ bad syntax ???\n",
            "programs/kept.md" to "---\nprogram: Kept\nignore: false\n---\n### A\nA. Squat @100 3x5\n",
        ))
        assertEquals(listOf("Kept"), ws.programs.map { it.name })
        assertTrue(ws.diagnostics.none { it.file == "programs/draft.md" }, "an ignored file reports nothing")
        assertTrue(isIgnored("---\nIgnore: yes\n---\n"))
        assertFalse(isIgnored("ignore: true\n"), "only the preamble counts")
    }

    @Test fun startsAtBeginningWithoutLogs() {
        val n = next("# 2026-01-01\n!alias Squat = sq")
        assertEquals(Position(1, 1, "A"), n.position)
        assertTrue(n.line("Squat").load is ResolvedLoad.Choose)
        assertEquals(5, n.line("Squat").stage)
    }

    @Test fun rotationAndDoubleProgression() {
        val n = next(
            """
            # 2026-01-05 B
            A. Press @ 3x5 psaw [@50 5]
            # 2026-01-07 A
            A. Squat @ 3x5-7 r3min [@100 5,5,5]
            B. Curl @ 2x10 [@15 10,10]
            C. Leg curl @ 1xmyo10 [@40 9+4+2+1]
            """.trimIndent()
        )
        assertEquals("B", n.position.session)
        val n2 = next(
            """
            # 2026-01-07 A
            B. Curl @ 2x10 [@15 10,10]
            C. Leg curl @ 1xmyo10 [@40 9+4+2+1]
            # 2026-01-09 B
            """.trimIndent()
        )
        assertEquals("A", n2.position.session)
        assertEquals(2, n2.position.micro)
        assertEquals(17.5, n2.line("Curl").load.kg())
        assertTrue(n2.line("Curl").progressed)
        assertEquals(40.0, n2.line("Leg curl").load.kg(), "activation 9 < 10: same weight")
        assertEquals(15.0, n2.line("Leg curl").miniRest?.seconds)
    }

    @Test fun holdAndMissKeepWeight() {
        val n = next("# 2026-01-07 A\nB. Curl @ 2x10 [@15 10,10 hold]\n# 2026-01-08 B")
        assertEquals(15.0, n.line("Curl").load.kg())
        val m = next("# 2026-01-07 A\nB. Curl @ 2x10 [@15 10,9]\n# 2026-01-08 B")
        assertEquals(15.0, m.line("Curl").load.kg())
    }

    @Test fun repStages() {
        val base = "# 2026-01-05 A\nA. Squat @ 3x5-7 [@100 5,5,5]\n"
        assertEquals(6, next(base + "# 2026-01-06 B").line("Squat").stage)
        val missed = next(base + "# 2026-01-07 A\nA. Squat @ 3x5-7 [@100 6,6,5]\n# 2026-01-08 B").line("Squat")
        assertEquals(6, missed.stage)
        assertEquals(100.0, missed.load.kg())
        val top = next(base + "# 2026-01-07 A\nA. Squat @ 3x5-7 [@100 6]\n# 2026-01-09 A\nA. Squat @ 3x5-7 [@100 7]\n# 2026-01-10 B").line("Squat")
        assertEquals(5, top.stage)
        assertEquals(102.5, top.load.kg())
        assertEquals(Target.Reps(5), top.sets!!.targets.single())
    }

    @Test fun judgedAgainstCurrentProgramTarget() {
        // a legacy line wrote what was done (2x8) as its prescription; the program asks for 2x10
        assertEquals(15.0, next("# 2026-01-07 legacy\nCurl @15 2x8 [@15 8]\n# 2026-01-08 B").line("Curl").load.kg())
        assertEquals(17.5, next("# 2026-01-07 legacy\nCurl @15 2x12 [@15 12]\n# 2026-01-08 B").line("Curl").load.kg())
    }

    @Test fun stepsAndHoldRule() {
        val n = next("# 2026-01-05 B\nA. Press @ 3x5 psaw [@50 5 psaw.1]\nB. Row @ 3x8 phold [@60 8]\n# 2026-01-06 A")
        val press = n.line("Press")
        assertEquals(2, press.stepPosition)
        assertEquals(52.5, press.load.kg())
        assertEquals(60.0, n.line("Row").load.kg())
        val wrap = next("# 2026-01-05 B\nA. Press @ 3x5 psaw [@55 5 psaw.2]\n# 2026-01-06 A").line("Press")
        assertEquals(3, wrap.stepPosition)
        assertEquals(50.0, wrap.load.kg())
    }

    @Test fun bodyweightFromBodyLog() {
        assertEquals(90.0, next("# 2026-01-05 A").line("Dip").load.kg())
    }

    @Test fun wavesAndMesos() {
        val p = """
            ---
            rotation: [A]
            maxes:
              - Snatch @100 tm100%
            ---
            ## One x2
            ### A
            A. Snatch @70%/+5% 3x3/2
            ## Two
            ### A
            A. Snatch @80% 3x1
        """.trimIndent()
        fun at(logs: String): NextSession {
            val w = Workspace.load(mapOf("programs/p.md" to p, "logs/l.md" to logs))
            assertEquals(emptyList(), w.diagnostics)
            return Resolver(w, w.programs.single()).next(Day(2026, 2, 1))
        }
        val first = at("# 2026-01-01")
        assertEquals(70.0, first.lines.single().load.kg())
        val second = at("# 2026-01-05 A meso1.1")
        assertEquals(Position(1, 2, "A"), second.position)
        assertEquals(75.0, second.lines.single().load.kg())
        assertEquals(Target.Reps(2), second.lines.single().sets!!.targets.single())
        val third = at("# 2026-01-05 A meso1.2")
        assertEquals(Position(2, 1, "A"), third.position)
        assertEquals(80.0, third.lines.single().load.kg())
    }

    @Test fun maxRepsLineRoundTrips() {
        val prog = "---\nrotation: [A]\n---\n### A\nA. Pull-up @bw 3x?\n\nB. Bench @60 3x5,5,?\n"
        val w = Workspace.load(mapOf("programs/p.md" to prog, "body/bw-2026.md" to "0101 80"))
        val n = Resolver(w, w.programs.single()).next(Day(2026, 2, 1))
        val results = n.lines.map { p ->
            templateResult(p)!!.copy(sets = if (p.name == "Pull-up") listOf(12, 10, 9).map { SetResult.Reps(it) } else listOf(5, 5, 11).map { SetResult.Reps(it) })
        }
        val text = renderSession(n, results)
        val back = parseLog(text, "out.md")
        assertEquals(emptyList(), back.diagnostics, text)
        val lines = back.value.single().exercises
        assertEquals(listOf<Target>(Target.Max), lines[0].sets!!.targets, text)
        assertEquals(listOf(12, 10, 9), lines[0].result!!.sets.map { (it as SetResult.Reps).reps }, text)
        assertTrue(fullHit(lines[1]), text)
    }

    @Test fun openTimedWarmupAndSessionTimeRoundTrip() {
        val prog = "---\nrotation: [A]\n---\n### A\nW. Warm-up @ 1x?min nocount\n\nA. Bench @60 3x5\n"
        val w = Workspace.load(mapOf("programs/p.md" to prog))
        val n = Resolver(w, w.programs.single()).next(Day(2026, 2, 1))
        val results = n.lines.map { p ->
            if (p.name == "Warm-up") Result(null, emptyList(), listOf(SetResult.Timed(720.0)), emptyList(), false, null, emptyList(), null)
            else templateResult(p)!!.copy(sets = listOf(5, 5, 5).map { SetResult.Reps(it) })
        }
        val text = renderSession(n, results, time = SessionTime(17 * 60 + 5, 18 * 60 + 17))
        assertTrue(text.startsWith("# 2026-02-01 17:05-18:17 A "), text)
        val back = parseLog(text, "out.md")
        assertEquals(emptyList(), back.diagnostics, text)
        val s = back.value.single()
        assertEquals("A", s.name)
        assertEquals(72, s.time?.minutes)
        val warm = s.exercises[0]
        assertEquals(listOf<Target>(Target.OpenTimed("min")), warm.sets!!.targets, text)
        assertTrue("1x?min" in text && "[12min]" in text, text)
        assertFalse(fullHit(warm), text)
    }

    @Test fun inheritedOpenTimed() {
        val prog = "---\nrotation: [A]\n---\n### A\nA. Push-up @bw 3x10\nA. Plank @bw x?s\n"
        val w = Workspace.load(mapOf("programs/p.md" to prog))
        assertEquals(emptyList(), w.diagnostics)
        val plank = Resolver(w, w.programs.single()).next(Day(2026, 2, 1)).lines.single { it.name == "Plank" }
        assertEquals(3, plank.sets?.count, plank.toString())
        assertEquals(listOf<Target>(Target.OpenTimed("s")), plank.sets!!.targets)
    }

    @Test fun sessionTimeInProgressAndBad() {
        assertEquals(SessionTime(17 * 60 + 5, null), parseLog("# 2026-02-01 17:05 A", "t").value.single().time)
        val bad = parseLog("# 2026-02-01 25:05-26:00 A", "t")
        assertEquals(1, bad.diagnostics.size)
        assertEquals("A", bad.value.single().name)
        assertEquals(30, SessionTime(23 * 60 + 50, 20).minutes)
    }

    @Test fun writtenLogParsesBackWithResolvedSettings() {
        val n = next("# 2026-01-07 A\nB. Curl @ 2x10 [@15 10,10]\n# 2026-01-09 B")
        val results = n.lines.map { p ->
            if (p.name == "Squat") null
            else templateResult(p)!!.copy(sets = listOf(SetResult.Parts(listOf(10, 4, 2, 1))))
        }
        val text = renderSession(n, results, listOf("fasted"))
        val back = parseLog(text, "out.md")
        assertEquals(emptyList(), back.diagnostics, text)
        val s = back.value.single()
        assertEquals("A", s.name)
        assertEquals(90.0, s.settings.rest?.seconds)
        assertEquals(listOf("fasted"), s.tags)
        val curl = s.exercises.single { it.name == "Curl" }
        assertEquals(2.5, curl.settings.jump, text)
        val legCurl = s.exercises.single { it.name == "Leg curl" }
        assertEquals(Target.Myo(10, Duration(15.0)), legCurl.sets!!.targets.single())
        val squat = s.exercises.single { it.name == "Squat" }
        assertNull(squat.result)
        assertNull(squat.settings.jump, "a line not done gets no resolved settings")
    }

    @Test fun scheduledDeload() {
        val p = """
            ---
            rotation: [A]
            jump: 2.5
            ---
            ## Base x/x/d
            ### A
            A. Squat @ 4x5
            B. Curl @ 3x10,10,8
        """.trimIndent()
        fun at(logs: String, deload: Boolean? = null): NextSession {
            val w = Workspace.load(mapOf("programs/p.md" to p, "logs/l.md" to logs))
            assertEquals(emptyList(), w.diagnostics)
            assertEquals(setOf(3), w.programs.single().mesos.single().deloads)
            return Resolver(w, w.programs.single()).next(Day(2026, 2, 1), deload = deload)
        }
        val d = at("# 2026-01-05 A meso1.2\nA. Squat @ 4x5 [@100 5]\nB. Curl @ 3x10,10,8 [@15 10,10,8]")
        assertEquals(Position(1, 3, "A"), d.position)
        assertTrue(d.deload)
        val squat = d.lines[0]
        assertEquals(2, squat.sets!!.count)
        assertEquals(100.0, (squat.load as ResolvedLoad.Value).kg.single(), "no progression in a deload")
        assertEquals(listOf<Target>(Target.Reps(10), Target.Reps(10)), d.lines[1].sets!!.targets)
        val text = renderSession(d, d.lines.map { null })
        assertTrue(text.startsWith("# 2026-02-01 A deload meso1.3"), text)
        assertTrue("A. Squat @ 2x5\n" in text, text)
        assertTrue("B. Curl @ 2x10,10\n" in text, text)
        // the deload session is skipped for progression; the pattern repeats after it
        val after = at("# 2026-01-05 A meso1.2\nA. Squat @ 4x5 [@100 5]\n# 2026-01-08 A deload meso1.3\nA. Squat @ 4x5 [@80 5]")
        assertEquals(Position(1, 1, "A"), after.position)
        assertFalse(after.deload)
        assertEquals(102.5, (after.lines[0].load as ResolvedLoad.Value).kg.single())
        assertFalse(at("# 2026-01-05 A meso1.2", deload = false).deload)
    }

    @Test fun deloadProfileAndRounding() {
        assertEquals(DeloadProfile(-40.0, -10.0, -10.0), DeloadProfile.parse("sets -40% load -10% pct -10%"))
        assertEquals(DeloadProfile(), DeloadProfile.parse(null))
        assertEquals(2, DeloadProfile().sets(3))
        assertEquals(1, DeloadProfile().sets(1))
        val p = "---\nrotation: [A]\nmaxes:\n- Snatch @93\n---\n## B\n### A\nA. Snatch @71% 3x2"
        val w = Workspace.load(mapOf("programs/p.md" to p, "logs/l.md" to "# 2026-01-01"))
        val kg = (Resolver(w, w.programs.single()).next(Day(2026, 2, 1)).lines.single().load as ResolvedLoad.Value).kg.single()
        assertEquals(60.0, kg, "93 x 90% x 71% = 59.4 -> 60 at 2.5 kg")
    }

    @Test fun nodeloadLinesAndSessions() {
        val p = """
            ---
            rotation: [A, B]
            jump: 2.5
            ---
            ## Base x/d
            ### A
            A. Squat @ 4x5
            B. Couch stretch 2x45s nodeload
            C. Curl @ 2x10 nodeload
            ### B nodeload
            A. Row @ 4x8
        """.trimIndent()
        fun at(logs: String): NextSession {
            val w = Workspace.load(mapOf("programs/p.md" to p, "logs/l.md" to logs))
            assertEquals(emptyList(), w.diagnostics)
            return Resolver(w, w.programs.single()).next(Day(2026, 2, 1))
        }
        val d = at("# 2026-01-05 B meso1.1\n# 2026-01-06 A meso1.1\nC. Curl @ 2x10 nodeload [@15 10]\n# 2026-01-07 B meso1.1")
        assertEquals(Position(1, 2, "A"), d.position)
        assertTrue(d.deload)
        assertEquals(2, d.lines[0].sets!!.count, "squat is deloaded")
        assertEquals(2, d.lines[1].sets!!.count, "stretch keeps its sets")
        assertEquals(2, d.lines[2].sets!!.count)
        assertEquals(17.5, (d.lines[2].load as ResolvedLoad.Value).kg.single(), "nodeload line still progresses")
        val text = renderSession(d, d.lines.map { null })
        assertTrue("A. Squat @ 2x5\n" in text && "B. Couch stretch 2x45s nodeload\n" in text, text)
        // the nodeload line logged in a deload session still feeds progression
        val after = at("# 2026-01-05 A meso1.2 deload\nA. Squat @ 2x5 [@100 5]\nC. Curl @ 2x10 nodeload [@17.5 10]\n# 2026-01-06 B meso1.2")
        assertEquals(20.0, (after.lines[2].load as ResolvedLoad.Value).kg.single())
        // a nodeload session is never a deload, even in the deload week
        val b = at("# 2026-01-05 A meso1.2")
        assertEquals(Position(1, 2, "B"), b.position)
        assertFalse(b.deload)
        assertEquals(4, b.lines.single().sets!!.count)
    }

    @Test fun preambleListsObsidianStyle() {
        val p = """
            ---
            rotation: A B
            maxes:
            - Back squat @100 tm80% sq, bs
            jumps:
              - Curl j1
            ---
            ### A
            A. Pause squat @70%sq 3x3

            B. Curl @ 3x10
            ### B
            A. Bs @ 3x5
        """.trimIndent()
        val log = "# 2026-01-05 A\nB. Curl @10 3x10 [@10 10,10,10]\n# 2026-01-07 B\nA. Bs @100 3x5 [@100 5,5,5]"
        val ws = Workspace.load(mapOf("programs/p.md" to p, "logs/l.md" to log))
        assertEquals(emptyList(), ws.diagnostics)
        assertEquals("Back squat", ws.canonical("bs"))
        val n = Resolver(ws, ws.programs.single()).next(Day.parse("2026-02-01")!!)
        assertEquals("A", n.position.session)
        assertEquals(55.0, n.line("Pause squat").load.kg(), "100 x 80% x 70% = 56 -> 55")
        assertEquals(11.0, (n.line("Curl").load as? ResolvedLoad.Value)?.kg?.single(), n.line("Curl").load.toString())
    }

    @Test fun oldPreambleMapsAreErrors() {
        val p = "---\nmaxes:\n  Back squat: 140\njumps:\n- Curl: 1\n---\n### A\nA. Squat @ 3x5"
        val d = parseProgram(p, "p.md").diagnostics.map { it.message }
        assertTrue(d.any { "- Back squat @140" in it }, d.toString())
        assertTrue(d.any { "no : inside list items" in it }, d.toString())
    }

    @Test fun loggedMaxTakesAt() {
        val p = "---\nrotation: [A]\n---\n### A\nA. Snatch @70% 3x2"
        val ws = Workspace.load(mapOf("programs/p.md" to p, "logs/l.md" to "# 2026-01-05\n!max Snatch @100 tm100%"))
        assertEquals(70.0, Resolver(ws, ws.programs.single()).next(Day.parse("2026-02-01")!!).line("Snatch").load.kg())
    }

    @Test fun percentPerSet() {
        val p = "---\nrotation: [A]\ntm: 100%\nmaxes:\n  - Snatch @80 sn\n  - Jerk @100\n---\n### A\n" +
            "A. Power snatch + snatch @65%sn,70%sn,70%sn 3x1+2\n\nB. Jerk @70%,75% 2x3"
        val ws = Workspace.load(mapOf("programs/p.md" to p))
        assertEquals(emptyList(), ws.diagnostics)
        val n = Resolver(ws, ws.programs.single()).next(Day.parse("2026-02-01")!!)
        assertEquals(listOf(52.5, 55.0, 55.0), (n.line("Power snatch + snatch").load as ResolvedLoad.Value).kg)
        assertEquals(listOf(70.0, 75.0), (n.line("Jerk").load as ResolvedLoad.Value).kg)
        // the log block to fill in has one load per set
        assertTrue("[@70,75]" in renderSession(n, n.lines.map { templateResult(it) }))
        // the maxes screen asks for the alias's max, not the line's name
        assertEquals(setOf("Snatch", "Jerk"), maxesFor(ws, ws.programs.single(), Day.parse("2026-02-01")!!).map { it.name }.toSet())
        val bad = parseProgram("---\n---\n### A\nA. Jerk @70%,100 2x3", "p.md").diagnostics.map { it.message }
        assertTrue(bad.any { "all kg or all %" in it }, bad.toString())
    }

    @Test fun aliasClears() {
        val ws = Workspace.load(mapOf("logs/l.md" to "# 2026-01-01\n!alias Back squat = sq\n# 2026-01-02\n!alias Back squat"))
        assertEquals("sq", ws.canonical("sq"))
    }

    @Test fun nocountIsTrainingButNotHardSets() {
        val p = "---\nrotation: [A, B]\njump: 2.5\n---\n### A\nA. Bench @ 3x8 #chest\n### B\nA. Squat @ 3x5 #quads"
        // a file-wide nocount with no session name: starting weights, and the program stays at A
        val seed = "---\nnocount: true\n---\n# 2026-01-04\nA. Bench @80\n\nA. Squat @100 3x5 [@100 5,5,5]"
        val log = "# 2026-01-06 nocount\nCurl @20 3x10 #biceps [@20 10,10,10]\n\nRow @60 3x10 count #back [@60 10,10,10]"
        val ws = Workspace.load(mapOf("programs/p.md" to p, "logs/seed.md" to seed, "logs/l.md" to log))
        assertEquals(emptyList(), ws.diagnostics)
        val n = Resolver(ws, ws.programs.single()).next(Day.parse("2026-02-01")!!)
        assertEquals("A", n.position.session, "a session with no name never moves the program on")
        assertEquals(80.0, n.line("Bench").load.kg(), "nocount @80 = start at 80")
        val week = weeklyVolume(ws).last()
        assertEquals(mapOf("back" to 3), week.sets, "count on a line wins over the header's nocount")
        assertEquals(mapOf("biceps" to 3), week.easy, "the header's nocount goes on each line")
        assertNotNull(history(ws, "Curl").single().best, "a nocount line is still training")
        val squat = history(ws, "Squat").single()
        assertTrue(squat.counted)
        assertNotNull(squat.best, "a done line in a nocount session is training")
        val bench = history(ws, "Bench").single()
        assertFalse(bench.counted, "a line with no result is start here")
        assertNull(bench.best)
        assertEquals(listOf("Row", "Curl", "Squat", "Bench"), loggedExercises(ws).map { it.first })
    }

    @Test fun nocountOnProgramHeadingGoesOnTheLogHeader() {
        val p = "---\nrotation: [A, B]\n---\n### A nocount noask\nA. Plank 2x30s #abs\n\nB. Squat @100 3x5 count #quads\n### B\nA. Squat @100 3x5 #quads"
        val ws = Workspace.load(mapOf("programs/p.md" to p))
        assertEquals(emptyList(), ws.diagnostics)
        val n = Resolver(ws, ws.programs.single()).next(Day.parse("2026-01-05")!!)
        val (plank, squat) = n.lines
        assertTrue(plank.source.settings.noCount && plank.source.settings.noAsk)
        assertFalse(squat.source.settings.noCount)
        val done = Result(null, emptyList(), listOf(SetResult.Timed(30.0)), emptyList(), false, null, emptyList(), null)
        val text = renderSession(n, listOf(done, null))
        assertContains(text, "A. Plank 2x30s #abs [30s]")
        assertTrue(text.lines().first().endsWith(" nocount noask") || text.lines().first().contains(" nocount noask "), text.lines().first())
        // the session counts: the program moves on, and the sets are kept apart from hard sets
        val ws2 = Workspace.load(mapOf("programs/p.md" to p, "logs/l.md" to text))
        assertEquals(emptyList(), ws2.diagnostics)
        assertEquals("B", Resolver(ws2, ws2.programs.single()).next(Day.parse("2026-01-06")!!).position.session)
        assertEquals(listOf(mapOf("abs" to 2)), weeklyVolume(ws2).map { it.easy })
        assertEquals(listOf(emptyMap<String, Int>()), weeklyVolume(ws2).map { it.sets })
    }
}

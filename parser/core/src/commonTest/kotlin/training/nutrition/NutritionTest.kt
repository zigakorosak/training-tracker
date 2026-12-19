package training.nutrition

import training.syntax.Day
import training.syntax.Reporter
import kotlin.math.abs
import kotlin.test.*

class FoodLineTest {
    private fun ok(s: String): FoodLine {
        val r = Reporter("t")
        val l = parseFoodLine(s, 1, r)
        assertEquals(emptyList(), r.diagnostics, s)
        return l!!
    }

    private fun errors(s: String): Int {
        val r = Reporter("t")
        parseFoodLine(s, 1, r)
        return r.diagnostics.size
    }

    @Test fun nameRunsUpToAt() {
        val l = ok("A. Milk 1.5% @1l 07:30 #morning // cold")
        assertEquals('A', l.meal)
        assertEquals("Milk 1.5%", l.name)
        assertEquals(Amount(1000.0, "ml"), l.amount)
        assertEquals(7 * 60 + 30, l.time)
        assertEquals(listOf("morning"), l.tags)
        assertEquals("cold", l.comment)
        assertEquals("Beef, ground, 80% lean meat - 20% fat, raw", ok("Beef, ground, 80% lean meat - 20% fat, raw @250g").name)
    }

    @Test fun amounts() {
        assertEquals(Amount(2.0, null), ok("Egg @2").amount)
        assertEquals(Amount(2.0, "slice"), ok("Bread @2slice").amount)
        assertEquals(Amount(0.5, null), ok("Bread @1/2").amount)
        assertEquals(Amount(15.0, "ml"), ok("Olive oil @1tbsp").amount)
        assertEquals(Amount(150.0, "g", estimated = true), ok("Rice @~150g").amount)
        assertEquals(Amount(70.0, "%", of = "flour"), ok("Water @70%flour").amount)
        assertTrue(ok("Quark @").usual)
        assertNull(ok("Spinach").amount)
    }

    @Test fun withoutAtTheNameEndsAtTheFirstToken() {
        val l = ok("Chili flakes opt")
        assertEquals("Chili flakes", l.name)
        assertTrue(l.optional)
    }

    @Test fun wikilinks() {
        assertEquals("Quark", ok("[[Quark]] @250g").name)
        assertEquals("Quark", ok("A. [[Quark|skyr]] @250g").name)
        assertNull(ok("[[Quark]]").outcome)
    }

    @Test fun valuesOnALine() {
        val l = ok("Pizza, restaurant @~1 kcal~900 p35 salt=2 iron=2mg")
        assertEquals(LineValue(900.0, true), l.values["kcal"])
        assertEquals(LineValue(35.0, false), l.values["protein"])
        assertEquals(800.0, l.values["sodium"]!!.amount)
        assertEquals(2.0, l.values["iron"]!!.amount)
        assertEquals(1, errors("Bar @1 iron=2g"))
        assertEquals(1, errors("Bar @1 unobtainium=2"))
    }

    @Test fun outcomes() {
        assertEquals(Outcome.Planned, ok("Quark @250g []").outcome)
        assertEquals(Outcome.Skipped, ok("Quark @250g [-]").outcome)
        assertEquals(Outcome.Eaten(null, Amount(200.0, "g"), false, null, null), ok("Quark @250g [@200g]").outcome)
        assertEquals(Outcome.Eaten("Skyr", Amount(250.0, "g"), false, 8 * 60 + 10, "late"), ok("[[Quark]] @250g [Skyr @250g 08:10 // late]").outcome)
    }

    @Test fun slotsAndAlternatives() {
        val r = Reporter("t")
        val slot = parseFoodLine("#vegetable @250g", 1, r, allowMeal = false)!!
        assertEquals("vegetable", slot.slot)
        assertEquals("", slot.name)
        val alt = parseFoodLine("Chicken breast @300g (Tofu | Turkey breast @250g)", 2, r, allowMeal = false)!!
        assertEquals("Chicken breast", alt.name)
        assertEquals(listOf("Tofu", "Turkey breast"), alt.alternatives.map { it.name })
        assertEquals(Amount(250.0, "g"), alt.alternatives[1].amount)
        assertEquals(emptyList(), r.diagnostics)
    }

    @Test fun badInput() {
        assertEquals(1, errors("Quark @250x7"))
        assertEquals(1, errors("Quark @250g @200g"))
        assertEquals(1, errors("Quark @250g 25:00"))
    }
}

class TotalsTest {
    private val foods = mapOf(
        "foods/Quark.md" to "---\naliases: [skyr plain]\nkcal: 63\nprotein: 11\nfat: 0.2\ncarbs: 4\ncalcium: 120\nwater: 82\n---\n",
        "foods/Skyr.md" to "---\nkcal: 60\nprotein: 10\nfat: 0.2\ncarbs: 4\n---\n",
        "foods/Raspberries.md" to "---\nkcal: 52\nprotein: 1.2\nfat: 0.7\ncarbs: 5.4\nfiber: 6.5\nvitamin_c: 26\nwater: 86\n---\n",
        "foods/Vitamin D3.md" to "---\nper: 1\nvitamin_d: 25\n---\n",
        "foods/Olive oil.md" to "---\nkcal: 884\nfat: 100\nvitamin_e: 14\nunits:\n  - ml 0.92g\n---\n",
        "foods/Egg.md" to "---\nprotein: 12.6\nfat: 9.5\ncarbs: 0.7\nunits:\n  - piece 50g\n---\n",
        "foods/Rice, dry.md" to "---\nkcal: 360\nprotein: 7\nfat: 0.6\ncarbs: 79\nfiber: 1.3\n---\n",
        "foods/Chicken breast.md" to "---\nkcal: 120\nprotein: 22.5\nfat: 2.6\nwater: 74\n---\n",
        "foods/Broccoli.md" to "---\nkcal: 34\nprotein: 2.8\nfat: 0.4\ncarbs: 4\nfiber: 2.6\nvitamin_c: 89\ntags: [vegetable]\n---\n",
        "foods/Brown rice, dry.md" to "---\nkcal: 360\nprotein: 7.5\nfat: 2.7\ncarbs: 73\nlike: Rice, dry\n---\n",
        "recipes/Chicken bowl.md" to """
            ---
            serves: 2
            yield: 620g
            ---
            ## Ingredients
            Chicken breast @300g
            #vegetable @250g
            Rice, dry @150g
            Olive oil @1tbsp
            Chili flakes opt

            ## Steps
            1. Cook the rice, 12min.
        """.trimIndent(),
    )

    private fun kitchen(log: String) = Kitchen(foods + ("logs/2026-12-17.md" to log.trimIndent()))

    private fun near(expected: Double, actual: Double?, msg: String = "") =
        assertTrue(actual != null && abs(expected - actual) < 0.01, "$msg expected $expected, got $actual")

    @Test fun simpleDay() {
        val k = kitchen(
            """
            # 2026-12-17 #sleep-bad
            A. [[Quark]] @250g 07:30
            A. Raspberries @50g
            A. Vitamin D3 @1
            Olive oil @1tbsp
            """
        )
        assertEquals(emptyList(), k.diagnostics)
        val t = Totals(k).day(Day(2026, 12, 17))!!
        near(157.5 + 26 + 0.92 * 15 * 8.84, t.total.values["kcal"], "kcal")
        near(27.5 + 0.6, t.total.values["protein"], "protein")
        near(25.0, t.total.values["vitamin_d"], "vitamin d")
        near(0.92 * 15 * 0.14, t.total.values["vitamin_e"], "vitamin e")
        // weight without water: quark 250 - 205, raspberries 50 - 43, oil 13.8
        near(45.0 + 7.0 + 13.8, t.total.weight, "weight")
        near(7.0 / 65.8, t.total.coverage("vitamin_c"), "vitamin c coverage")
        assertTrue(t.notCounted.isEmpty())
    }

    @Test fun outcomesSubstitutesAndUsual() {
        val k = Kitchen(
            foods + ("logs/2026-12-16.md" to "# 2026-12-16\nQuark @300g") + ("logs/2026-12-17.md" to """
                # 2026-12-17
                Quark @250g [Skyr @200g]
                Quark @250g []
                Quark @250g [-]
                skyr plain @
                Egg @2
            """.trimIndent())
        )
        assertEquals(emptyList(), k.diagnostics)
        val t = Totals(k).day(Day(2026, 12, 17))!!
        // skyr 200 g = 120 kcal; usual quark (alias) = 300 g = 189 kcal; 2 eggs = 100 g, energy from macros
        near(120.0 + 189.0 + (4 * 12.6 + 4 * 0.7 + 9 * 9.5), t.total.values["kcal"])
    }

    @Test fun copiedRecipeUsesItsLines() {
        val k = kitchen(
            """
            # 2026-12-17
            B. Chicken bowl @1.5 13:00
              Chicken breast @150g
              Rice, dry @75g
              Honey @5g
            """
        )
        val t = Totals(k).day(Day(2026, 12, 17))!!
        near(1.5 * (180 + 270.0), t.total.values["kcal"])
        assertEquals(1, t.notCounted.size)
        assertTrue("Honey" in t.notCounted.single().problem!!)
    }

    @Test fun recipeWithoutLinesUsesTheRecipe() {
        val k = kitchen("# 2026-12-17\nChicken bowl @1")
        assertEquals(1, k.diagnostics.size) // recipe without its ingredients
        val t = Totals(k).day(Day(2026, 12, 17))!!
        val whole = 360.0 + 2.5 * 34 + 1.5 * 360 + 15 * 0.92 * 8.84
        near(whole / 2, t.total.values["kcal"])
        // in grams, by the yield: 310 g = one serving
        near(whole / 2, Totals(kitchen("# 2026-12-17\nChicken bowl @310g")).day(Day(2026, 12, 17))!!.total.values["kcal"])
    }

    @Test fun likeBorrowsOnlyMissingMicronutrients() {
        val k = Kitchen(foods + ("foods/Rice, dry.md" to "---\nkcal: 360\nprotein: 7\nmagnesium: 25\n---\n") +
            ("logs/2026-12-17.md" to "# 2026-12-17\nBrown rice, dry @100g"))
        val t = Totals(k).day(Day(2026, 12, 17))!!
        near(25.0, t.total.values["magnesium"])
        near(7.5, t.total.values["protein"])
        near(1.0, t.total.borrowedShare("magnesium"))
    }

    @Test fun unknownAndProblems() {
        val k = kitchen(
            """
            # 2026-12-17
            A. Quark @250g
            B. Mystery stew @300g
            A. Raspberries @50g
            Spinach
            Pizza, restaurant @~1 kcal~900 p35
            """
        )
        assertEquals(1, k.errors().size, k.diagnostics.toString()) // meal A comes back
        assertTrue(k.diagnostics.any { "Mystery stew" in it.message })
        val t = Totals(k).day(Day(2026, 12, 17))!!
        assertEquals(listOf("Mystery stew", "Spinach"), t.notCounted.map { it.line.name })
        near(900.0, t.total.estimatedKcal)
    }

    @Test fun sameDateBlocksJoinAndPartialDaysAreLeftOut() {
        val k = Kitchen(foods + ("logs/a.md" to "# 2026-12-17\nQuark @100g\n# 2026-12-18 partial\nQuark @500g") +
            ("logs/b.md" to "# 2026-12-17 #x\nQuark @100g"))
        assertEquals(2, k.days.size)
        assertEquals(2, k.day(Day(2026, 12, 17))!!.lines.size)
        val (avg, n) = Totals(k).average(Day(2026, 12, 1), Day(2026, 12, 31))
        assertEquals(1, n)
        near(126.0, avg.values["kcal"])
    }

    @Test fun duplicateNamesAtOneLevelAreAnError() {
        val k = Kitchen(mapOf("foods/Quark.md" to "---\nkcal: 1\n---", "foods/Skyr.md" to "---\naliases: [quark]\nkcal: 2\n---"))
        assertEquals(1, k.errors().size)
        // a subfolder is a lower level: no clash
        assertEquals(0, Kitchen(mapOf("foods/Quark.md" to "---\nkcal: 1\n---", "foods/usda/Quark.md" to "---\nkcal: 2\n---")).errors().size)
    }
}

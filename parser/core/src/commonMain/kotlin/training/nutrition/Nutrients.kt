package training.nutrition

/**
 * The fixed list of nutrients (spec: Nutrients). Units are fixed, so keys carry none.
 * [reference] is the US RDA or AI for men aged 19-50; null where the diet sets it (energy and macros).
 */
data class Nutrient(val key: String, val unit: String, val label: String, val reference: Double? = null, val upper: Double? = null)

object Nutrients {
    val all: List<Nutrient> = listOf(
        Nutrient("kcal", "kcal", "Energy"),
        Nutrient("protein", "g", "Protein"),
        Nutrient("fat", "g", "Fat"),
        Nutrient("carbs", "g", "Carbs"),
        Nutrient("fiber", "g", "Fiber"),
        Nutrient("water", "g", "Water", 3700.0),
        Nutrient("la", "g", "Linoleic acid (omega-6)", 17.0),
        Nutrient("ala", "g", "ALA (omega-3)", 1.6),
        Nutrient("epa", "g", "EPA (omega-3)", 0.125),
        Nutrient("dha", "g", "DHA (omega-3)", 0.125),
        Nutrient("vitamin_a", "mcg", "Vitamin A", 900.0, 3000.0),
        Nutrient("vitamin_b1", "mg", "Vitamin B1", 1.2),
        Nutrient("vitamin_b2", "mg", "Vitamin B2", 1.3),
        Nutrient("vitamin_b3", "mg", "Vitamin B3", 16.0, 35.0),
        Nutrient("vitamin_b5", "mg", "Vitamin B5", 5.0),
        Nutrient("vitamin_b6", "mg", "Vitamin B6", 1.3, 100.0),
        Nutrient("vitamin_b7", "mcg", "Vitamin B7", 30.0),
        Nutrient("vitamin_b9", "mcg", "Folate (B9)", 400.0, 1000.0),
        Nutrient("vitamin_b12", "mcg", "Vitamin B12", 2.4),
        Nutrient("vitamin_c", "mg", "Vitamin C", 90.0, 2000.0),
        Nutrient("vitamin_d", "mcg", "Vitamin D", 15.0, 100.0),
        Nutrient("vitamin_e", "mg", "Vitamin E", 15.0, 1000.0),
        Nutrient("vitamin_k", "mcg", "Vitamin K", 120.0),
        Nutrient("choline", "mg", "Choline", 550.0, 3500.0),
        Nutrient("calcium", "mg", "Calcium", 1000.0, 2500.0),
        Nutrient("chloride", "mg", "Chloride", 2300.0, 3600.0),
        Nutrient("chromium", "mcg", "Chromium", 35.0),
        Nutrient("copper", "mg", "Copper", 0.9, 10.0),
        Nutrient("iodine", "mcg", "Iodine", 150.0, 1100.0),
        Nutrient("iron", "mg", "Iron", 8.0, 45.0),
        Nutrient("magnesium", "mg", "Magnesium", 420.0, 350.0),
        Nutrient("manganese", "mg", "Manganese", 2.3, 11.0),
        Nutrient("molybdenum", "mcg", "Molybdenum", 45.0, 2000.0),
        Nutrient("phosphorus", "mg", "Phosphorus", 700.0, 4000.0),
        Nutrient("potassium", "mg", "Potassium", 3400.0),
        Nutrient("selenium", "mcg", "Selenium", 55.0, 400.0),
        Nutrient("sodium", "mg", "Sodium", 1500.0),
        Nutrient("zinc", "mg", "Zinc", 11.0, 40.0),
    )

    private val byKey = all.associateBy { it.key }

    /** Energy and macros: never borrowed through `like`. */
    val macros = setOf("kcal", "protein", "fat", "carbs", "fiber")

    /** Short forms written with the number attached on a line: `p35`, `c40`, `f10`. */
    val short = mapOf("p" to "protein", "c" to "carbs", "f" to "fat")

    operator fun get(key: String): Nutrient? = byKey[key]

    /** A key as written (`p`, `protein`, `Vitamin_C`) to its nutrient key, or null when it is not one. */
    fun key(written: String): String? {
        val k = written.lowercase()
        return short[k] ?: k.takeIf { it in byKey }
    }

    /** Salt in g to sodium in mg (spec: Foods, salt). */
    const val SODIUM_PER_G_SALT = 400.0
}

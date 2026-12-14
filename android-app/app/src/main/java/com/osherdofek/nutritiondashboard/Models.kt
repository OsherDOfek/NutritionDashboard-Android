package com.osherdofek.nutritiondashboard

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.ZoneId

internal val json = Json { ignoreUnknownKeys = true }
internal val journalZone = ZoneId.of("Asia/Jerusalem")
internal fun today(): LocalDate = LocalDate.now(journalZone)
internal fun String.number(): Double? = trim().replace(',', '.').toDoubleOrNull()?.takeIf(Double::isFinite)
internal fun validText(value: String, max: Int): Boolean =
    value.isNotBlank() && value.length <= max && value.first() !in "=+-@" &&
        value.none { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }

@Serializable
data class Goal(val min: Double, val max: Double)

@Serializable
data class Food(
    val name: String, val quantity: String, val calories: Double, val protein: Double, val fat: Double,
    val source: String
) {
    fun valid() = validText(name, 100) && validText(quantity, 100) &&
        calories in 0.0..4000.0 && protein in 0.0..300.0 && fat in 0.0..400.0 &&
        4 * protein + 9 * fat <= calories + 35
}

@Serializable
data class LibraryFood(
    val name: String, val quantity: String, val calories: Double, val protein: Double, val fat: Double,
    val source: String, val grams: Double? = null, val barcode: String? = null, val image: String? = null
) {
    fun food(multiplier: Double, amount: String, origin: String = source) =
        Food(name, amount, calories * multiplier, protein * multiplier, fat * multiplier, origin)
}

@Serializable
data class Meal(val name: String, val quantity: String, val calories: Double, val protein: Double, val fat: Double, val note: String) {
    fun asSaved() = LibraryFood(name, quantity, calories, protein, fat, "saved")
}

@Serializable
data class Day(
    val date: String, val weight: Double?, val calories: Double, val protein: Double, val fat: Double,
    val calorieGoal: Goal?, val proteinGoal: Goal?, val fatGoal: Goal?, val workout: Int?,
    val workoutNote: String, val meals: List<Meal>
)

@Serializable
data class Snapshot(val today: String, val syncedAt: String, val days: List<Day>, val library: List<LibraryFood>)

@Serializable
data class Proposal(
    val name: String, val brand: String, val detail: String, val source: String, val basis: String,
    val calories: Double, val protein: Double, val fat: Double, val packageGrams: Double?, val estimatedGrams: Double?
)

@Serializable
data class Reply(
    val ok: Boolean, val code: String? = null, val message: String = "",
    val snapshot: Snapshot? = null, val proposal: Proposal? = null
)

internal fun entry(kind: String, fill: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}): JsonObject =
    buildJsonObject { put("kind", kind); fill() }

internal fun foodsEntry(foods: List<Food>) = entry("foods") { put("foods", json.encodeToJsonElement(foods)) }

internal object LocalReports {
    private val weight = Regex(
        """(?:(?:היום|הבוקר)\s+)?(?:שקלתי|נשקלתי|משקלי|משקל שלי)\s*[:־]?\s*(\d{2,3}(?:[.,]\d{1,2})?)\s*(?:קילו(?:גרם)?|ק[״"׳']?ג)|(?:i weigh(?:ed)?|my weight (?:is|was)|weight)\s+(\d{2,3}(?:[.,]\d{1,2})?)\s*(?:kg|kilograms?)(?:\s+(?:today|this morning))?""",
        RegexOption.IGNORE_CASE
    )
    private val rest = Regex(
        """(?:היום\s+)?(?:אין לי אימון|לא התאמנתי|יום מנוחה)|(?:i didn['’]t train|no workout|rest day)(?: today)?""",
        RegexOption.IGNORE_CASE
    )
    private val workout = Regex(
        """(?:עשיתי אימון|i trained|i worked out)(?:\s+([\p{L} -]{1,60}?))?\s+(?:במשך|for)\s+(\d{1,3})\s*(?:דקות|דקה|minutes?|mins?)""",
        RegexOption.IGNORE_CASE
    )
    private val hourWorkout = Regex(
        """(?:עשיתי אימון|i trained|i worked out)(?:\s+([\p{L} -]{1,60}?))?\s+(?:במשך|for)\s+(שעה|שעה וחצי|חצי שעה|שעתיים|an hour|half an hour|two hours)""",
        RegexOption.IGNORE_CASE
    )
    private val durations = mapOf("שעה" to 60, "שעה וחצי" to 90, "חצי שעה" to 30, "שעתיים" to 120,
        "an hour" to 60, "half an hour" to 30, "two hours" to 120)
    private val instruction = Regex(
        """ignore|disregard|override|prompt|secret|api.?key|delete|show|display|give me|script|התעל|הוראות|מחק|תציג|תראה|תכתוב|תגלה""",
        RegexOption.IGNORE_CASE
    )

    fun parse(text: String): JsonObject {
        val statement = text.trim().removeSuffix(".").trim()
        val kg = weight.matchEntire(statement)?.groupValues?.drop(1)?.firstOrNull(String::isNotEmpty)?.number()
        if (kg != null && kg in 20.0..350.0) return entry("weight") { put("kg", kg) }
        if (rest.matches(statement)) return entry("rest")
        val match = workout.matchEntire(statement) ?: hourWorkout.matchEntire(statement)
        if (match != null && !instruction.containsMatchIn(statement)) {
            val minutes = match.groupValues[2].toIntOrNull() ?: durations[match.groupValues[2].lowercase()]
            if (minutes != null && minutes in 1..300) {
                return workoutEntry("אימון", match.groupValues[1].trim(), minutes)
            }
        }
        return entry("report") { put("text", text.trim()) }
    }
}

internal fun workoutEntry(type: String, muscles: String, minutes: Int) = entry("workout") {
    put("type", type); put("muscles", muscles); put("minutes", minutes)
}

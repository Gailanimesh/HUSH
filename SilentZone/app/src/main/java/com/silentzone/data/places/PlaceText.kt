package com.silentzone.data.places

import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Cleans provider text and decides when two records describe the same venue. */
object PlaceText {

    /** Records closer than this with similar names are one venue. */
    internal const val SAME_VENUE_METERS = 25.0
    private const val LOOSE_VENUE_METERS = 60.0
    private const val MIN_NAME_SIMILARITY = 0.6
    private const val EARTH_RADIUS_METERS = 6_371_008.8

    private val ENTITY = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[A-Za-z]{2,6});")
    private val NAMED_ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " "
    )
    private val SPACES = Regex("\\s+")
    private val PUNCTUATION = Regex("[^\\p{L}\\p{M}\\p{N}\\s]")
    private val FILLER_WORDS = setOf("pvt", "ltd", "private", "limited", "the")

    /** Decodes the HTML entities Ola leaves in names ("A &amp; B"); unknown ones stay as they are. */
    fun decodeEntities(s: String): String {
        if ('&' !in s) return s
        return ENTITY.replace(s) { match ->
            val body = match.groupValues[1]
            val decoded = when {
                body[0] != '#' -> NAMED_ENTITIES[body]
                body[1] == 'x' || body[1] == 'X' -> codePoint(body.substring(2).toIntOrNull(16))
                else -> codePoint(body.substring(1).toIntOrNull())
            }
            decoded ?: match.value
        }
    }

    /**
     * Drops repeated parts of an area line, keeping the first: parts equal once lower-cased and
     * stripped of spaces are one place ("Shivajinagar, Shivaji Nagar, Bengaluru" -> "Shivajinagar, Bengaluru").
     */
    fun cleanArea(area: String?): String? = areaParts(area).joinToString(", ").ifEmpty { null }

    /** The comma-separated parts of an area line, trimmed, without empty or repeated parts (see [cleanArea]). */
    internal fun areaParts(area: String?): List<String> {
        if (area == null) return emptyList()
        val seen = HashSet<String>()
        return area.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && seen.add(it.lowercase(Locale.ROOT).replace(SPACES, "")) }
    }

    /**
     * True for two records of one venue: under [SAME_VENUE_METERS] apart, with names sharing at
     * least 60% of their words ("Maison DU Brownie & Cheese Cake Pvt Ltd" / "Maison DU Brownie And Cheese Cake").
     */
    fun sameVenue(a: Place, b: Place): Boolean = sameVenue(a, nameTokens(a.name), b, nameTokens(b.name))

    /** [sameVenue] with each name's [nameTokens] worked out once by the caller. */
    internal fun sameVenue(a: Place, aTokens: Set<String>, b: Place, bTokens: Set<String>): Boolean =
        similarNames(aTokens, bTokens) &&
            metersBetween(a.latitude, a.longitude, b.latitude, b.longitude) < SAME_VENUE_METERS

    /**
     * [sameVenue] for suggestions. Without coordinates on both sides only the names can decide, so
     * they must match exactly once normalised.
     */
    internal fun sameVenue(a: Suggestion, b: Suggestion): Boolean {
        val aLat = a.latitude
        val aLng = a.longitude
        val bLat = b.latitude
        val bLng = b.longitude
        if (aLat == null || aLng == null || bLat == null || bLng == null) {
            val words = nameWords(a.primary)
            return words.isNotEmpty() && words == nameWords(b.primary)
        }
        return similarNames(nameTokens(a.primary), nameTokens(b.primary)) &&
            metersBetween(aLat, aLng, bLat, bLng) < SAME_VENUE_METERS
    }

    /**
     * True for two records of one venue named differently, under [LOOSE_VENUE_METERS] apart: one
     * name abbreviates the other ("GHSS Kodakara" / "Govt. Higher Secondary School Kodakara"), or
     * they share at least two words and most of the shorter name ("St Donbosco Girls Kodakara" /
     * "St Donbosco Girls High School"). For Nearby, where a school is often mapped twice.
     */
    fun looselySameVenue(a: Place, b: Place): Boolean {
        if (metersBetween(a.latitude, a.longitude, b.latitude, b.longitude) >= LOOSE_VENUE_METERS) return false
        val aWords = nameWords(a.name)
        val bWords = nameWords(b.name)
        if (aWords.isEmpty() || bWords.isEmpty()) return false
        val (short, long) = if (aWords.size <= bWords.size) aWords to bWords else bWords to aWords
        if (abbreviates(short, long) || abbreviates(long, short)) return true
        val shared = short.toSet().count { it in long.toSet() }
        return shared >= 2 && shared.toDouble() / short.toSet().size >= MIN_NAME_SIMILARITY
    }

    /** One word of [short] is the initials of a run of [long]'s words, and its other words are all in [long]. */
    private fun abbreviates(short: List<String>, long: List<String>): Boolean {
        val initials = long.joinToString("") { it.take(1) }
        return short.any { word ->
            word.length >= 3 && word.all { it.isLetter() } && word !in long && initials.contains(word) &&
                short.all { it == word || it in long }
        }
    }

    /** The words of a name for comparison: lower-cased, `&` read as "and", punctuation and filler words gone. */
    internal fun nameTokens(name: String): Set<String> = nameWords(name).toSet()

    /** Great-circle distance in metres. */
    internal fun metersBetween(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val h = sin(dLat / 2).let { it * it } +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).let { it * it }
        return 2 * EARTH_RADIUS_METERS * asin(min(1.0, sqrt(h)))
    }

    private fun nameWords(name: String): List<String> =
        decodeEntities(name).lowercase(Locale.ROOT)
            .replace("&", " and ")
            .replace(PUNCTUATION, "")
            .split(SPACES)
            .filter { it.isNotEmpty() && it !in FILLER_WORDS }

    /** Token-set Jaccard similarity of at least [MIN_NAME_SIMILARITY]. */
    private fun similarNames(a: Set<String>, b: Set<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        val shared = a.count { it in b }
        return shared.toDouble() / (a.size + b.size - shared) >= MIN_NAME_SIMILARITY
    }

    private fun codePoint(value: Int?): String? {
        if (value == null || value == 0 || !Character.isValidCodePoint(value) || value in 0xD800..0xDFFF) return null
        return String(Character.toChars(value))
    }
}

package com.silentzone.data.places

import com.silentzone.data.model.CategoryRule

/** Maps provider-specific place tags/types to Hush categories and back. */
object PlaceCategories {

    data class Match(val category: String, val typeLabel: String)

    private val osmSelectorTable: Map<String, List<String>> = mapOf(
        CategoryRule.CATEGORY_WORSHIP to listOf("[\"amenity\"=\"place_of_worship\"]"),
        CategoryRule.CATEGORY_THEATER to listOf("[\"amenity\"~\"^(cinema|theatre)$\"]"),
        CategoryRule.CATEGORY_LIBRARY to listOf("[\"amenity\"=\"library\"]"),
        CategoryRule.CATEGORY_OFFICE to listOf(
            "[\"office\"]",
            "[\"amenity\"~\"^(coworking_space|conference_centre)$\"]"
        ),
        CategoryRule.CATEGORY_COLLEGE to listOf("[\"amenity\"~\"^(college|university|school)$\"]"),
        CategoryRule.CATEGORY_HEALTHCARE to listOf("[\"amenity\"~\"^(hospital|clinic|doctors)$\"]"),
        CategoryRule.CATEGORY_CAFE to listOf("[\"amenity\"=\"cafe\"]")
    )

    // Provisional: adjusted against Ola's live responses in a later task.
    private val olaTypeTable: Map<String, List<String>> = mapOf(
        CategoryRule.CATEGORY_WORSHIP to listOf(
            "place_of_worship", "hindu_temple", "church", "mosque", "synagogue"
        ),
        CategoryRule.CATEGORY_THEATER to listOf("movie_theater"),
        CategoryRule.CATEGORY_LIBRARY to listOf("library"),
        CategoryRule.CATEGORY_OFFICE to listOf("corporate_office", "coworking_space"),
        CategoryRule.CATEGORY_COLLEGE to listOf("university", "school", "secondary_school"),
        CategoryRule.CATEGORY_HEALTHCARE to listOf("hospital", "doctor"),
        CategoryRule.CATEGORY_CAFE to listOf("cafe")
    )

    private val olaLabels: Map<String, Match> = mapOf(
        "place_of_worship" to Match(CategoryRule.CATEGORY_WORSHIP, "Place of worship"),
        "hindu_temple" to Match(CategoryRule.CATEGORY_WORSHIP, "Hindu temple"),
        "church" to Match(CategoryRule.CATEGORY_WORSHIP, "Church"),
        "mosque" to Match(CategoryRule.CATEGORY_WORSHIP, "Mosque"),
        "synagogue" to Match(CategoryRule.CATEGORY_WORSHIP, "Synagogue"),
        "movie_theater" to Match(CategoryRule.CATEGORY_THEATER, "Cinema"),
        "library" to Match(CategoryRule.CATEGORY_LIBRARY, "Library"),
        "corporate_office" to Match(CategoryRule.CATEGORY_OFFICE, "Office"),
        "coworking_space" to Match(CategoryRule.CATEGORY_OFFICE, "Coworking space"),
        "university" to Match(CategoryRule.CATEGORY_COLLEGE, "University"),
        "school" to Match(CategoryRule.CATEGORY_COLLEGE, "School"),
        "secondary_school" to Match(CategoryRule.CATEGORY_COLLEGE, "School"),
        "hospital" to Match(CategoryRule.CATEGORY_HEALTHCARE, "Hospital"),
        "doctor" to Match(CategoryRule.CATEGORY_HEALTHCARE, "Clinic"),
        "cafe" to Match(CategoryRule.CATEGORY_CAFE, "Café")
    )

    private val worshipLabels = mapOf(
        "hindu" to "Hindu temple",
        "christian" to "Church",
        "muslim" to "Mosque",
        "sikh" to "Gurdwara",
        "buddhist" to "Buddhist temple",
        "jain" to "Jain temple"
    )

    fun fromOsmTags(tags: Map<String, String>): Match? {
        val amenity = tags["amenity"]
        return when {
            amenity == "place_of_worship" -> Match(
                CategoryRule.CATEGORY_WORSHIP,
                worshipLabels[tags["religion"]] ?: "Place of worship"
            )
            amenity == "cinema" -> Match(CategoryRule.CATEGORY_THEATER, "Cinema")
            amenity == "theatre" -> Match(CategoryRule.CATEGORY_THEATER, "Theatre")
            amenity == "library" -> Match(CategoryRule.CATEGORY_LIBRARY, "Library")
            amenity == "coworking_space" -> Match(CategoryRule.CATEGORY_OFFICE, "Coworking space")
            amenity == "conference_centre" -> Match(CategoryRule.CATEGORY_OFFICE, "Conference centre")
            tags.containsKey("office") -> Match(CategoryRule.CATEGORY_OFFICE, "Office")
            amenity == "college" -> Match(CategoryRule.CATEGORY_COLLEGE, "College")
            amenity == "university" -> Match(CategoryRule.CATEGORY_COLLEGE, "University")
            amenity == "school" -> Match(CategoryRule.CATEGORY_COLLEGE, "School")
            amenity == "hospital" -> Match(CategoryRule.CATEGORY_HEALTHCARE, "Hospital")
            amenity == "clinic" -> Match(CategoryRule.CATEGORY_HEALTHCARE, "Clinic")
            amenity == "doctors" -> Match(CategoryRule.CATEGORY_HEALTHCARE, "Doctor")
            amenity == "cafe" -> Match(CategoryRule.CATEGORY_CAFE, "Café")
            else -> null
        }
    }

    /** Returns the first Ola type (in the given order) that maps to a Hush category. */
    fun fromOlaTypes(types: List<String>): Match? =
        types.firstNotNullOfOrNull { olaLabels[it] }

    fun osmSelectors(category: String): List<String> = osmSelectorTable[category].orEmpty()

    fun olaTypes(category: String): List<String> = olaTypeTable[category].orEmpty()
}

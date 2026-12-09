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
        CategoryRule.CATEGORY_COLLEGE to listOf(
            "[\"amenity\"~\"^(college|university|school)$\"]",
            // Schools and tuition centres are often mapped as an "office" point beside the school itself.
            "[\"office\"=\"educational_institution\"]"
        ),
        CategoryRule.CATEGORY_HEALTHCARE to listOf("[\"amenity\"~\"^(hospital|clinic|doctors)$\"]"),
        CategoryRule.CATEGORY_CAFE to listOf("[\"amenity\"=\"cafe\"]")
    )

    // The same places as osmSelectorTable, as Photon's key:value filters.
    private val photonTagTable: Map<String, List<String>> = mapOf(
        CategoryRule.CATEGORY_WORSHIP to listOf("amenity:place_of_worship"),
        CategoryRule.CATEGORY_THEATER to listOf("amenity:cinema", "amenity:theatre"),
        CategoryRule.CATEGORY_LIBRARY to listOf("amenity:library"),
        CategoryRule.CATEGORY_OFFICE to listOf("office", "amenity:coworking_space", "amenity:conference_centre"),
        CategoryRule.CATEGORY_COLLEGE to listOf("amenity:college", "amenity:university", "amenity:school", "office:educational_institution"),
        CategoryRule.CATEGORY_HEALTHCARE to listOf("amenity:hospital", "amenity:clinic", "amenity:doctors"),
        CategoryRule.CATEGORY_CAFE to listOf("amenity:cafe")
    )

    // Checked against Ola's live nearbysearch on 2026-11-05: every type here is accepted, and
    // `types` is an OR list. Ola rejects (HTTP 400) corporate_office, coworking_space, office,
    // college, clinic, theater/theatre, cinema, temple, gurudwara, jain_temple, buddhist_temple and
    // coffee_shop; Jain temples and gurudwaras come back as plain place_of_worship. Ola has no
    // generic office type: office buildings and coworking spaces (WeWork, Awfis) are filed under
    // real_estate_agency.
    private val olaTypeTable: Map<String, List<String>> = mapOf(
        CategoryRule.CATEGORY_WORSHIP to listOf(
            "place_of_worship", "hindu_temple", "church", "mosque", "synagogue"
        ),
        CategoryRule.CATEGORY_THEATER to listOf("movie_theater"),
        CategoryRule.CATEGORY_LIBRARY to listOf("library"),
        CategoryRule.CATEGORY_OFFICE to listOf(
            "real_estate_agency", "local_government_office", "embassy", "lawyer", "insurance_agency",
            "finance", "accounting"
        ),
        CategoryRule.CATEGORY_COLLEGE to listOf("university", "school", "primary_school", "secondary_school"),
        CategoryRule.CATEGORY_HEALTHCARE to listOf("hospital", "doctor"),
        CategoryRule.CATEGORY_CAFE to listOf("cafe")
    )

    // Most specific first. Ola's own order is not useful (["place_of_worship", "hindu_temple"],
    // ["doctor", "health", "hospital"]), so the label comes from this order, not theirs.
    // Ola tags clinics doctor+health+hospital and real hospitals hospital alone.
    private val olaLabels: List<Pair<String, Match>> = listOf(
        "hindu_temple" to Match(CategoryRule.CATEGORY_WORSHIP, "Hindu temple"),
        "church" to Match(CategoryRule.CATEGORY_WORSHIP, "Church"),
        "mosque" to Match(CategoryRule.CATEGORY_WORSHIP, "Mosque"),
        "synagogue" to Match(CategoryRule.CATEGORY_WORSHIP, "Synagogue"),
        "place_of_worship" to Match(CategoryRule.CATEGORY_WORSHIP, "Place of worship"),
        "movie_theater" to Match(CategoryRule.CATEGORY_THEATER, "Cinema"),
        "library" to Match(CategoryRule.CATEGORY_LIBRARY, "Library"),
        "real_estate_agency" to Match(CategoryRule.CATEGORY_OFFICE, "Office building"),
        "local_government_office" to Match(CategoryRule.CATEGORY_OFFICE, "Government office"),
        "embassy" to Match(CategoryRule.CATEGORY_OFFICE, "Embassy or consulate"),
        "lawyer" to Match(CategoryRule.CATEGORY_OFFICE, "Law office"),
        "insurance_agency" to Match(CategoryRule.CATEGORY_OFFICE, "Insurance office"),
        "finance" to Match(CategoryRule.CATEGORY_OFFICE, "Finance office"),
        "accounting" to Match(CategoryRule.CATEGORY_OFFICE, "Office"),
        "university" to Match(CategoryRule.CATEGORY_COLLEGE, "University"),
        "secondary_school" to Match(CategoryRule.CATEGORY_COLLEGE, "School"),
        "primary_school" to Match(CategoryRule.CATEGORY_COLLEGE, "School"),
        "school" to Match(CategoryRule.CATEGORY_COLLEGE, "School"),
        "doctor" to Match(CategoryRule.CATEGORY_HEALTHCARE, "Clinic"),
        "hospital" to Match(CategoryRule.CATEGORY_HEALTHCARE, "Hospital"),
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
            // A school or tuition centre, not an office.
            tags["office"] == "educational_institution" -> Match(CategoryRule.CATEGORY_COLLEGE, "School or institute")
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

    /**
     * The most specific Hush match among Ola's [types], whatever order Ola lists them in.
     * With [within], only matches in that category count (a Nearby query asks for one category).
     */
    fun fromOlaTypes(types: List<String>, within: String? = null): Match? {
        if (types.isEmpty()) return null
        val present = types.toSet()
        return olaLabels.firstOrNull { (type, match) ->
            type in present && (within == null || match.category == within)
        }?.second
    }

    fun osmSelectors(category: String): List<String> = osmSelectorTable[category].orEmpty()

    fun olaTypes(category: String): List<String> = olaTypeTable[category].orEmpty()

    /** Photon `osm_tag` filters: repeated filters are OR'ed, and a bare key matches every value of it. */
    fun photonTags(category: String): List<String> = photonTagTable[category].orEmpty()
}

package com.silentzone.data.model

import android.media.AudioManager
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Stores user preferences for auto-silencing quiet place categories
 * such as Churches, Movie Theaters, Colleges/Universities, and Libraries.
 */
@Entity(tableName = "category_rules")
data class CategoryRule(
    @PrimaryKey
    val categoryKey: String,
    val displayName: String,
    val isEnabled: Boolean = true,
    val targetMode: Int = AudioManager.RINGER_MODE_VIBRATE,
    val defaultRadius: Float = 150f,
    val defaultDwell: Int = 0
) {
    companion object {
        const val CATEGORY_WORSHIP = "WORSHIP"
        const val CATEGORY_THEATER = "THEATER"
        const val CATEGORY_OFFICE = "OFFICE"
        const val CATEGORY_CAFE = "CAFE"
        const val CATEGORY_LIBRARY = "LIBRARY"
        const val CATEGORY_COLLEGE = "COLLEGE"
        const val CATEGORY_HEALTHCARE = "HEALTHCARE"

        fun defaultRules(): List<CategoryRule> = listOf(
            CategoryRule(
                categoryKey = CATEGORY_WORSHIP,
                displayName = "Places of Worship (Church, Temple, Mosque)",
                isEnabled = true,
                targetMode = AudioManager.RINGER_MODE_SILENT,
                defaultRadius = 150f,
                defaultDwell = 0
            ),
            CategoryRule(
                categoryKey = CATEGORY_THEATER,
                displayName = "Theaters & Cinemas",
                isEnabled = true,
                targetMode = AudioManager.RINGER_MODE_SILENT,
                defaultRadius = 150f,
                defaultDwell = 0
            ),
            CategoryRule(
                categoryKey = CATEGORY_OFFICE,
                displayName = "Meeting Areas & Offices",
                isEnabled = true,
                targetMode = AudioManager.RINGER_MODE_VIBRATE,
                defaultRadius = 150f,
                defaultDwell = 0
            ),
            CategoryRule(
                categoryKey = CATEGORY_CAFE,
                displayName = "Cafes & Study Lounges",
                isEnabled = false,
                targetMode = AudioManager.RINGER_MODE_VIBRATE,
                defaultRadius = 100f,
                defaultDwell = 0
            ),
            CategoryRule(
                categoryKey = CATEGORY_LIBRARY,
                displayName = "Public & Academic Libraries",
                isEnabled = false,
                targetMode = AudioManager.RINGER_MODE_VIBRATE,
                defaultRadius = 150f,
                defaultDwell = 0
            ),
            CategoryRule(
                categoryKey = CATEGORY_COLLEGE,
                displayName = "Colleges & Universities",
                isEnabled = false,
                targetMode = AudioManager.RINGER_MODE_VIBRATE,
                defaultRadius = 250f,
                defaultDwell = 2
            ),
            CategoryRule(
                categoryKey = CATEGORY_HEALTHCARE,
                displayName = "Hospitals & Medical Centers",
                isEnabled = false,
                targetMode = AudioManager.RINGER_MODE_SILENT,
                defaultRadius = 150f,
                defaultDwell = 0
            )
        )
    }
}

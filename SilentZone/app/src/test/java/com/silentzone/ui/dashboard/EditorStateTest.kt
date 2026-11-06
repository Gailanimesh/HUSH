package com.silentzone.ui.dashboard

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import com.silentzone.sound.ZoneSoundMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorStateTest {

    private val scope = SaverScope { true }

    private fun <T> Saver<T, Any>.saved(value: T): Any? = with(this) { scope.save(value) }

    private fun <T> Saver<T, Any>.roundTrip(value: T): T? = saved(value)?.let { restore(it) }

    private val zoneDraft = ZoneDraft(
        id = 7L,
        name = "St. Mary's Church",
        latitude = 12.9716,
        longitude = 77.5946,
        radius = 180f,
        dwellMinutes = 5,
        targetMode = ZoneSoundMode.DO_NOT_DISTURB,
        category = "worship",
        isActive = false
    )

    private val alarmDraft = AlarmDraft(
        id = 3L,
        name = "Indiranagar Metro",
        latitude = 12.9784,
        longitude = 77.6408,
        radius = 750f,
        vibrationOnly = true,
        ringtoneUri = "content://media/internal/audio/media/12",
        ringtoneTitle = "Morning"
    )

    @Test
    fun anOpenPlaceEditorSurvivesRecreation() {
        assertEquals(Editor.Zone(zoneDraft), EditorSaver.roundTrip(Editor.Zone(zoneDraft)))
    }

    @Test
    fun anOpenTripEditorSurvivesRecreation() {
        assertEquals(Editor.Alarm(alarmDraft), EditorSaver.roundTrip(Editor.Alarm(alarmDraft)))
    }

    @Test
    fun aNewDraftWithoutALocationSurvivesToo() {
        assertEquals(Editor.Zone(ZoneDraft()), EditorSaver.roundTrip(Editor.Zone(ZoneDraft())))
        assertEquals(Editor.Alarm(AlarmDraft()), EditorSaver.roundTrip(Editor.Alarm(AlarmDraft())))
    }

    @Test
    fun noEditorSavesNothing() {
        assertNull(EditorSaver.saved(null))
    }

    @Test
    fun aPreviewedPlaceSurvivesRecreation() {
        assertEquals(zoneDraft, ZoneDraftSaver.roundTrip(zoneDraft))
        assertNull(ZoneDraftSaver.saved(null))
    }

    @Test
    fun savedValuesFitInABundle() {
        val saved = EditorSaver.saved(Editor.Alarm(alarmDraft)) as List<*>
        assertTrue(saved.all { it == null || it is String || it is Number || it is Boolean })
    }

    @Test
    fun missingFieldsFallBackToTheDefaults() {
        assertEquals(ZoneDraft(name = "Library"), zoneDraftOf(mapOf("name" to "Library")))
        assertEquals(AlarmDraft(), alarmDraftOf(emptyMap()))
    }
}

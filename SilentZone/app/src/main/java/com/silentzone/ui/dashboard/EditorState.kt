package com.silentzone.ui.dashboard

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.mapSaver

/** The open editor sheet, holding the user's unsaved draft. */
internal sealed interface Editor {
    data class Zone(val draft: ZoneDraft) : Editor
    data class Alarm(val draft: AlarmDraft) : Editor
}

private const val SAVED_KIND = "kind"
private const val KIND_ZONE = "zone"
private const val KIND_ALARM = "alarm"

internal fun ZoneDraft.toSaveable(): Map<String, Any?> = mapOf(
    "id" to id,
    "name" to name,
    "latitude" to latitude,
    "longitude" to longitude,
    "radius" to radius,
    "dwellMinutes" to dwellMinutes,
    "targetMode" to targetMode,
    "category" to category,
    "isActive" to isActive
)

internal fun zoneDraftOf(saved: Map<String, Any?>): ZoneDraft {
    val default = ZoneDraft()
    return ZoneDraft(
        id = saved["id"] as? Long ?: default.id,
        name = saved["name"] as? String ?: default.name,
        latitude = saved["latitude"] as? Double,
        longitude = saved["longitude"] as? Double,
        radius = saved["radius"] as? Float ?: default.radius,
        dwellMinutes = saved["dwellMinutes"] as? Int ?: default.dwellMinutes,
        targetMode = saved["targetMode"] as? Int ?: default.targetMode,
        category = saved["category"] as? String,
        isActive = saved["isActive"] as? Boolean ?: default.isActive
    )
}

internal fun AlarmDraft.toSaveable(): Map<String, Any?> = mapOf(
    "id" to id,
    "name" to name,
    "latitude" to latitude,
    "longitude" to longitude,
    "radius" to radius,
    "vibrationOnly" to vibrationOnly,
    "ringtoneUri" to ringtoneUri,
    "ringtoneTitle" to ringtoneTitle
)

internal fun alarmDraftOf(saved: Map<String, Any?>): AlarmDraft {
    val default = AlarmDraft()
    return AlarmDraft(
        id = saved["id"] as? Long ?: default.id,
        name = saved["name"] as? String ?: default.name,
        latitude = saved["latitude"] as? Double,
        longitude = saved["longitude"] as? Double,
        radius = saved["radius"] as? Float ?: default.radius,
        vibrationOnly = saved["vibrationOnly"] as? Boolean ?: default.vibrationOnly,
        ringtoneUri = saved["ringtoneUri"] as? String,
        ringtoneTitle = saved["ringtoneTitle"] as? String
    )
}

/** Keeps the open editor and its unsaved draft across recreation. Nothing is saved while none is open. */
internal val EditorSaver: Saver<Editor?, Any> = mapSaver(
    save = { editor ->
        when (editor) {
            null -> emptyMap()
            is Editor.Zone -> editor.draft.toSaveable() + (SAVED_KIND to KIND_ZONE)
            is Editor.Alarm -> editor.draft.toSaveable() + (SAVED_KIND to KIND_ALARM)
        }
    },
    restore = { saved ->
        when (saved[SAVED_KIND]) {
            KIND_ZONE -> Editor.Zone(zoneDraftOf(saved))
            KIND_ALARM -> Editor.Alarm(alarmDraftOf(saved))
            else -> null
        }
    }
)

/** Keeps a draft that may be absent, such as a nearby place open on the map. */
internal val ZoneDraftSaver: Saver<ZoneDraft?, Any> = mapSaver(
    save = { draft -> draft?.toSaveable().orEmpty() },
    restore = { saved -> if (saved.isEmpty()) null else zoneDraftOf(saved) }
)

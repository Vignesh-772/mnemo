package `in`.vickyapp.mnemo.data.db

import `in`.vickyapp.mnemo.domain.AudioClip
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.domain.EntrySource
import `in`.vickyapp.mnemo.domain.Place
import java.time.LocalDate

fun EntryWithClips.toDomain(): Entry = Entry(
    id = entry.id,
    createdAt = entry.createdAt,
    updatedAt = entry.updatedAt,
    entryDate = LocalDate.parse(entry.entryDate),
    title = entry.title,
    body = entry.body,
    mood = entry.mood,
    tags = entry.tags.split(' ').filter { it.isNotEmpty() },
    location = if (entry.lat != null && entry.lng != null) {
        Place(entry.lat, entry.lng, entry.accuracyM, entry.placeName, entry.locality, entry.country)
    } else {
        null
    },
    audio = clips.sortedBy { it.createdAt }.map { AudioClip(it.id, it.fileName, it.durationMs, it.createdAt) },
    source = EntrySource.fromWire(entry.source),
    starred = entry.starred,
)

fun Entry.toEntity(): EntryEntity = EntryEntity(
    id = id,
    createdAt = createdAt,
    updatedAt = updatedAt,
    entryDate = entryDate.toString(),
    title = title,
    body = body,
    mood = mood,
    tags = tags.joinToString(" "),
    lat = location?.lat,
    lng = location?.lng,
    accuracyM = location?.accuracyM,
    placeName = location?.placeName,
    locality = location?.locality,
    country = location?.country,
    source = source.wire,
    starred = starred,
)

fun Entry.clipEntities(): List<AudioClipEntity> =
    audio.map { AudioClipEntity(it.id, id, it.fileName, it.durationMs, it.createdAt) }

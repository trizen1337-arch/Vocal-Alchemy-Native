package org.paw.app.model

/** Remove this window from the selected audio clip and every older layer.
 * Keep the list order (playback priority) and share the source recordings. */
internal fun Song.deleteWindow(track: Track, clip: Clip): Song {
    val selected = track.clips.indexOf(clip)
    if (selected < 0) return this
    var nextId = nextClipId
    val kept = buildList {
        track.clips.forEachIndexed { index, layer ->
            when {
                index == selected -> Unit
                index > selected || clip.isPattern || layer.isPattern ||
                    layer.end <= clip.start || layer.start >= clip.end -> add(layer)
                else -> {
                    val left = layer.start < clip.start
                    if (left) add(layer.copy(length = clip.start - layer.start, fadeOut = 0))
                    if (layer.end > clip.end) {
                        add(layer.copy(
                            id = if (left) nextId++ else layer.id,
                            uid = if (left) "" else layer.uid,
                            start = clip.end,
                            srcStart = layer.srcStart + clip.end - layer.start,
                            length = layer.end - clip.end,
                            fadeIn = 0,
                        ))
                    }
                }
            }
        }
    }
    return withTrack(track.copy(clips = kept.clampFades())).copy(nextClipId = nextId)
}

/** Copy the mix, including routing. Pads and patterns have song-wide IDs and
 * need new owners so that editing a double cannot change the original. */
internal fun Song.duplicateLane(track: Track, name: String): Song {
    val at = tracks.indexOfFirst { it.id == track.id } + 1
    if (at == 0 || track.isBus) return this
    val pads = track.samples.mapIndexed { i, pad -> pad.copy(id = nextSampleId + i, uid = "") }
    val padIds = track.samples.indices.associate { track.samples[it].id to pads[it].id }
    val owned = patterns.filter { it.track == track.id }
    val patternIds = owned.indices.associate { owned[it].id to nextPatternId + it }
    val parts = owned.map { part ->
        part.copy(
            id = patternIds.getValue(part.id), uid = "", track = nextTrackId,
            hits = part.hits.mapNotNull { hit -> padIds[hit.sample]?.let { hit.copy(sample = it) } },
        )
    }
    val duplicate = track.copy(
        id = nextTrackId, uid = "", name = name, armed = false, solo = false, monitor = false,
        samples = pads,
        clips = track.clips.mapIndexed { i, clip ->
            clip.copy(id = nextClipId + i, uid = "", pattern = clip.pattern?.let { patternIds[it] ?: it })
        },
    )
    return copy(
        tracks = tracks.take(at) + duplicate + tracks.drop(at), patterns = patterns + parts,
        nextTrackId = nextTrackId + 1, nextClipId = nextClipId + duplicate.clips.size,
        nextPatternId = nextPatternId + parts.size, nextSampleId = nextSampleId + pads.size,
    )
}

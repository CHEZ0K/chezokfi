package com.quackify.backend.model

enum class RecentItemKind { TRACK, PLAYLIST, ARTIST }

/** What the partner list says the entry was doing: saved into a source, or played from it. */
enum class RecentAction { SAVED, PLAYED }

data class RecentItem(
    val uri: String,
    val kind: RecentItemKind,
    val title: String,
    val subtitle: String,
    val imageUrl: String,
    val addedAtMs: Long,
    val explicit: Boolean = false,
    val durationMs: Long = 0L,
    val albumUri: String = "",
    val artistUris: List<String> = emptyList(),
    /** The partner list's own grouping slot: the parent's `children_group_id`, the child's `group_id_N`; -1 = standalone. */
    val groupKey: Int = -1,
    /** True when this row heads a group (its attributes carried `children_group_id`). */
    val isGroupParent: Boolean = false,
    /** Whether the entries of this group were saved into the source or played from it. */
    val action: RecentAction? = null,
)

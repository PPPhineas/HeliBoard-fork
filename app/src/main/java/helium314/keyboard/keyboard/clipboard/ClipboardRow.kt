// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.clipboard

import helium314.keyboard.latin.ClipboardHistoryEntry
import helium314.keyboard.latin.R

internal sealed interface ClipboardRow {
    data class Heading(val title: Int) : ClipboardRow
    data class Tip(val text: Int, val icon: Int) : ClipboardRow
    sealed interface Entry : ClipboardRow {
        val key: String
        val time: Long
        val pinned: Boolean
    }
    data class Clip(val clip: ClipboardHistoryEntry) : Entry {
        override val key = clip.id.toString()
        override val time = clip.timeStamp
        override val pinned = clip.isPinned
    }
    data class Photo(val shot: Screenshot, override val pinned: Boolean) : Entry {
        override val key = shot.uri.toString()
        override val time = shot.modified
    }
}

internal fun clipboardRows(entries: List<ClipboardRow.Entry>, pinnedFirst: Boolean, tips: List<ClipboardRow.Tip>): List<ClipboardRow> = buildList {
    for (pinned in listOf(pinnedFirst, !pinnedFirst)) {
        val section = entries.filter { it.pinned == pinned }.sortedByDescending { it.time }
        if (section.isNotEmpty()) {
            add(ClipboardRow.Heading(if (pinned) R.string.clipboard_section_pinned else R.string.clipboard_section_recent))
            addAll(section)
        }
    }
    if (tips.isNotEmpty()) {
        add(ClipboardRow.Heading(R.string.clipboard_section_tips))
        addAll(tips)
    }
}

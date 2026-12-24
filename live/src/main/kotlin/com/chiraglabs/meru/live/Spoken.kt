package com.chiraglabs.meru.live

/** What Meru really said aloud in this conversation, reply by reply. A reply they cut off counts only as far as they heard it. */
internal class Spoken {
    private val replies = ArrayList<String>()

    @Synchronized fun all(): List<String> = replies.toList()
    @Synchronized fun add(reply: String) { if (reply.isNotEmpty()) replies += reply }

    /** They cut in while the last reply was still playing: they heard only [part] of it. */
    @Synchronized fun cut(part: String) { if (replies.isNotEmpty() && replies.last().startsWith(part)) replies[replies.lastIndex] = part }
}

package com.chiraglabs.meru.live

/**
 * What is said while Gemini isn't there yet: kept in memory, in the pieces it was recorded in, and
 * sent in order the moment it is. Never written to storage. The beginning is what's kept if it
 * doesn't all fit, because half a sentence from the middle can mean something else.
 */
internal class KeptWords(private val limit: Int = FRAMES) {
    private val held = ArrayDeque<ByteArray>()
    private var send: ((ByteArray) -> Unit)? = null
    private var over = false
    /** The microphone was let go after what is kept. */
    private var ended = false

    /** More was said than fits, and it hasn't been sent yet. */
    @Volatile var full = false
        private set

    @Synchronized fun add(frame: ByteArray) {
        if (over) return
        ended = false
        val out = send
        when {
            out != null -> out(frame)
            held.size < limit -> held.addLast(frame)
            else -> full = true
        }
    }

    /**
     * The person let go of the microphone. Gemini waits for silence that now won't come, so it is
     * told: after the last kept word, never in the middle of them. True: tell it now.
     */
    @Synchronized fun finish(): Boolean {
        if (send != null) return true
        ended = held.isNotEmpty()
        return false
    }

    /** Gemini is ready: what was kept goes first, then everything as it comes. [end]: that was all of it. */
    @Synchronized fun release(end: () -> Unit = {}, send: (ByteArray) -> Unit) {
        if (over) return
        while (held.isNotEmpty()) send(held.removeFirst())
        if (ended) end()
        ended = false
        full = false
        this.send = send
    }

    /** The connection was lost: keep again until it is back. */
    @Synchronized fun hold() { send = null }

    /** The call pauses: what wasn't sent by now is let go, and going on keeps words again. */
    @Synchronized fun empty() {
        held.clear()
        send = null
        ended = false
        full = false
    }

    /** The call is over. */
    @Synchronized fun drop() {
        over = true
        full = false
        send = null
        held.clear()
    }

    companion object {
        /** 30 seconds in pieces of 40 ms, just under 1 MB. */
        const val FRAMES = 750
    }
}

package com.jarvis.autonomous.live

/** 2.3.6 L1: Gemini Live PCM (24kHz mono) ka owner-matched tap,
 * Swara liveStreamListener pattern. Listener na ho to no-op. */
object LiveVoiceTap {
    fun interface Listener { fun onPcm(pcm: ByteArray, rate: Int, channels: Int) }

    @Volatile private var listener: Listener? = null
    @Volatile private var owner: Any? = null

    fun set(listener: Listener?, owner: Any?) {
        this.listener = listener
        this.owner = owner
    }

    fun clear(owner: Any?) {
        if (this.owner === owner) {
            listener = null
            this.owner = null
        }
    }

    fun hasListener(): Boolean = listener != null

    fun offer(pcm: ByteArray, rate: Int = 24000, channels: Int = 1) {
        val l = listener ?: return
        runCatching { l.onPcm(pcm.copyOf(), rate, channels) }
    }
}

package com.adam.ghosttablet

/**
 * Speech said right after "Ghost", before Gemini is ready. The microphone starts on the wake word,
 * blocks pile up here, and the voice session sends them first once it's connected — so you can say
 * "Ghost, turn off the lights" in one breath instead of waiting for the connection.
 * Bounded: only the newest [maxBytes] are kept (12 s of 16 kHz mono PCM16 by default).
 */
internal class EarlyAudio(private val maxBytes:Int=16_000*2*12) {
    private val blocks=ArrayDeque<ByteArray>()
    private var size=0
    @Synchronized fun add(block:ByteArray) {
        if(block.isEmpty())return
        blocks.addLast(block);size+=block.size
        while(size>maxBytes && blocks.isNotEmpty())size-=blocks.removeFirst().size
    }
    /** Everything held, oldest first; the buffer is empty afterwards. */
    @Synchronized fun drain():List<ByteArray> {val out=blocks.toList();blocks.clear();size=0;return out}
    @get:Synchronized val bytes:Int get()=size
}

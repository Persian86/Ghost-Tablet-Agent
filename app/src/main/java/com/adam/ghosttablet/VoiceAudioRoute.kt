package com.adam.ghosttablet

internal interface VoiceRouteOutput {
    var mode:Int
    var speaker:Boolean
}

/** Restore only a route actually acquired by this conversation, including partial startup failures. */
internal class VoiceAudioRoute(private val output:VoiceRouteOutput) {
    private var owned=false
    private var mode=0
    private var speaker=false
    @Synchronized fun acquire(communicationMode:Int) {
        if(owned)return
        mode=output.mode;speaker=output.speaker;owned=true
        output.mode=communicationMode;output.speaker=true
    }
    @Synchronized fun release() {
        if(!owned)return
        owned=false
        try {output.mode=mode}catch(_:Exception){}
        try {output.speaker=speaker}catch(_:Exception){}
    }
}

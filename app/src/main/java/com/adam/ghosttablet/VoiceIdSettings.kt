package com.adam.ghosttablet
import android.content.Context
internal object VoiceIdSettings {
    @Volatile var enrolling=false
    fun enabled(ctx:Context)=ctx.getSharedPreferences("ghost_voice_id",Context.MODE_PRIVATE).getBoolean("enabled",false)
    fun setEnabled(ctx:Context,on:Boolean){ctx.getSharedPreferences("ghost_voice_id",Context.MODE_PRIVATE).edit().putBoolean("enabled",on).apply()}
}

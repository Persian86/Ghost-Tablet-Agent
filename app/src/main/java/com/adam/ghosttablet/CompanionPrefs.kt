package com.adam.ghosttablet

import android.content.Context

/** Tablet-local presentation choices, never microphone permissions or server settings. */
internal object CompanionPrefs {
    private fun prefs(context:Context)=context.getSharedPreferences("ghost_companion",Context.MODE_PRIVATE)
    fun cards(context:Context)=prefs(context).getBoolean("cards",true)
    fun attention(context:Context)=prefs(context).getBoolean("attention",true)
    fun calmHome(context:Context)=prefs(context).getBoolean("calm_home",true)
    fun captions(context:Context)=prefs(context).getBoolean("captions",true)
    fun set(context:Context,key:String,value:Boolean) {
        require(key in setOf("cards","attention","captions","calm_home"))
        prefs(context).edit().putBoolean(key,value).apply()
    }
}

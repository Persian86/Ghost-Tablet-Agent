package com.adam.ghosttablet

import android.content.Context
import android.view.View
import android.view.ViewGroup

internal object HubWidgetSettings {
    private fun prefs(c:Context)=c.getSharedPreferences("ghost_hub_widgets",Context.MODE_PRIVATE)
    fun widgets(c:Context)=HubWidgetLayout.restore(prefs(c).getString("layout",null))
    fun seconds(c:Context)=prefs(c).getInt("return_seconds",60).takeIf {it in listOf(0,30,60,120,300)} ?: 60
    fun ghostDp(c:Context)=prefs(c).getInt("ghost_dp",124).takeIf {it in listOf(96,124,156,188,216)} ?: 124
    fun save(c:Context,value:List<HubWidgetLayout.Widget>,seconds:Int,ghost:Int=ghostDp(c)) {prefs(c).edit().putString("layout",HubWidgetLayout.save(value)).putInt("return_seconds",seconds).putInt("ghost_dp",ghost).apply()}
}

package com.adam.ghosttablet
import android.content.Context
import android.view.View
import android.widget.PopupMenu
/** Per-app appearance controls only; no hands or changes to server/voice settings. */
/** The household modes from Ghost Server ({"type":"modes"}), kept for Ghost's outfit and the Settings switches. */
internal object GhostModes {
    @Volatile var guard=false; private set
    @Volatile var unplugged=false; private set
    fun set(msg:org.json.JSONObject) {
        val g=msg.optBoolean("guard",guard); val u=msg.optBoolean("unplugged",unplugged)
        if(g!=guard || u!=unplugged){ guard=g; unplugged=u; GhostStyle.bump() }
    }
}

internal object GhostStyle {
    private val hats=listOf("auto","none","witch_hat","santa_hat","party_hat","beanie")
    private val palettes=setOf("classic","pink","mint","glow")
    private fun prefs(c:Context)=c.getSharedPreferences("ghost_character",Context.MODE_PRIVATE)
    fun palette(c:Context)=prefs(c).getString("palette","classic").orEmpty().takeIf { it in palettes }?:"classic"
    fun accessory(c:Context,seasonal:String):String {
        // Household modes dress Ghost first: a guard's cap on duty, the chosen hat when unplugged.
        if(GhostModes.guard) return "guard_cap"
        if(GhostModes.unplugged) unpluggedHat(c).takeIf { it!="none" }?.let { return it }
        val value=prefs(c).getString("hat","auto")?:"auto"
        return if(value in hats && value!="auto") value else seasonal
    }
    /** What Ghost wears while Unplugged (Settings → Modes). */
    val unpluggedHats=listOf("plug_beanie" to "Plug beanie","tinfoil_hat" to "Tinfoil hat",
        "bucket_hat" to "Off-grid bucket hat","miner_helmet" to "Miner's lamp helmet","none" to "No hat")
    fun unpluggedHat(c:Context)=prefs(c).getString("unplugged_hat","plug_beanie").orEmpty()
        .takeIf { v -> unpluggedHats.any { it.first==v } }?:"plug_beanie"
    fun setUnpluggedHat(c:Context,v:String){ prefs(c).edit().putString("unplugged_hat",v).apply(); revision++ }
    fun bump(){ revision++ }
    fun glasses(c:Context)=prefs(c).getBoolean("glasses",false)
    fun bowTie(c:Context)=prefs(c).getBoolean("bowTie",false)
    fun wisp(c:Context)=prefs(c).getBoolean("wisp",false)
    fun translucent(c:Context)=prefs(c).getBoolean("translucent",true)
    @Volatile var revision=0;private set
    fun temperament(c:Context)=prefs(c).getString("temperament","playful").takeIf{it in listOf("playful","calm","quiet")}?:"playful"
    fun menu(c:Context,anchor:View):Boolean {
        val p=PopupMenu(c,anchor)
        val keys=listOf("classic","pink","mint","glow")
        listOf("Classic / seasonal accent","Rose pink","Soft mint","Glow in the dark").forEachIndexed { i,label ->
            p.menu.add(0,i, i,label).apply { isCheckable=true;isChecked=palette(c)==keys[i] }
        }
        p.menu.add(0,10,10,"Trailing wisp").apply { isCheckable=true;isChecked=wisp(c) }
        p.menu.add(0,11,11,"Translucent sheet").apply { isCheckable=true;isChecked=translucent(c) }
        p.menu.add(0,12,12,"Sunglasses").apply { isCheckable=true;isChecked=glasses(c) }
        p.menu.add(0,13,13,"Bow tie").apply { isCheckable=true;isChecked=bowTie(c) }
        val gestures=p.menu.addSubMenu("Do a gesture")
        GhostGestures.labels.entries.forEachIndexed { i,entry->gestures.add(0,100+i,i,entry.value) }
        val mood=p.menu.addSubMenu("Movement temperament")
        listOf("Playful","Calm","Quiet").forEachIndexed { i,label -> mood.add(0,40+i,i,label).apply {isCheckable=true;isChecked=temperament(c)==label.lowercase()} }
        p.menu.add(0,50,50,"Build "+BuildConfig.VERSION_NAME+" · "+BuildConfig.REVISION.take(8)).isEnabled=false
        val outfit=p.menu.addSubMenu("Hat / seasonal accessory")
        listOf("Automatic seasonal","None","Witch hat","Christmas hat","Party hat","Beanie").forEachIndexed { i,label ->
            outfit.add(0,20+i,i,label).apply { isCheckable=true;isChecked=prefs(c).getString("hat","auto")==hats[i] }
        }
        p.setOnMenuItemClickListener { item ->
            if(item.itemId in 100 until 100+GhostGestures.labels.size){
                perform(c,anchor,GhostGestures.labels.keys.elementAt(item.itemId-100))
                return@setOnMenuItemClickListener true
            }
            val e=prefs(c).edit()
            when(item.itemId) { in 40..42 -> e.putString("temperament",listOf("playful","calm","quiet")[item.itemId-40]); in 0..3 -> e.putString("palette",keys[item.itemId]);10 -> e.putBoolean("wisp",!wisp(c));11 -> e.putBoolean("translucent",!translucent(c));12 -> e.putBoolean("glasses",!glasses(c));13 -> e.putBoolean("bowTie",!bowTie(c));in 20..25 -> e.putString("hat",hats[item.itemId-20]) }
            e.apply();revision++;true
        }
        p.show();return true
    }
    private fun perform(c:Context,anchor:View,name:String) {
        if((anchor as? GhostFace)?.performGesture(name)!=true)
            android.widget.Toast.makeText(c,"Wait until Ghost is idle and ready, then try again",android.widget.Toast.LENGTH_SHORT).show()
    }
    fun gestures(c:Context,anchor:View,ghost:GhostFace):Boolean {
        val menu=PopupMenu(c,anchor)
        GhostGestures.labels.entries.forEachIndexed { i,entry->menu.menu.add(0,i,i,entry.value) }
        menu.setOnMenuItemClickListener { item->
            GhostGestures.labels.keys.elementAtOrNull(item.itemId)?.let {perform(c,ghost,it)}
            true
        }
        menu.show();return true
    }
}

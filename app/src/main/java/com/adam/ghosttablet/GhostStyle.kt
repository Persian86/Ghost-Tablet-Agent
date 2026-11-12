package com.adam.ghosttablet
import android.content.Context
import android.view.View
import android.widget.PopupMenu
/** Per-app appearance controls only; no hands or changes to server/voice settings. */
internal object GhostStyle {
    private val hats=listOf("auto","none","witch_hat","santa_hat","party_hat","beanie")
    private val palettes=setOf("classic","pink","mint","glow")
    private fun prefs(c:Context)=c.getSharedPreferences("ghost_character",Context.MODE_PRIVATE)
    fun palette(c:Context)=prefs(c).getString("palette","classic").orEmpty().takeIf { it in palettes }?:"classic"
    fun accessory(c:Context,seasonal:String):String {
        val value=prefs(c).getString("hat","auto")?:"auto"
        return if(value in hats && value!="auto") value else seasonal
    }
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
        p.menu.add(0,30,30,"Ghost swoop & surprise")
        val mood=p.menu.addSubMenu("Movement temperament")
        listOf("Playful","Calm","Quiet").forEachIndexed { i,label -> mood.add(0,40+i,i,label).apply {isCheckable=true;isChecked=temperament(c)==label.lowercase()} }
        p.menu.add(0,50,50,"Build "+BuildConfig.VERSION_NAME+" · "+BuildConfig.REVISION.take(8)).isEnabled=false
        val outfit=p.menu.addSubMenu("Hat / seasonal accessory")
        listOf("Automatic seasonal","None","Witch hat","Christmas hat","Party hat","Beanie").forEachIndexed { i,label ->
            outfit.add(0,20+i,i,label).apply { isCheckable=true;isChecked=prefs(c).getString("hat","auto")==hats[i] }
        }
        p.setOnMenuItemClickListener { item ->
            if(item.itemId==30){
                if((anchor as? GhostFace)?.performSwoop()!=true)
                    android.widget.Toast.makeText(c,"Ghost needs to be idle and visible to swoop",android.widget.Toast.LENGTH_SHORT).show()
                return@setOnMenuItemClickListener true
            }
            val e=prefs(c).edit()
            when(item.itemId) { in 40..42 -> e.putString("temperament",listOf("playful","calm","quiet")[item.itemId-40]); in 0..3 -> e.putString("palette",keys[item.itemId]);10 -> e.putBoolean("wisp",!wisp(c));11 -> e.putBoolean("translucent",!translucent(c));12 -> e.putBoolean("glasses",!glasses(c));13 -> e.putBoolean("bowTie",!bowTie(c));in 20..25 -> e.putString("hat",hats[item.itemId-20]) }
            e.apply();revision++;true
        }
        p.show();return true
    }
}

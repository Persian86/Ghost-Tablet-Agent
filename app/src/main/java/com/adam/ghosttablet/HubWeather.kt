package com.adam.ghosttablet

import org.json.JSONObject

/**
 * The words and colours of Home's weather panel: the detail tiles under the sky, and the fire danger /
 * emergency lines at the bottom. Kept free of Android views so it can be unit tested.
 */
internal object HubWeather {
    data class Detail(val label:String,val value:String,val warn:Boolean=false)
    data class FireStatus(val rating:String="",val district:String="",val ban:Boolean=false,val homeKnown:Boolean=true,
                          val near:Int?=null,val km:Int=20,val top:String="",val topLevel:Int=0,val coversHome:Boolean=false)
    data class FireLine(val title:String,val detail:String,val fill:Int,val edge:Int,val text:Int,val shield:Boolean)

    fun details(feels:Int?,rain:Int?,windKmh:Int?,windDir:String?,humidity:Int?,uv:Int?,sunset:String?):List<Detail> = buildList {
        feels?.let {add(Detail("Feels like","$it°"))}
        rain?.let {add(Detail("Rain","$it%"))}
        windKmh?.let {add(Detail("Wind","$it km/h"+(windDir?.let {d->" $d"} ?: "")))}
        humidity?.let {add(Detail("Humidity","$it%"))}
        uv?.let {add(Detail("UV",uvWord(it),warn=it>=8))}
        clock12(sunset)?.let {add(Detail("Sunset",it))}
    }

    fun uvWord(uv:Int)=when {
        uv>=11->"$uv Extreme"
        uv>=8->"$uv Very high"
        uv>=6->"$uv High"
        uv>=3->"$uv Moderate"
        else->"$uv Low"
    }

    /** "20:21" → "8:21 pm". */
    fun clock12(hhmm:String?):String? {
        val m=Regex("""^(\d{1,2}):(\d{2})$""").find(hhmm?.trim() ?: return null) ?: return null
        val h=m.groupValues[1].toInt();if(h>23)return null
        return "${if(h%12==0)12 else h%12}:${m.groupValues[2]} ${if(h<12)"am" else "pm"}"
    }

    fun details(w:JSONObject,today:JSONObject?):List<Detail> {
        fun int(o:JSONObject?,k:String)=if(o!=null && o.has(k) && !o.isNull(k))o.optDouble(k).takeIf {it.isFinite()}?.let {Math.round(it).toInt()} else null
        return details(int(w,"feels"),int(today,"rain"),int(w,"wind_kmh"),w.optString("wind_dir").takeIf {it.isNotBlank()},
            int(w,"humidity"),int(w,"uv_max"),w.optString("sunset").takeIf {it.isNotBlank()})
    }

    // Australian Fire Danger Rating colours, as dark tints that suit the black theme.
    private val RATING=mapOf(
        "moderate" to Triple(0x2659C36A,0x6659C36A,0xFFB5EBC4.toInt()),
        "high" to Triple(0x29F2C94C,0x73F2C94C,0xFFF5DE8A.toInt()),
        "extreme" to Triple(0x2EF08C2E,0x8CF08C2E.toInt(),0xFFFFC98A.toInt()),
        "catastrophic" to Triple(0x40E5484D,0xB3E5484D.toInt(),0xFFFFB3B5.toInt()))
    private val CLEAR=Triple(0x1A5FD39A,0,0xFFCDEFDC.toInt())
    private val LEVEL=mapOf(3 to RATING.getValue("catastrophic"),2 to RATING.getValue("extreme"),1 to RATING.getValue("high"))

    fun fireLines(f:FireStatus?):List<FireLine> {
        if(f==null)return emptyList()
        val out=mutableListOf<FireLine>()
        val where=f.district.ifBlank {"your district"}
        if(f.rating.isNotBlank() || f.ban) {
            val (fill,edge,text)=if(f.ban)RATING.getValue("catastrophic") else RATING[f.rating.lowercase()] ?: RATING.getValue("high")
            out+=FireLine(if(f.rating.isNotBlank())"Fire danger: ${f.rating} · $where" else "Total Fire Ban · $where",
                if(f.ban)"Total Fire Ban today: no fires in the open" else "No total fire ban today",fill,edge,text,shield=false)
        }
        when {
            !f.homeKnown->out+=FireLine("Warnings near home","Set home's location on the server admin page",CLEAR.first,0,0xFFC8C8D0.toInt(),shield=false)
            f.near==null->Unit
            f.near==0->out+=FireLine("VicEmergency: no warnings within ${f.km} km of home","",CLEAR.first,CLEAR.second,CLEAR.third,shield=true)
            else-> {
                val (fill,edge,text)=if(f.coversHome)RATING.getValue("catastrophic") else LEVEL[f.topLevel] ?: RATING.getValue("extreme")
                out+=FireLine(f.top.ifBlank {"Emergency warning near home"},
                    "${f.near} near home within ${f.km} km · tap for details",fill,edge,text,shield=false)
            }
        }
        return out
    }

    fun fireStatus(f:JSONObject?):FireStatus? {
        f ?: return null
        return FireStatus(f.optString("rating"),f.optString("district"),f.optBoolean("total_fire_ban"),f.optBoolean("home_known",true),
            if(f.has("near"))f.optInt("near") else null,f.optDouble("radius_km",20.0).toInt(),f.optString("top"),f.optInt("top_level"),f.optBoolean("covers_home"))
    }

    /** The camera that is most likely the front doorbell. */
    fun doorbell(names:List<String>):String? {
        val clean=names.filter {it.isNotBlank()}
        val ranks=listOf("doorbell","front door","front","door","porch","entry")
        // "DOOR BELL", "door_bell" and "Doorbell" all count as the doorbell.
        fun squash(n:String)=n.lowercase().replace(Regex("[^a-z]"),"")
        for(word in ranks)clean.firstOrNull {it.lowercase().contains(word) || squash(it).contains(squash(word))}?.let {return it}
        return clean.firstOrNull()
    }
}

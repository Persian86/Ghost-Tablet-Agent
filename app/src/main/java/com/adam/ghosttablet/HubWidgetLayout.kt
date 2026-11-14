package com.adam.ghosttablet

internal object HubWidgetLayout {
    enum class Size { COMPACT,TALL,WIDE }
    data class Widget(val id:String,val size:Size,val enabled:Boolean=true)
    data class Placement(val widget:Widget,val column:Int,val row:Int,val columns:Int,val rows:Int)
    val titles=linkedMapOf("weather" to "Clock & weather","today" to "Today","news" to "News highlights","notes" to "Notes","shopping" to "Shopping")
    val defaults=titles.keys.map {Widget(it,if(it=="weather" || it=="news")Size.TALL else Size.COMPACT)}
    fun restore(saved:String?):List<Widget> {
        if(saved==null)return defaults
        val parsed=saved.split(';').mapNotNull {entry ->
            val p=entry.split(':');val base=defaults.firstOrNull {it.id==p[0]} ?: return@mapNotNull null
            if(p.size!=3)return@mapNotNull null
            Widget(base.id,Size.values().firstOrNull {it.name==p[1]} ?: base.size,p[2]=="1")
        }.distinctBy {it.id}
        return parsed+defaults.filter {base->parsed.none {it.id==base.id}}
    }
    fun save(widgets:List<Widget>)=widgets.joinToString(";"){"${it.id}:${it.size.name}:${if(it.enabled)1 else 0}"}
    data class Bounds(val widget:Widget,val left:Int,val top:Int,val right:Int,val bottom:Int)
    /** Fill the real viewport. Small groups get side-by-side full-height tiles. */
    fun arrange(widgets:List<Widget>,width:Int,height:Int):List<Bounds> {
        require(width>=0 && height>=0)
        val active=widgets.filter {it.enabled}
        if(active.isEmpty())return emptyList()
        val lanes=mutableListOf<MutableList<Widget>>()
        if(active.size<=3)active.forEach {lanes+=mutableListOf(it)}
        else {
            val compact=active.filter {it.size==Size.COMPACT && it.id!="weather"}
            val compactLanes=(compact.size+2)/3
            val groupSize=if(compactLanes==0)1 else (compact.size+compactLanes-1)/compactLanes
            val groups=compact.chunked(groupSize)
            val visited=mutableSetOf<String>()
            active.forEach {w->
                if(w.id !in visited) {
                    val group=if(w.size==Size.COMPACT && w.id!="weather")groups.first {g->g.any {it.id==w.id}} else listOf(w)
                    lanes+=group.toMutableList();visited+=group.map {it.id}
                }
            }
        }
        val weights=lanes.map {lane->if(lane.size==1 && lane[0].size==Size.WIDE)2 else 1}
        val total=weights.sum();var used=0
        return lanes.flatMapIndexed {i,lane->
            val left=width*used/total;used+=weights[i];val right=width*used/total
            lane.mapIndexed {row,w->Bounds(w,left,height*row/lane.size,right,height*(row+1)/lane.size)}
        }
    }
}

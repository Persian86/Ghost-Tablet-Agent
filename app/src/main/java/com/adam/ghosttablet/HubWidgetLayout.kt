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
    fun place(widgets:List<Widget>,columns:Int):List<Placement> {
        require(columns>0)
        val occupied=mutableSetOf<Pair<Int,Int>>()
        return widgets.filter {it.enabled}.map {widget ->
            val span=if(widget.size==Size.WIDE)minOf(2,columns) else 1
            val rows=when(widget.size){Size.COMPACT->if(widget.id=="weather")2 else 1;Size.TALL,Size.WIDE->3}
            var row=0;var col=0
            while(true) {
                if(col+span<=columns && (row until row+rows).all {y->(col until col+span).all {x->x to y !in occupied}})break
                col++;if(col>=columns){col=0;row++}
            }
            for(y in row until row+rows)for(x in col until col+span)occupied+=x to y
            Placement(widget,col,row,span,rows)
        }
    }
}

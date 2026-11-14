package com.adam.ghosttablet

import android.content.Context
import android.view.View
import android.view.ViewGroup

internal class HubWidgetGrid(context:Context,private val cards:Map<String,View>):ViewGroup(context) {
    private var widgets=HubWidgetLayout.defaults
    private var placements=emptyList<HubWidgetLayout.Placement>()
    private var cell=1;private var rowHeight=1
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
    fun update(value:List<HubWidgetLayout.Widget>) {
        if(widgets==value && childCount>0)return
        widgets=value;removeAllViews()
        widgets.filter {it.enabled}.forEach {w->cards[w.id]?.let {card->(card.parent as? ViewGroup)?.removeView(card);addView(card)}}
        requestLayout()
    }
    override fun onMeasure(widthSpec:Int,heightSpec:Int) {
        val width=MeasureSpec.getSize(widthSpec)
        val columns=if(width>=dp(840))3 else if(width>=dp(520))2 else 1
        cell=(width/columns).coerceAtLeast(1)
        rowHeight=dp(((resources.configuration.screenHeightDp-90)/3).coerceIn(160,280))
        placements=HubWidgetLayout.place(widgets,columns)
        for(p in placements)cards[p.widget.id]?.measure(MeasureSpec.makeMeasureSpec((p.columns*cell-dp(10)).coerceAtLeast(1),MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec((p.rows*rowHeight-dp(10)).coerceAtLeast(1),MeasureSpec.EXACTLY))
        val rows=maxOf(3,placements.maxOfOrNull {it.row+it.rows} ?: 0)
        setMeasuredDimension(width,resolveSize(rows*rowHeight,heightSpec))
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        for(p in placements)cards[p.widget.id]?.let {v->val x=p.column*cell+dp(5);val y=p.row*rowHeight+dp(5);v.layout(x,y,x+v.measuredWidth,y+v.measuredHeight)}
    }
}

internal object HubWidgetSettings {
    private fun prefs(c:Context)=c.getSharedPreferences("ghost_hub_widgets",Context.MODE_PRIVATE)
    fun widgets(c:Context)=HubWidgetLayout.restore(prefs(c).getString("layout",null))
    fun seconds(c:Context)=prefs(c).getInt("return_seconds",60).takeIf {it in listOf(0,30,60,120,300)} ?: 60
    fun ghostDp(c:Context)=prefs(c).getInt("ghost_dp",124).takeIf {it in listOf(96,124,156,188,216)} ?: 124
    fun save(c:Context,value:List<HubWidgetLayout.Widget>,seconds:Int,ghost:Int=ghostDp(c)) {prefs(c).edit().putString("layout",HubWidgetLayout.save(value)).putInt("return_seconds",seconds).putInt("ghost_dp",ghost).apply()}
}

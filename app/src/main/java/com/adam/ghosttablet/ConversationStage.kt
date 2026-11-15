package com.adam.ghosttablet

import android.content.Context
import android.view.View
import android.view.ViewGroup

/** Measures the single avatar viewport and its optional card without recreating either. */
internal class ConversationStage(context:Context,private val viewport:View,private val card:HubResponseCard,private val attentionChanged:(Boolean)->Unit={}):ViewGroup(context) {
    private var plan=ConversationLayout.Plan(false,0,0,0,false)
    private var lastPlacement=0
    val sideBySide:Boolean get()=plan.side
    init {addView(viewport);addView(card)}
    override fun onMeasure(widthSpec:Int,heightSpec:Int) {
        val w=MeasureSpec.getSize(widthSpec);val h=MeasureSpec.getSize(heightSpec)
        val density=resources.displayMetrics.density
        plan=ConversationLayout.plan((w/density).toInt(),(h/density).toInt(),card.visibility==VISIBLE,resources.configuration.fontScale)
        fun px(v:Int)=(v*density).toInt()
        card.setCompact(plan.compact)
        val cw=px(plan.cardWidth).coerceAtMost(w);val ch=px(plan.cardHeight).coerceAtMost(h);val gap=px(plan.gap)
        val vw=if(plan.side)(w-cw-gap).coerceAtLeast(0) else w
        val vh=if(plan.side)h else (h-ch-gap).coerceAtLeast(0)
        viewport.measure(MeasureSpec.makeMeasureSpec(vw,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(vh,MeasureSpec.EXACTLY))
        if(card.visibility!=GONE)card.measure(MeasureSpec.makeMeasureSpec(cw,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(ch,MeasureSpec.EXACTLY))
        setMeasuredDimension(w,h)
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        viewport.layout(0,0,viewport.measuredWidth,viewport.measuredHeight)
        if(card.visibility!=GONE) {
            val gap=(plan.gap*resources.displayMetrics.density).toInt()
            val x=if(plan.side)viewport.measuredWidth+gap else 0
            val y=if(plan.side)0 else viewport.measuredHeight+gap
            card.layout(x,y,x+card.measuredWidth,y+card.measuredHeight)
        }
        val placement=if(card.visibility!=GONE)if(plan.side)2 else 1 else 0
        if(placement!=lastPlacement){lastPlacement=placement;if(placement!=0)attentionChanged(plan.side)}
    }
    override fun generateDefaultLayoutParams()=LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT)
}

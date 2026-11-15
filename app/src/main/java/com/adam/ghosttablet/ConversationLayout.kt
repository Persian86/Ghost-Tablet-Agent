package com.adam.ghosttablet

/** Dimensions are dp after captions and controls have taken their measured space. */
internal object ConversationLayout {
    data class Plan(val side:Boolean,val cardWidth:Int,val cardHeight:Int,val gap:Int,val compact:Boolean)
    fun plan(width:Int,height:Int,hasCard:Boolean,fontScale:Float=1f):Plan {
        val w=width.coerceAtLeast(0);val h=height.coerceAtLeast(0)
        if(!hasCard || w==0 || h==0)return Plan(false,0,0,0,false)
        val font=if(fontScale.isFinite())fontScale.coerceIn(1f,2f) else 1f
        val gap=minOf(16,h/12)
        val minimumCard=(240*font).toInt().coerceAtMost(360)
        val side=w>=720 && w>h && h>=180 && w>=minimumCard+280+gap
        if(side) {
            val card=(w*.30f).toInt().coerceIn(minimumCard,360).coerceAtMost(w-280-gap)
            return Plan(true,card,h,gap,h<(260*font).toInt())
        }
        val minimumGhost=(190*font).toInt().coerceAtMost(280)
        val compact=h<minimumGhost+180+gap
        val desired=if(compact)(64*font).toInt() else (h*.30f).toInt().coerceIn(160,230)
        val card=desired.coerceAtMost((h-gap-96).coerceAtLeast(0))
        return Plan(false,w,card,if(card>0)gap else 0,compact)
    }
    fun captionLines(height:Int,fontScale:Float)=if(height<500 || fontScale>=1.3f)1 else 2
}

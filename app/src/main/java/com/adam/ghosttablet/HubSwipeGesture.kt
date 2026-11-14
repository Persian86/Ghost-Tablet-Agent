package com.adam.ghosttablet

/** Interactive plans/cameras own central drags. Page navigation starts at an edge. */
internal object HubSwipeRegion {
    fun page(interactive:Boolean,x:Float,width:Float,edge:Float):Boolean =
        !interactive || (width>edge*2 && (x<=edge || x>=width-edge))
    fun navigation(interactive:Boolean,y:Float,edge:Float,normal:Float):Boolean =
        y<=if(interactive)edge else normal
}

/** One-finger directional gestures; vertical reading and small taps remain untouched. */
internal class HubSwipeGesture(private val threshold:Float,private val horizontal:Boolean) {
    private var x=0f;private var y=0f;private var eligible=false
    var consuming=false;private set
    fun down(px:Float,py:Float,allowed:Boolean) {x=px;y=py;eligible=allowed;consuming=false}
    fun move(px:Float,py:Float,pointers:Int):Int {
        if(consuming)return 0
        if(pointers!=1){eligible=false;return 0}
        if(!eligible)return 0
        val main=if(horizontal)px-x else py-y
        val cross=if(horizontal)py-y else px-x
        if(kotlin.math.abs(cross)>threshold && kotlin.math.abs(cross)>kotlin.math.abs(main)){eligible=false;return 0}
        if(kotlin.math.abs(main)<threshold || kotlin.math.abs(main)<kotlin.math.abs(cross)*1.5f || (!horizontal && main<0))return 0
        eligible=false;consuming=true;return if(main<0)-1 else 1
    }
    fun end():Boolean {val used=consuming;eligible=false;consuming=false;return used}
}

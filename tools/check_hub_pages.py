"""Exercise the real avatar viewport method with JVM geometry substitutes.

This verifies layout arithmetic and page changes, not Android rendering.
"""
import argparse
from pathlib import Path

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--output',type=Path,required=True)
args=parser.parse_args()
root=Path(__file__).resolve().parents[1]
source=(root/'app/src/main/java/com/adam/ghosttablet/HubPages.kt').read_text(encoding='utf-8')
start=source.index('    override fun onLayout(')
end=source.index('{',start)+1
depth=1
while depth:
    if source[end]=='{':depth+=1
    elif source[end]=='}':depth-=1
    end+=1
method=source[start:end]
assert source.count('addView(ghost,')==1,'Only one live avatar may be attached'
assert source.count('removeView(ghost)')==1,'Page changes must resize rather than detach Ghost'
assert 'removeView' not in method
code='''package com.adam.ghosttablet.pagelayout
import com.adam.ghosttablet.HubNavigation
import org.junit.Assert.*
import org.junit.Test
private class Rect(var left:Int,var top:Int,var right:Int,var bottom:Int) {
    fun width()=right-left;fun height()=bottom-top
}
private class View(val x:Int=0,val y:Int=0,val width:Int=0,val height:Int=0) {
    companion object {const val VISIBLE=0;const val GONE=8}
    object MeasureSpec {const val EXACTLY=1;fun makeMeasureSpec(size:Int,mode:Int)=size}
}
private object Gravity {const val TOP=1;const val LEFT=2}
private class LayoutParams(var width:Int,var height:Int) {var leftMargin=0;var topMargin=0;var gravity=0}
private class Avatar {
    var visibility=View.VISIBLE
    var layoutParams:Any=LayoutParams(1,1)
    val parent="page-shell";var measured=0 to 0;var bounds=listOf<Int>()
    fun measure(w:Int,h:Int){measured=w to h}
    fun layout(l:Int,t:Int,r:Int,b:Int){bounds=listOf(l,t,r,b)}
}
private open class Base {
    open fun onLayout(changed:Boolean,left:Int,top:Int,right:Int,bottom:Int){}
}
private class Layout(val viewport:View,val dock:View,val homeGhost:View?=null,val ghostPage:View?=null):Base() {
    val navigation=HubNavigation();val ghost=Avatar()
    fun attachedToPages(view:View?)=view!=null
    fun offsetDescendantRectToMyCoords(target:View,bounds:Rect) {
        bounds.left+=target.x;bounds.right+=target.x;bounds.top+=target.y;bounds.bottom+=target.y
    }
__METHOD__
}
class HubPageLayoutTest {
    @Test fun hisOwnGalaxyPageHasNoClassicGhostOnTop() {
        val layout=Layout(View(0,0,700,600),View(0,600,144,144),null,View(0,0,700,600))
        layout.navigation.select(HubNavigation.Page.GHOST);layout.onLayout(true,0,0,800,800);assertEquals(View.GONE,layout.ghost.visibility)
    }
    @Test fun hiddenWeatherDoesNotLeaveAnOrphanAvatarOnHome() {
        val viewport=View(0,0,700,600);val dock=View(0,600,144,144)
        val layout=Layout(viewport,dock,null)
        layout.onLayout(true,0,0,800,800);assertEquals(View.GONE,layout.ghost.visibility)
        layout.navigation.select(HubNavigation.Page.GHOST);layout.onLayout(true,0,0,800,800)
        assertEquals(View.VISIBLE,layout.ghost.visibility);assertEquals(700 to 600,layout.ghost.measured)
    }

    @Test fun theGalaxyScreenHasAGhostOfItsOwn() {
        val layout=Layout(View(0,0,700,600),View(0,600,144,144),null);layout.navigation.galaxy=true          // the classic Home isn't there
        for(page in listOf(HubNavigation.Page.HOME,HubNavigation.Page.DOOR)) {
            layout.navigation.select(page);layout.onLayout(true,0,0,800,800);assertEquals(View.GONE,layout.ghost.visibility)
        }
    }

    @Test fun portraitLandscapeAndRepeatedPageChangesKeepOneUnclippedAvatar() {
        for((w,h) in listOf(1200 to 800,800 to 1200,1920 to 1080,600 to 960)) {
            val viewport=View(16,48,w-32,h-200);val dock=View(24,h-200,144,144)
            val home=View(28,72,124,140);val layout=Layout(viewport,dock,home)
            repeat(6) {
                for(page in layout.navigation.ring+HubNavigation.Page.SECURITY) {
                    layout.navigation.select(page);layout.onLayout(true,0,0,w,h)
                    val expected=when(page){HubNavigation.Page.GHOST->viewport;HubNavigation.Page.HOME->home;else->dock}
                    assertEquals(expected.width to expected.height,layout.ghost.measured)
                    assertEquals(listOf(expected.x,expected.y,expected.x+expected.width,expected.y+expected.height),layout.ghost.bounds)
                    val placement=layout.ghost.layoutParams as LayoutParams
                    assertEquals(expected.width,placement.width);assertEquals(expected.height,placement.height)
                    assertEquals(expected.x,placement.leftMargin);assertEquals(expected.y,placement.topMargin)
                    assertEquals("page-shell",layout.ghost.parent)
                }
            }
        }
    }
}
'''.replace('__METHOD__',method)
# Also exercise the real permission callback: a presence permission grant is
# different from an explicit request to send the live camera to Ghost.
activity=(root/'app/src/main/java/com/adam/ghosttablet/MainActivity.kt').read_text(encoding='utf-8')
start=activity.index('private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->')
start=activity.index('{ ok ->',start)+len('{ ok ->')
end=start;depth=1
while depth:
    if activity[end]=='{':depth+=1
    elif activity[end]=='}':depth-=1
    end+=1
callback=activity[start:end-1]
code+="""
private class Settings { fun refresh(){} }
private class PermissionFlow {
    var settingsPage:Settings?=Settings()
    var cameraVisionPending=false;var cameraFrontPending=false;var previews=0
    fun setCamera(on:Boolean,front:Boolean){previews++}
    fun toast(message:String){}
    fun result(ok:Boolean) { __CALLBACK__ }
}
class HubCameraPermissionTest {
    @Test fun presenceOrGeneralCameraPermissionDoesNotStartAVoicePreview() {
        val flow=PermissionFlow();flow.result(true);assertEquals(0,flow.previews)
        flow.result(true);assertEquals(0,flow.previews)
    }
    @Test fun explicitPreviewRunsOnceAndDeniedIntentDoesNotLeakIntoPresence() {
        val flow=PermissionFlow();flow.cameraVisionPending=true;flow.result(true)
        assertEquals(1,flow.previews);flow.result(true);assertEquals(1,flow.previews)
        flow.cameraVisionPending=true;flow.result(false);flow.result(true)
        assertEquals(1,flow.previews);assertFalse(flow.cameraVisionPending)
    }
}
""".replace('__CALLBACK__',callback)
args.output.parent.mkdir(parents=True,exist_ok=True)
args.output.write_text(code,encoding='utf-8',newline='\n')
print('Generated regression from actual HubPages avatar layout method')

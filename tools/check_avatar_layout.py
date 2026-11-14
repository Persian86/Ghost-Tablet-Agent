"""Extract the real layer-layout method for a JVM lifecycle-order regression.

Generate with --output LayoutCheck.kt, compile with kotlinc -include-runtime,
and run the resulting jar. This verifies layout logic, not Android rendering.
"""
from pathlib import Path
import argparse
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--source',type=Path,default=Path(__file__).resolve().parents[1]/'app/src/main/java/com/adam/ghosttablet/GhostFace.kt')
p.add_argument('--output',type=Path,required=True)
p.add_argument('--junit',action='store_true',help='Generate a JUnit wrapper for the Android unit-test task')
a=p.parse_args();s=a.source.read_text(encoding='utf-8')
assert 'LegacyGhostFace' not in s, 'The retired orb must not be attached at any size'
assert 'loadingGhost.visibility=View.VISIBLE' in s[s.index('    init {'):s.index('    override fun onSizeChanged')]
assert 'loadingGhost.visibility=if(loading || !large) View.VISIBLE else View.INVISIBLE' in s
start=s.index('    override fun onLayout(')
i=s.index('{',start)+1;depth=1
while depth:
    if s[i]=='{':depth+=1
    elif s[i]=='}':depth-=1
    i+=1
method=s[start:i]
start=s.index('    private fun updatePlaceholder(')
i=s.index('{',start)+1;depth=1
while depth:
    if s[i]=='{':depth+=1
    elif s[i]=='}':depth-=1
    i+=1
presentation=s[start:i].replace('private fun','fun',1)
code=r'''
object View { const val VISIBLE=0;const val INVISIBLE=4; object MeasureSpec {
 const val EXACTLY=1073741824
 fun makeMeasureSpec(value:Int,mode:Int)=value or mode
} }
class Child {
 var visibility=View.VISIBLE
 fun bringToFront(){}
 var measuredWidth=0;var measuredHeight=0
 var width=0;var height=0
 fun measure(w:Int,h:Int){measuredWidth=w and 0x3fffffff;measuredHeight=h and 0x3fffffff}
 fun layout(l:Int,t:Int,r:Int,b:Int){width=r-l;height=b-t}
}
open class Parent {
 val children=mutableListOf<Child>()
 val childCount:Int get()=children.size
 fun getChildAt(i:Int)=children[i]
 open fun onLayout(changed:Boolean,left:Int,top:Int,right:Int,bottom:Int){}
}
class GhostFace:Parent() {
 var width=0;var height=0
 class Density {val density=1f}
 class Resources {val displayMetrics=Density()}
 val resources=Resources()
 val loadingGhost=Child()
 var renderReady=false;var failed=false;var surface:Child?=null
 var renderingUpdates=0
 fun updateRendering(){renderingUpdates++}
 fun updatePreview(large:Boolean){}
'''+method+'\n'+presentation+r'''
}
fun main() {
 val face=GhostFace()
 val preview=Child();face.children+=preview
 // The hidden preview was not measured, and the 3D child arrived after measure.
 val texture=Child();face.children+=texture
 face.onLayout(true,0,0,320,320)
 for(child in face.children) {
  check(child.measuredWidth==320 && child.measuredHeight==320)
  check(child.width==320 && child.height==320)
 }
 face.onLayout(true,0,0,170,170)
 for(child in face.children) check(child.width==170 && child.measuredWidth==170)
 // Same-size reattachment must repair any newly inserted zero-size layer too.
 val replacement=Child();face.children+=replacement
 face.onLayout(false,0,0,170,170)
 check(replacement.width==170 && replacement.height==170)
 check(face.renderingUpdates==3)
 // Modern preview starts visible, including the Home shortcut below 120dp.
 check(face.loadingGhost.visibility==View.VISIBLE)
 face.width=58;face.height=58;face.updatePlaceholder()
 check(face.loadingGhost.visibility==View.VISIBLE)
 // A large avatar keeps the preview until an actual character frame verifies.
 face.width=320;face.height=320;face.surface=Child();face.updatePlaceholder()
 check(face.loadingGhost.visibility==View.VISIBLE)
 face.renderReady=true;face.updatePlaceholder()
 check(face.loadingGhost.visibility==View.INVISIBLE)
 // Recreation and failure must show the same modern preview, never an orb.
 face.renderReady=false;face.updatePlaceholder()
 check(face.loadingGhost.visibility==View.VISIBLE)
 face.renderReady=true;face.failed=true;face.updatePlaceholder()
 check(face.loadingGhost.visibility==View.VISIBLE)
 face.failed=false;face.width=58;face.height=58;face.updatePlaceholder()
 check(face.loadingGhost.visibility==View.VISIBLE)
 println("PASS: compact/initial/verified/recreated/failed avatar presentation and layer resizing")
}
'''
if a.junit:
    code='package com.adam.ghosttablet.layercheck\n'+code+'\nclass GhostAvatarLayerTest { @org.junit.Test fun layersAndPresentation() { main() } }\n'
a.output.parent.mkdir(parents=True,exist_ok=True)
a.output.write_text(code,encoding='utf-8')



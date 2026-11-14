"""Run the actual news render guard across an Android-style view rebind."""
import argparse
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--output", type=Path, required=True)
args = parser.parse_args()
root = Path(__file__).resolve().parents[1]
source = (root / "app/src/main/java/com/adam/ghosttablet/HubActivity.kt").read_text(encoding="utf-8")
start = source.index("    private fun renderNews(")
end = source.index("        for(i in", start)
guard = source[start:end].replace("private fun", "fun", 1) + "    }\n"
code = '''package com.adam.ghosttablet.dashboardcheck
import org.junit.Assert.*
import org.junit.Test
private object Ui {const val TEXT2=1}
private class JSONArray(val value:String="[]") {
    fun length()=if(value=="[]")0 else 1
    override fun toString()=value
}
private class Panel {
    var tag:Any?=null;val children=mutableListOf("Loading headlines…");var clears=0
    fun removeAllViews(){children.clear();clears++}
    fun addView(text:String){children+=text}
}
private class Screen {
    var news=Panel();var lastNewsJson=""
    private fun tv(text:String,size:Float,color:Int)=text
__GUARD__
}
class DashboardNewsRefreshTest {
    @Test fun cachedEmptyHeadlinesRenderAfterRotationRecreatesThePanel() {
        val screen=Screen();val payload=JSONArray()
        screen.renderNews(payload)
        assertFalse(screen.news.children.any {it.startsWith("Loading")})
        screen.news=Panel() // configuration rebuild retains the Activity/data, creates new views
        screen.renderNews(payload)
        assertFalse("New panel must not stay Loading",screen.news.children.any {it.startsWith("Loading")})
        assertEquals(1,screen.news.clears)
    }
    @Test fun sameLivePanelKeepsItsRowsButNewPanelAcceptsTheSamePayload() {
        val screen=Screen();val payload=JSONArray("[{headline}]")
        screen.renderNews(payload);screen.renderNews(payload)
        assertEquals(1,screen.news.clears)
        screen.news=Panel();screen.renderNews(payload)
        assertEquals(1,screen.news.clears)
        assertFalse(screen.news.children.any {it.startsWith("Loading")})
    }
}
'''.replace("__GUARD__", guard)
args.output.parent.mkdir(parents=True, exist_ok=True)
args.output.write_text(code, encoding="utf-8", newline="\n")
print("Generated actual news rebind/cache regression")

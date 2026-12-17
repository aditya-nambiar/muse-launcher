package dev.muse.home

import java.io.File

class RulesTest {
    @org.junit.Test fun homeRulesAndIconAssets() {
        val five = listOf("a","b","c","d","e")
        check(toggle(five,"f",5) == five)
        check(toggle(toggle(five,"a",5),"f",5) == listOf("b","c","d","e","f"))
        check(toggle(five,"f",Int.MAX_VALUE).size == 6)
        check(matches("Samsung Wallet"," PAY "))
        check(!matches("Phone","pay"))
        check(drawerSwipe(564f,844f,26f,1f,-75f))
        check(!drawerSwipe(823f,844f,26f,1f,-100f))
        check(!drawerSwipe(804f,844f,26f,1f,-100f))
        check(!drawerSwipe(792f,844f,68f,0f,-90f))
        check(!drawerSwipe(564f,844f,26f,120f,-75f))
        check(!drawerSwipe(564f,844f,26f,0f,75f))
        check(validSpace("https://example.com/spaces/demo"))
        for (s in listOf("http://example.com","file:///data","intent:foo","javascript:alert(1)","https://a@b.com"))
            check(!validSpace(s))
        val base = File("../../app/ui/src/main/assets")
        val icons = File(base,"muse_icons.tsv").readLines().map {
            val (key,label,tags) = it.split('\t')
            check(File(base,"muse/$key.png").length() > 0)
            Glyph(key,label,tags)
        }
        check(icons.size == 72)
        check(icons.search("gym").any { it.key == "Dumbbell" })
        check(icons.search("money").isNotEmpty())
        println("Home rules and icon checks passed.")
    }

    @org.junit.Test fun useOnlyUnambiguousPinnedSpaces() {
        val first = SpaceTarget("a","Daily","Daily Dashboard")
        val second = SpaceTarget("b","Daily","Daily Review")
        val both = listOf(first,second)
        check(matchPinnedSpace("Daily",null,both) == null)
        check(matchPinnedSpace("daily dashboard",null,both) == "a")
        check(matchPinnedSpace("Renamed","a",both) == "a")
        check(matchPinnedSpace("Daily Review","missing",both) == null)
        check(matchPinnedSpace("Daily Review","",both) == null)
        check(matchPinnedSpace("Unrelated",null,both) == null)
    }
}

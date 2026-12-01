package com.backscreen.wallpaper.character

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterSearchTest {
    private val models = listOf(
        model("KY01", "凯伊", "Kei", "默认", "Default", aliases = listOf("柯伊")),
        model("YK01", "优香", "Yuuka", "默认", "Default"),
        model("YK03", "优香", "Yuuka", "体操服", "Sportswear", outfits = listOf("体操", "运动服", "Track")),
        model("MM02", "桃", "Momoi", "女仆", "Maid"),
        model("TK01", "时", "Toki", "默认", "Default", outfits = listOf("女仆", "Maid")),
    )
    private val search = CharacterSearch(models) { value ->
        when (value) {
            "凯伊", "凯依" -> "kai yi"
            "柯伊" -> "ke yi"
            "优香" -> "you xiang"
            "体操服" -> "ti cao fu"
            "运动服" -> "yun dong fu"
            "女仆tok" -> "nu pu tok"
            "女仆" -> "nu pu"
            "桃" -> "tao"
            else -> value
        }
    }

    @Test
    fun namesAndOutfitsWorkInBothOrdersAcrossScripts() {
        assertEquals("YK03", search.find("体操优香").first().id)
        assertEquals("YK03", search.find("优香运动服").first().id)
        assertEquals("YK03", search.find("yuuka track").first().id)
        assertEquals("TK01", search.find("女仆tok").first().id)
    }

    @Test
    fun recognizesInitialsAliasesAndMisspellings() {
        assertEquals("KY01", search.find("凯依").first().id)
        assertEquals("KY01", search.find("柯伊").first().id)
        assertEquals("KY01", search.find("ＫＹ０１").first().id)
        assertEquals("YK01", search.find("yuuak").first().id)
        assertEquals("YK01", search.find("yx").first().id)
    }

    @Test
    fun blankShowsCatalogAndUnrelatedQueriesStayEmpty() {
        assertEquals(models, search.find(" "))
        assertTrue(search.find("zzzzzzz").isEmpty())
    }

    private fun model(
        id: String, name: String, english: String, variantZh: String, variant: String,
        aliases: List<String> = emptyList(), outfits: List<String> = emptyList(),
    ) = CharacterModel(id, name, english, variant, variantZh, "unused.glb", 100, "", "", aliases, outfits)
}

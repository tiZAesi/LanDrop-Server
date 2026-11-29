package com.tizaesi.landropserver

/** 可选的主题色。`auto` 表示跟随系统（Android 12+ 使用壁纸取色）。 */
object Accents {

    class Item(
        val id: String,
        val label: String,
        val colorRes: Int,
        val overlayRes: Int,
        val hex: String
    )

    val items: List<Item> = listOf(
        Item("auto", "跟随系统", R.color.accent_teal, 0, "#00696D"),
        Item("teal", "青绿", R.color.accent_teal, R.style.ThemeOverlay_LanDrop_Teal, "#00696D"),
        Item("blue", "靛蓝", R.color.accent_blue, R.style.ThemeOverlay_LanDrop_Blue, "#0B57D0"),
        Item("violet", "紫罗兰", R.color.accent_violet, R.style.ThemeOverlay_LanDrop_Violet, "#6750A4"),
        Item("green", "松绿", R.color.accent_green, R.style.ThemeOverlay_LanDrop_Green, "#2F6B2F"),
        Item("amber", "琥珀", R.color.accent_amber, R.style.ThemeOverlay_LanDrop_Amber, "#8B5000"),
        Item("rose", "玫瑰", R.color.accent_rose, R.style.ThemeOverlay_LanDrop_Rose, "#984061")
    )

    fun find(id: String): Item = items.firstOrNull { it.id == id } ?: items.first()

    fun current(): Item = find(Prefs.accent)

    /** 0 表示不覆盖（跟随系统）。 */
    fun overlayFor(id: String): Int = find(id).overlayRes

    fun hex(id: String): String = find(id).hex

    fun isAuto(): Boolean = Prefs.accent == "auto"
}

package dev.bot.ineffa.voltear

/** 界面侧的数据快照。协议层回调在后台线程，统一 post 到主线程再更新。 */
class UiState(
    val status: String = "",
    val fixed: PbProtocol.FixedInfo? = null,
    val dynamic: PbProtocol.DynamicInfo? = null,
    val cells: IntArray = IntArray(0),
    val raw: Map<Int, String> = emptyMap()
) {
    companion object {
        private val NAMES = mapOf(
            0x2140 to "LPB150N", 0x2150 to "WPB100LS", 0x2141 to "LPB200NS", 0x2142 to "PB200NS",
            0x2151 to "WPB050S", 0x2102 to "LRPB200P", 0x2146 to "PB200SE", 0x2147 to "WPB100PS",
            0x2144 to "LPB100M", 0x2145 to "LPB200M", 0x2160 to "PB100N", 0x2143 to "LPB200L",
            0x2120 to "LPB200NCS", 0x2103 to "PB200UNS", 0x2121 to "LPB200-JD"
        )

        fun modelOf(productId: Int): String = NAMES[productId] ?: ""
    }
}

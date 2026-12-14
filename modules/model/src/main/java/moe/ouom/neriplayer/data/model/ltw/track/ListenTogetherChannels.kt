package moe.ouom.neriplayer.data.model.ltw.track

object ListenTogetherChannels {
    const val NETEASE = "netease"
    const val BILIBILI = "bilibili"
    const val YOUTUBE_MUSIC = "youtubeMusic"
    const val LOCAL = "local"

    // 免登录搜索平台（取流走 LX 音源或账号直连，播放语义同 LX）
    const val QQ_MUSIC = "qq"
    const val KUGOU = "kugou"
    const val KUWO = "kw"
    const val MIGU = "mg"
    const val QISHUI = "qishui"

    /** 平台搜索频道：流经 LX/账号直连，一起听按 LX 语义处理音质与白名单 */
    val PLATFORM_SEARCH_CHANNELS = setOf(QQ_MUSIC, KUGOU, KUWO, MIGU, QISHUI)
}

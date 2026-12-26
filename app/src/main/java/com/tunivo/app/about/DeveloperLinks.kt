package com.tunivo.app.about

/** One place for every developer, brand and website link so the popup, About screen and tests agree. */
object DeveloperLinks {
    const val WEBSITE = "https://tunivo.aynam.in"
    const val PRIVACY_POLICY_URL = "https://tunivo.aynam.in/privacy"
    const val MADE_WITH_LOVE = "Created with love by Amphitter"
    const val DEVELOPER_ROLE = "Developer & Creator of Tunivo"
    const val DEVELOPED_UNDER = "Built independently with passion for music and technology"

    enum class Network { INSTAGRAM, YOUTUBE, X, GITHUB }

    data class Social(val network: Network, val label: String, val handle: String, val url: String)

    val socials: List<Social> = listOf(
        Social(Network.INSTAGRAM, "Instagram", "@amp.hitter", "https://www.instagram.com/amp.hitter"),
        Social(Network.YOUTUBE, "YouTube", "@devanshlags", "https://www.youtube.com/@devanshlags"),
        Social(Network.X, "X", "@amphitter", "https://x.com/amphitter"),
        Social(Network.GITHUB, "GitHub", "amphitter", "https://github.com/amphitter"),
    )
}

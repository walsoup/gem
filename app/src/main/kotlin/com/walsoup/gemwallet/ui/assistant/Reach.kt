package com.walsoup.gemwallet.ui.assistant

import com.walsoup.gemwallet.BuildConfig
import com.walsoup.gemwallet.data.AiMode
import com.walsoup.gemwallet.data.Prefs

/** The name of whoever would get an unanswered question, or null when nothing leaves the phone. */
fun assistantReach(prefs: Prefs, hasKey: Boolean, proxy: String = BuildConfig.AI_PROXY_URL): String? = when (prefs.aiMode) {
    AiMode.Included -> if (proxy.isNotBlank()) "Gem's AI service" else null
    AiMode.Own -> if (hasKey && prefs.aiUrl.isNotBlank() && prefs.aiModel.isNotBlank()) "your ${prefs.aiProvider.label} endpoint" else null
    AiMode.Off -> null
}

package com.walsoup.gemwallet

import com.walsoup.gemwallet.ai.AiException
import com.walsoup.gemwallet.ai.Endpoint
import com.walsoup.gemwallet.ai.Llm
import com.walsoup.gemwallet.ai.Proof
import com.walsoup.gemwallet.ai.Provider
import com.walsoup.gemwallet.ai.Turn
import com.walsoup.gemwallet.data.AiMode
import com.walsoup.gemwallet.data.Prefs
import com.walsoup.gemwallet.ui.assistant.assistantReach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LlmTest {
    private lateinit var sent: Request

    private fun answering(body: String, code: Int = 200) = Llm(
        OkHttpClient.Builder().addInterceptor { chain ->
            sent = chain.request()
            Response.Builder().request(sent).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(body.toResponseBody("text/event-stream".toMediaType())).build()
        }.build()
    )

    private fun Llm.answer(to: Endpoint) = runBlocking { ask(to, "brief", listOf(Turn(true, "hi"))).toList().joinToString("") }

    private fun own(provider: Provider) = Endpoint.Own(provider, provider.defaultUrl + "/", "model-x", "key")

    @Test fun openAi() {
        val llm = answering("data: {\"choices\":[{\"delta\":{\"content\":null}}]}\n\ndata: {\"choices\":[{\"delta\":{\"content\":\"Yes\"}}]}\n\ndata: [DONE]\n\n")
        assertEquals("Yes", llm.answer(own(Provider.OpenAI)))
        assertEquals("https://api.openai.com/v1/chat/completions", sent.url.toString())
        assertEquals("Bearer key", sent.header("Authorization"))
    }

    @Test fun anthropic() {
        val llm = answering("event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"Yes\"}}\n\ndata: {\"type\":\"message_stop\"}\n\n")
        assertEquals("Yes", llm.answer(own(Provider.Anthropic)))
        assertEquals("https://api.anthropic.com/v1/messages", sent.url.toString())
        assertEquals("key", sent.header("x-api-key"))
    }

    @Test fun gemini() {
        val llm = answering("data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"hmm\",\"thought\":true},{\"text\":\"Yes\"}]}}]}\n\n")
        assertEquals("Yes", llm.answer(own(Provider.Gemini)))
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/model-x:streamGenerateContent?alt=sse", sent.url.toString())
        assertEquals("key", sent.header("x-goog-api-key"))
    }

    @Test fun includedSendsNoKeyAndShowsTheProxysMessage() {
        val llm = answering("{\"error\":{\"message\":\"That's all for today.\"}}", 429)
        val failure = runCatching { llm.answer(Endpoint.Included("https://proxy.example/", stub)) }.exceptionOrNull()
        assertEquals("That's all for today.", (failure as AiException).message)
        assertEquals("https://proxy.example/v1/chat/completions", sent.url.toString())
        assertNull(sent.header("Authorization"))
        assertEquals("saved", sent.header("X-Attest-Token"))
    }

    private val stub = object : Proof {
        override fun headers(client: OkHttpClient, base: String, body: ByteArray, fresh: Boolean) = mapOf("X-Attest-Token" to if (fresh) "new" else "saved")
    }

    @Test fun aRefusedProofIsRenewedOnce() {
        val seen = mutableListOf<String?>()
        fun proxy(accepts: String) = Llm(OkHttpClient.Builder().addInterceptor { chain ->
            val token = chain.request().header("X-Attest-Token").also { seen += it }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (token == accepts) 200 else 401).message("x")
                .body("data: {\"choices\":[{\"delta\":{\"content\":\"Yes\"}}]}\n\n".toResponseBody("text/event-stream".toMediaType())).build()
        }.build())
        assertEquals("Yes", proxy("new").answer(Endpoint.Included("https://proxy.example", stub)))
        assertEquals(listOf("saved", "new"), seen)
        seen.clear()
        assertEquals(true, runCatching { proxy("nothing").answer(Endpoint.Included("https://proxy.example", stub)) }.exceptionOrNull() is AiException)
        assertEquals(listOf("saved", "new"), seen)
    }

    @Test(expected = AiException::class) fun aKeyIsNeverSentWithoutTls() {
        answering("").answer(Endpoint.Own(Provider.OpenAI, "http://llm.local/v1", "m", "key"))
    }

    @Test fun nothingLeavesThePhoneUnlessItCan() {
        assertNull(assistantReach(Prefs(), hasKey = false, proxy = ""))
        assertNull(assistantReach(Prefs(aiMode = AiMode.Off), hasKey = true, proxy = "https://p"))
        assertNull(assistantReach(Prefs(aiMode = AiMode.Own, aiUrl = "https://a", aiModel = "m"), hasKey = false, proxy = "https://p"))
        assertEquals("your OpenAI endpoint", assistantReach(Prefs(aiMode = AiMode.Own, aiUrl = "https://a", aiModel = "m"), true, ""))
    }
}

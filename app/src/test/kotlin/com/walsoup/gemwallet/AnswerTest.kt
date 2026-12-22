package com.walsoup.gemwallet

import com.walsoup.gemwallet.ai.Action
import com.walsoup.gemwallet.ai.Answer
import com.walsoup.gemwallet.ai.Recorder
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class AnswerTest {
    private val raw = "<heard>pizza for 80</heard>Noted.\n<actions>[" +
        """{"do":"add","type":"expense","amount":80,"category":"Food","note":"Pizza","date":"2026-12-22"},""" +
        """{"do":"add","amount":0},{"do":"delete","entry":2},{"do":"limit","category":"Food","amount":null},{"do":"nonsense"}]</actions>"""

    @Test fun repliesSplitIntoTextSpeechAndActions() {
        assertEquals("Noted.", Answer.visible(raw))
        assertEquals("pizza for 80", Answer.heard(raw))
        assertEquals(
            listOf(Action.Add(8000, false, "Food", "Pizza", LocalDate.of(2026, 12, 22)), Action.Delete(2), Action.Limit("Food", null)),
            Answer.actions(raw),
        )
    }

    @Test fun markupNeverShowsWhileStreaming() {
        for (end in 1..raw.length) assert('<' !in Answer.visible(raw.take(end))) { raw.take(end) }
        assertEquals("2 < 3", Answer.visible("2 < 3"))
    }

    @Test fun aCutOffListChangesNothing() {
        assertNull(Answer.actions("Sure.<actions>[{\"do\":\"add\",\"amount\":5"))
        assertEquals(emptyList<Action>(), Answer.actions("Just talking."))
    }

    @Test fun recordingsAreWav() {
        val wav = Recorder.wav(ByteArray(10))
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals(54, wav.size)
    }
}

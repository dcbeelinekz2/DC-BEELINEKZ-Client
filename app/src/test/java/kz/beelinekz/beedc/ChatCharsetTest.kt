package kz.beelinekz.beedc

import kz.beelinekz.beedc.protocol.ChatCharset
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatCharsetTest {
    private val cp1251 = ChatCharset.CP1251
    private val koi8 = charset("KOI8-R")
    private val text = "Привет всем, кто на хабе"

    @Test
    fun detectsHubEncodings() {
        assertEquals(text, ChatCharset.decode(text.toByteArray(Charsets.UTF_8)))
        assertEquals(text, ChatCharset.decode(text.toByteArray(cp1251)))
        assertEquals(text, ChatCharset.decode(text.toByteArray(koi8)))
    }

    @Test
    fun handlesMixedAndDoubleEncodedLines() {
        val mixed = "<Вася> ".toByteArray(cp1251) + "привет".toByteArray(Charsets.UTF_8)
        assertEquals("<Вася> привет", ChatCharset.decode(mixed))
        val doubled = String("Привет".toByteArray(Charsets.UTF_8), cp1251).toByteArray(Charsets.UTF_8)
        assertEquals("Привет", ChatCharset.decode(doubled))
    }

    @Test
    fun capitalisesMessagesButNotNicksCommandsOrLinks() {
        val nicks = setOf("vasya")
        assertEquals("Привет", ChatCharset.capitalizeMessage("привет"))
        assertEquals("vasya: Привет", ChatCharset.capitalizeMessage("vasya: привет", nicks))
        assertEquals("/me ушёл", ChatCharset.capitalizeMessage("/me ушёл"))
        assertEquals("magnet:?xt=1", ChatCharset.capitalizeMessage("magnet:?xt=1"))
    }
}

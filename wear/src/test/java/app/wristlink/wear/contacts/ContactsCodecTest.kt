package app.wristlink.wear.contacts

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ContactsCodecTest {
    private val contacts = listOf(
        Contact("Alice Ångström", listOf(Phone("mobile", "+1 555 0100"), Phone("Home", "555-0199"))),
        Contact("Bob", listOf(Phone("", "07700 900123"))),
        Contact("No Number", emptyList()),
    )

    // Same text as the expected blob in ios/Tests/main.swift.
    private val blob = "Alice Ångström\tmobile\u001F+1 555 0100\tHome\u001F555-0199\nBob\t\u001F07700 900123\nNo Number"

    @Test
    fun encodesToTheSharedFormat() {
        assertArrayEquals(blob.toByteArray(Charsets.UTF_8), ContactsCodec.encode(contacts))
    }

    @Test
    fun roundTrips() {
        assertEquals(contacts, ContactsCodec.parse(ContactsCodec.encode(contacts)))
    }

    @Test
    fun cleansSeparatorsAndSkipsJunk() {
        val dirty = listOf(Contact("Tab\tName", listOf(Phone("we\u001Fird", "1\n2"))))
        assertEquals(listOf(Contact("Tab Name", listOf(Phone("we ird", "1 2")))), ContactsCodec.parse(ContactsCodec.encode(dirty)))
        assertEquals(emptyList<Contact>(), ContactsCodec.parse(ByteArray(0)))
        assertEquals(listOf(Contact("X", listOf(Phone("", "123")))), ContactsCodec.parse("\n\nX\t123\t\u001F \n".toByteArray()))
    }
}

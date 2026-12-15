package app.wristlink.wear.contacts

data class Phone(val label: String, val number: String)

data class Contact(val name: String, val phones: List<Phone>)

/**
 * The contacts blob sent by the iPhone app: UTF-8 text, one contact per line,
 *
 *     name \t label \u001F number \t label \u001F number …
 *
 * Fields never contain tab, newline or \u001F (the iPhone strips them).
 * Keep in sync with `ios/Wristlink/ContactsSync.swift`.
 */
object ContactsCodec {
    private const val UNIT = '\u001F'

    fun parse(bytes: ByteArray): List<Contact> =
        String(bytes, Charsets.UTF_8).split('\n').mapNotNull { line ->
            val fields = line.split('\t')
            val name = fields[0].trim()
            if (name.isEmpty()) return@mapNotNull null
            val phones = fields.drop(1).mapNotNull { field ->
                val i = field.indexOf(UNIT)
                val phone = if (i < 0) Phone("", field) else Phone(field.substring(0, i), field.substring(i + 1))
                phone.takeIf { it.number.isNotBlank() }
            }
            Contact(name, phones)
        }

    /** Used by tests; the iPhone app produces the same bytes. */
    fun encode(contacts: List<Contact>): ByteArray =
        contacts.joinToString("\n") { c ->
            (listOf(clean(c.name)) + c.phones.map { clean(it.label) + UNIT + clean(it.number) }).joinToString("\t")
        }.toByteArray(Charsets.UTF_8)

    private fun clean(s: String) = s.replace(Regex("[\t\n\r\u001F]"), " ").trim()
}

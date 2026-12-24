package com.chiraglabs.meru.live

/** Gemini says what is a goodbye. Kotlin only knows the two cases where the words themselves decide. */
internal object Goodbye {
    private const val BYE = """(good ?bye|bye|good ?night)"""
    private val WHOLE = Regex("""^((hi|hey|ok|okay|thanks|thank you|and|so|well|bye|meru)[,.!\s]+)*$BYE([,.!\s]+(bye|meru|thanks|thank you))*[,.!\s]*$""")
    private val REQUEST = Regex("""\b(add|remind|note|task|habit|write|say|saying|log|create|call|called|named|remember|move|rename)\b[^.,;!?]*\b$BYE\b""")

    /** The whole sentence is one: "Hi Meru, good night". */
    fun isOne(words: String) = WHOLE.matches(words.trim().lowercase())

    /** It is part of what is asked for: "add say goodbye to the neighbours". */
    fun insideARequest(words: String) = REQUEST.containsMatchIn(words.lowercase())
}

package com.chiraglabs.meru.live

import org.junit.Assert.assertEquals
import org.junit.Test

class JustLogTest {
    @Test fun onlyWordsAboutKeepingItAreNothingNew() {
        for (words in listOf("Just log it", "No, just log it.", "Always just log my lunch", "From now on, only log lunch", "Just log lunch, don\u2019t tick it", "Always just log lunch when I have it")) {
            assertEquals(words, true, JustLog.only(words, "lunch"))
        }
        assertEquals(true, JustLog.only("Always just log my snacks", "snack"))
    }

    @Test fun anythingElseIsAReport() {
        for (words in listOf("", "Just log a pizza", "Just log dinner", "Lunch at one, and always just log it", "I grabbed lunch, always check it off", "I had lunch, always just log it", "Just log the run")) {
            assertEquals(words, false, JustLog.only(words, "lunch"))
        }
    }
}

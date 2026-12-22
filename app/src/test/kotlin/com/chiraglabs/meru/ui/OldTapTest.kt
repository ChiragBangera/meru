package com.chiraglabs.meru.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What opened Meru is read again when its screen is rebuilt. That mustn't take you there twice, or lose a new tap. */
class OldTapTest {
    @Test fun openingMeruGoesWhereTheTapSays() = assertFalse(isOldTap(rebuilt = false, epoch = 1))

    @Test fun turningThePhoneDoesntGoThereAgain() = assertTrue(isOldTap(rebuilt = true, epoch = 1))

    /** 22 Dec 2026, on screen: a reminder tapped after Android had closed Meru in the background opened Today. */
    @Test fun aNewTapCountsAfterAndroidClosedMeru() = assertFalse(isOldTap(rebuilt = true, epoch = 2))
}

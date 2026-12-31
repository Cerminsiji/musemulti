package com.museai.container

import com.museai.container.ui.AccountIdentityColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountIdentityColorsTest {
    @Test
    fun sameAccountAlwaysSameColor() {
        assertEquals(
            AccountIdentityColors.forAccount("acc-1", "Muse 1"),
            AccountIdentityColors.forAccount("acc-1", "Nama lain")
        )
    }

    @Test
    fun manyAccountsUseSeveralColors() {
        val colors = (1..20).map {
            AccountIdentityColors.forAccount("acc-$it", "Muse $it")
        }.toSet()
        assertTrue(colors.size >= 6)
    }
}

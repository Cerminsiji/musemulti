package com.museai.container

import com.museai.container.ui.AccountBadges
import com.museai.container.ui.MuseAccount
import org.junit.Assert.assertEquals
import org.junit.Test

class AccountBadgesTest {
    private fun account(id: String, unread: Int = 0, pinned: Boolean = false) =
        MuseAccount(id = id, label = id, unreadCount = unread, isPinned = pinned)

    @Test fun totalTabEqualsSumOfCardBadges() {
        val accounts = listOf(
            account("Muse 2"), account("Muse 3"), account("Muse 1"),
            account("pekerjaan", unread = 1), account("lain", unread = 3)
        )
        assertEquals(4, AccountBadges.totalUnread(accounts))
        assertEquals(
            AccountBadges.totalUnread(accounts),
            AccountBadges.unreadAccounts(accounts).sumOf { it.unreadCount }
        )
    }

    @Test fun unreadAccountRisesAbovePinnedAccounts() {
        // Regresi screenshot 31 Des: badge tab 1 tetapi akun sumbernya
        // tenggelam di bawah akun pin sehingga tidak terlihat.
        val accounts = listOf(
            account("Muse 2", pinned = true),
            account("Muse 3", pinned = true),
            account("Muse 1", pinned = true),
            account("pekerjaan", unread = 1)
        )
        val sorted = AccountBadges.unreadFirst(accounts)
        assertEquals("pekerjaan", sorted.first().id)
        assertEquals(
            listOf("Muse 2", "Muse 3", "Muse 1"),
            sorted.drop(1).map { it.id }
        )
    }

    @Test fun sleepingAccountKeepsStoredBadge() {
        val accounts = listOf(account("aktif"), account("tidur", unread = 2))
        assertEquals(listOf("tidur"), AccountBadges.unreadAccounts(accounts).map { it.id })
        assertEquals(2, AccountBadges.totalUnread(accounts))
    }

    @Test fun badgeLabelCapsAt99Plus() {
        assertEquals("", AccountBadges.badgeLabel(0))
        assertEquals("1", AccountBadges.badgeLabel(1))
        assertEquals("99+", AccountBadges.badgeLabel(150))
    }
}

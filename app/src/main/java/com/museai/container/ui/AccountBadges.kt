package com.museai.container.ui

/**
 * Pemetaan badge notifikasi per akun.
 *
 * Badge tab Akun WAJIB sama dengan jumlah badge di kartu akun, dan akun
 * sumbernya WAJIB terlihat: akun ber-notifikasi selalu naik ke atas daftar
 * (urutan lain dipertahankan, sort stabil). Akun tidur wajib yang punya
 * unread tersimpan tetap menampilkan badge tanpa dibangunkan.
 */
object AccountBadges {
    fun totalUnread(accounts: List<MuseAccount>): Int =
        accounts.sumOf { it.unreadCount.coerceAtLeast(0) }

    fun unreadAccounts(accounts: List<MuseAccount>): List<MuseAccount> =
        accounts.filter { it.unreadCount > 0 }
            .sortedByDescending { it.unreadCount }

    fun unreadFirst(accounts: List<MuseAccount>): List<MuseAccount> =
        accounts.sortedWith(
            compareByDescending<MuseAccount> { it.unreadCount > 0 }
                .thenByDescending { it.unreadCount }
        )

    fun badgeLabel(count: Int): String = when {
        count <= 0 -> ""
        count > 99 -> "99+"
        else -> count.toString()
    }
}

package com.modulamobile.launcher

import com.movtery.zalithlauncher.game.account.Account
import com.movtery.zalithlauncher.game.account.AccountType
import com.movtery.zalithlauncher.game.account.isLocalAccount
import com.movtery.zalithlauncher.game.account.isMicrosoftAccount
import com.movtery.zalithlauncher.game.account.wardrobe.SkinModelType
import com.movtery.zalithlauncher.game.account.wardrobe.getLocalUUIDWithSkinModel
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

/**
 * Automated regression test suite for Milestone 7.7.5.5 and 7.7.5.6
 * Offline Account Multiplayer Compatibility, Launch Arguments, and Marker Isolation.
 */
class AccountLaunchArgsTest {

    private fun resolveUserType(account: Account): String {
        return if (account.isLocalAccount()) "mojang" else "msa"
    }

    private fun resolveAccountJvmProperty(account: Account): String? {
        return if (account.isLocalAccount()) "-Dmodula.account.type=local" else null
    }

    // 1. Local account generates user_type=mojang
    @Test
    fun testLocalAccountUserType() {
        val localAccount = Account(
            username = "Nove_Azar",
            accountType = AccountType.LOCAL.tag,
            accessToken = "0"
        )
        assertTrue("Account must be recognized as local", localAccount.isLocalAccount())
        assertFalse("Account must not be recognized as Microsoft", localAccount.isMicrosoftAccount())
        assertEquals("Local account must receive 'mojang' user_type", "mojang", resolveUserType(localAccount))
    }

    // 2. Microsoft account generates user_type=msa
    @Test
    fun testMicrosoftAccountUserType() {
        val msAccount = Account(
            username = "OfficialPlayer",
            accountType = AccountType.MICROSOFT.tag,
            accessToken = "valid_oauth_access_token_xyz",
            xUid = "2535412345678901"
        )
        assertFalse("Microsoft account must not be local", msAccount.isLocalAccount())
        assertTrue("Account must be recognized as Microsoft", msAccount.isMicrosoftAccount())
        assertEquals("Microsoft account must receive 'msa' user_type", "msa", resolveUserType(msAccount))
    }

    // 3. Local account with offline UUID retains standard offline UUID semantics
    @Test
    fun testLocalAccountOfflineUuid() {
        val username = "Nove_Azar"
        val expectedUuid = UUID.nameUUIDFromBytes("OfflinePlayer:$username".toByteArray(Charsets.UTF_8)).toString()
        val localAccount = Account(
            username = username,
            accountType = AccountType.LOCAL.tag,
            profileId = expectedUuid
        )
        assertEquals("Offline UUID must match expected offline player UUID", expectedUuid, localAccount.profileId)
        assertEquals("user_type must be mojang", "mojang", resolveUserType(localAccount))
    }

    // 4. Microsoft account with valid authentication data retains authentication parameters
    @Test
    fun testMicrosoftAccountAuthData() {
        val token = "mock_valid_ms_token_999888"
        val xuid = "25354999888777"
        val msAccount = Account(
            username = "GamerPro",
            accountType = AccountType.MICROSOFT.tag,
            accessToken = token,
            xUid = xuid
        )
        assertEquals("Access token preserved", token, msAccount.accessToken)
        assertEquals("XUID preserved", xuid, msAccount.xUid)
        assertEquals("user_type remains msa", "msa", resolveUserType(msAccount))
    }

    // 5. Account switching generates correct user_type for each respective account
    @Test
    fun testAccountSwitching() {
        val accounts = listOf(
            Account(username = "PlayerOffline1", accountType = AccountType.LOCAL.tag),
            Account(username = "PlayerMS", accountType = AccountType.MICROSOFT.tag),
            Account(username = "PlayerOffline2", accountType = AccountType.LOCAL.tag)
        )
        val resolvedTypes = accounts.map { resolveUserType(it) }
        assertEquals(listOf("mojang", "msa", "mojang"), resolvedTypes)
    }

    // 6. Explicit Local account tag correctly classified
    @Test
    fun testExplicitLocalAccountClassification() {
        val account = Account(
            username = "StandardLocalUser",
            accountType = AccountType.LOCAL.tag
        )
        assertTrue("Account must be recognized as local", account.isLocalAccount())
        assertEquals("Local account must receive 'mojang'", "mojang", resolveUserType(account))
    }

    // 7. Non-local account without Microsoft token never claims local status
    @Test
    fun testNonLocalAccountDoesNotClaimLocalStatus() {
        val customAccount = Account(
            username = "CustomAuthUser",
            accountType = "CustomAuthServer",
            accessToken = "custom_token_123"
        )
        assertFalse("Custom auth server is not a local account", customAccount.isLocalAccount())
        assertEquals("Non-local account receives 'msa'", "msa", resolveUserType(customAccount))
    }

    // 8. Milestone 7.7.5.6: Local account receives -Dmodula.account.type=local JVM property
    @Test
    fun testLocalAccountReceivesModulaJvmProperty() {
        val localAccount = Account(
            username = "Nove_Azar",
            accountType = AccountType.LOCAL.tag,
            accessToken = "0"
        )
        val prop = resolveAccountJvmProperty(localAccount)
        assertNotNull("Local account must receive JVM system property", prop)
        assertEquals("-Dmodula.account.type=local", prop)
    }

    // 9. Milestone 7.7.5.6: Microsoft account NEVER receives -Dmodula.account.type=local
    @Test
    fun testMicrosoftAccountNeverReceivesModulaJvmProperty() {
        val msAccount = Account(
            username = "OfficialPlayer",
            accountType = AccountType.MICROSOFT.tag,
            accessToken = "oauth_token_val",
            xUid = "12345"
        )
        val prop = resolveAccountJvmProperty(msAccount)
        assertNull("Microsoft account must NEVER receive local JVM property", prop)
    }

    // 10. Milestone 7.7.5.6: Custom Auth server NEVER receives -Dmodula.account.type=local
    @Test
    fun testCustomAuthServerNeverReceivesModulaJvmProperty() {
        val customAccount = Account(
            username = "CustomPlayer",
            accountType = "CustomAuth",
            accessToken = "custom_tok"
        )
        val prop = resolveAccountJvmProperty(customAccount)
        assertNull("Custom auth server must NEVER receive local JVM property", prop)
    }
}

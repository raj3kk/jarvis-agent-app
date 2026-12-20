package com.jarvis.autonomous.data

/**
 * 2.3.2 B11: API key plaintext SharedPreferences me thi.
 * Ab key encrypted vault (EncryptedSharedPreferences,
 * CredentialVault wala pattern) me rehti hai; purani plaintext
 * key ek baar migrate hoke plaintext se SAFF ho jati hai.
 * Ye file sirf faisla hai (pure) — asal store JarvisPreferences.
 * Key ki value yahan kabhi log/print nahi hoti.
 */
object ApiKeyVault232 {

    enum class Plan {
        /** Vault me key hai, plaintext khaali — wahi use karo. */
        USE_VAULT,
        /** Vault jeeta, plaintext me bachi key saaf karo. */
        USE_VAULT_CLEAR_PLAIN,
        /** Sirf plaintext hai — vault me le jao, phir plaintext saaf. */
        MIGRATE_PLAIN,
        /** Kahin key nahi. */
        NONE
    }

    fun plan(plainKey: String, vaultKey: String): Plan = when {
        vaultKey.isNotBlank() && plainKey.isNotBlank() ->
            Plan.USE_VAULT_CLEAR_PLAIN
        vaultKey.isNotBlank() -> Plan.USE_VAULT
        plainKey.isNotBlank() -> Plan.MIGRATE_PLAIN
        else -> Plan.NONE
    }

    /** Encrypted store ka file naam (credential vault se alag). */
    const val VAULT_FILE = "jarvis_api_key_vault"
    const val VAULT_KEY_NAME = "api_key_vault"
}

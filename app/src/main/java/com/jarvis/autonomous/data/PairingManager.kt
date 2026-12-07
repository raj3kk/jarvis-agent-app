package com.jarvis.autonomous.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Control-plane pairing (Phase 2, stage 2b-1) — Ed25519 keypair + hub
 * register. Hub: https://omnijarvis-hub.rajraj3kk.workers.dev
 * (routes /api/pairing/init + /api/pairing/register, server repo
 * raj3kk/omnijarvis-server).
 *
 * Key storage (1.32.0 — PAIR-1/PAIR-2/PAIR-3):
 * - API 31+: Android Keystore (non-exportable private key). The entry
 *   is VALIDATED with a sign/verify probe on every load — a present
 *   but unusable entry is deleted + regenerated once, then the
 *   fallback runs. A repeatedly-broken keystore is skipped (plain
 *   prefs flag; the card offers "Keystore dobara try karo").
 * - API 26-30 (or Keystore failure): platform Ed25519 keypair, private
 *   key PKCS8 Base64 in EncryptedSharedPreferences
 *   ("jarvis_pairing_secrets", same MasterKey pattern as AgentSecrets).
 *   Weaker than Keystore, but functional — the UI names which store is
 *   in use, never pretends otherwise.
 * - Keystore-INDEPENDENT software fallback ("jarvis_pairing_sw",
 *   plain prefs): the private key is PKCS8 AES-GCM-encrypted under a
 *   PBKDF2-HmacSHA256 key (10k iters) derived from ANDROID_ID + a
 *   fixed salt + the package name. Device-bound obfuscation, NOT
 *   hardware-backed — the UI names it "Software fallback", never
 *   pretends it is the keystore. The public key is base64 in plain
 *   prefs (public, safe). A corrupted entry is dropped + regenerated.
 *   This store exists because the EncryptedSharedPreferences fallback
 *   above ALSO roots in the keystore (its MasterKey lives there) — a
 *   broken keystore killed BOTH old stores, which is exactly the
 *   2026-12-06 KEY_ERROR on the user's phone.
 * - The pending pairing TOKEN lives in the same encrypted prefs until
 *   register consumes it (one-time, 5-min). Token NEVER in plain prefs,
 *   NEVER logged, NEVER shown in UI.
 * - The HUB PUBLIC key + key_id live in the same encrypted prefs
 *   (M-4 §4, hub 3b.1+): delivered by /api/pairing/register (200) and
 *   by HELLO_ACK bootstrap (first-seen only — a new key_id from
 *   HELLO_ACK is NEVER accepted; rotation is re-pair-only). The hub
 *   key is PUBLIC (base64 raw 32-byte) — storing it is safe; the
 *   private key never leaves the hub. Unpair clears it.
 * - Seen hub nonces (M-4 §3.5) live in the same prefs as a bounded
 *   set (max 200, 10-min TTL, pruned on read/write) — a persisted
 *   store, not memory-only, so a replayed EXECUTE_STEP cannot slip
 *   through an FGS restart inside the 5-min window. Nonce VALUES are
 *   never logged or shown in diagnostics (count only).
 * - The PUBLIC key is sent to the hub as STANDARD base64 of the RAW
 *   32-byte Ed25519 key (server importKey("raw") — NOT the 44-byte
 *   SPKI). Android's PublicKey.encoded is the SPKI, so the last 32
 *   bytes are taken (SPKI prefix is a fixed 12 bytes for Ed25519).
 *
 * Errors are typed (PairingError) — the UI maps each to one honest
 * Hinglish line; no invented wording, no fake "paired" state.
 * D1 migration (2026-11-21): licence check is D1-backed; the hub never
 * answers 503 config_missing anymore (B-A closed by Supabase removal).
 * The 503 mapping below is a defensive branch only.
 */
object PairingManager {

    const val HUB_URL = "https://omnijarvis-hub.rajraj3kk.workers.dev"

    private const val KEYSTORE_ALIAS = "jarvis_pairing_ed25519"
    private const val SECRETS_FILE = "jarvis_pairing_secrets"
    private const val KEY_PENDING_TOKEN = "pairing_pending_token"
    private const val KEY_PENDING_EXPIRES_AT = "pairing_pending_expires_at"
    private const val KEY_FALLBACK_PRIVATE_B64 = "pairing_private_pkcs8_b64"
    private const val KEY_FALLBACK_PUBLIC_SPKI_B64 = "pairing_public_spki_b64"
    // 1.32.0 (PAIR-3): keystore-independent software fallback
    // (plain prefs) + the forced-keystore-skip flag.
    private const val SW_FILE = "jarvis_pairing_sw"
    private const val KEY_SW_PRIVATE_ENC_B64 = "sw_private_enc_b64"
    private const val KEY_SW_PUBLIC_B64 = "sw_public_b64"
    private const val SW_SALT = "jarvis-pairing-sw-v1"
    private const val FLAGS_FILE = "jarvis_pairing_flags"
    private const val KEY_KEYSTORE_SKIP = "keystore_skip"
    // M-4 (hub 3b.1+): hub public key + key_id (register response /
    // HELLO_ACK bootstrap) + seen-nonce store (replay protection).
    private const val KEY_HUB_PUBLIC_B64 = "hub_public_key_b64"
    private const val KEY_HUB_KEY_ID = "hub_key_id"
    private const val KEY_HUB_SEEN_NONCES = "hub_seen_nonces"
    private const val MAX_HUB_NONCES = 200
    private const val HUB_NONCE_TTL_MS = 10 * 60 * 1000L

    enum class KeyStoreKind { ANDROID_KEYSTORE, ENCRYPTED_PREFS, SOFTWARE_FALLBACK }

    enum class PairingError {
        CONFIG_MISSING, LICENCE_INVALID, RATE_LIMITED, TOKEN_INVALID,
        BAD_REQUEST, NETWORK, SERVER, NO_PENDING, NO_LICENCE, KEY_ERROR,
        // U10 (R1): 409 device_mismatch — the licence is bound to a
        // DIFFERENT device. Same Licence-screen wording as the
        // verify 409 (LicenceScreen.kt), not a generic server error.
        DEVICE_MISMATCH,
        // R4.1: /api/pairing/auto 403 device_limit — the tenant's
        // plan device cap is full. Different from DEVICE_MISMATCH
        // (licence bound elsewhere): this one is a plan limit, fixed
        // by unpairing an old device or upgrading.
        DEVICE_LIMIT
    }

    sealed interface InitResult {
        data class Ok(val code: String, val expiresAtMs: Long) : InitResult
        data class Err(val kind: PairingError) : InitResult
    }

    sealed interface RegisterResult {
        data object Ok : RegisterResult
        data class Err(val kind: PairingError) : RegisterResult
    }

    /**
     * R4.1 — pairing auto-flow result. Ok carries the tenant the hub
     * resolved from the licence key (the app does not invent one).
     */
    sealed interface AutoResult {
        data class Ok(val tenantId: String) : AutoResult
        data class Err(val kind: PairingError) : AutoResult
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private fun secretsPrefs(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            SECRETS_FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    // ---- Keypair ----

    /**
     * 1.32.0 (PAIR-1/PAIR-6): last per-store key diagnosis, set by
     * [ensureKeyPair] — which store failed and at which step
     * (load / raw-pubkey / sign / verify), for the card. Never
     * contains key material.
     */
    @Volatile
    private var lastKeyDiagnosis: String = ""

    /**
     * 1.36.1 (LIVE_SCREEN WS_KEY_ERROR): read-only view of the
     * last per-store key diagnosis, for WS sign-failure diags.
     * Never contains key material (same invariant as
     * [KeyHealth.diagnosis]).
     */
    fun lastKeyDiagnosisText(): String = lastKeyDiagnosis

    /** The device key's health: which store serves it, the per-store
     *  diagnosis, and whether a usable pair exists. Never throws. */
    data class KeyHealth(val kind: KeyStoreKind?, val diagnosis: String, val usable: Boolean)

    fun keyHealth(context: Context): KeyHealth {
        return runCatching {
            val (_, kind) = ensureKeyPair(context)
            KeyHealth(kind, lastKeyDiagnosis, true)
        }.getOrElse {
            KeyHealth(null, lastKeyDiagnosis.ifBlank { "keypair banaya nahi ja saka" }, false)
        }
    }

    /**
     * Get-or-create the device Ed25519 keypair. Every store's key
     * is VALIDATED with a sign/verify probe before it is returned
     * (PAIR-1: the old code returned a present-but-broken keystore
     * entry unconditionally, and the fallback ran only on throw).
     * A keystore entry that fails the probe is deleted +
     * regenerated once; a repeatedly-broken keystore is skipped
     * (the card offers a retry). Throws only when NO store can
     * produce a usable pair.
     */
    fun ensureKeyPair(context: Context): Pair<KeyPair, KeyStoreKind> {
        val diag = StringBuilder()
        // 1. Keystore (API 31+).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !keystoreSkipped(context)) {
            val ksResult = runCatching { keystoreKeyPair() }
            if (ksResult.isSuccess) {
                val kp = ksResult.getOrNull()!!
                val probe = probeKeyPair(kp)
                if (probe == null) {
                    diag.append("Keystore: load OK, sign OK. ")
                    lastKeyDiagnosis = diag.toString()
                    return kp to KeyStoreKind.ANDROID_KEYSTORE
                }
                diag.append("Keystore: load OK, $probe. ")
                // Broken keystore entry — delete + regenerate once,
                // then re-probe. (PAIR-1: this is the repair the
                // user's phone needs — the entry EXISTS but cannot
                // sign/verify.)
                val regen = runCatching {
                    deleteKeystoreEntry()
                    keystoreKeyPair()
                }
                if (regen.isSuccess) {
                    val kp2 = regen.getOrNull()!!
                    val probe2 = probeKeyPair(kp2)
                    if (probe2 == null) {
                        diag.append("Keystore: kharab entry delete karke naya banaya, sign OK. ")
                        lastKeyDiagnosis = diag.toString()
                        return kp2 to KeyStoreKind.ANDROID_KEYSTORE
                    }
                    diag.append("Keystore: naya key bhi $probe2. ")
                } else {
                    diag.append(
                        "Keystore: regenerate fail " +
                            "(${regen.exceptionOrNull()?.message?.take(60) ?: "unknown"}). "
                    )
                }
                // A repeatedly-broken keystore is skipped next time
                // (the card offers "Keystore dobara try karo").
                markKeystoreSkipped(context)
            } else {
                diag.append(
                    "Keystore: load FAIL " +
                        "(${ksResult.exceptionOrNull()?.message?.take(60) ?: "unknown"}). "
                )
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            diag.append("Keystore: skipped (pehle kharab nikla — card se dobara try karo). ")
        }
        // 2. Fallback: encrypted-prefs PKCS8 (API 26-30, or Keystore failed).
        val encResult = runCatching { fallbackKeyPair(context) }
        if (encResult.isSuccess) {
            val kp = encResult.getOrNull()!!
            val probe = probeKeyPair(kp)
            if (probe == null) {
                diag.append("Encrypted prefs: load OK, sign OK. ")
                lastKeyDiagnosis = diag.toString()
                return kp to KeyStoreKind.ENCRYPTED_PREFS
            }
            diag.append("Encrypted prefs: load OK, $probe. ")
        } else {
            diag.append(
                "Encrypted prefs: load FAIL " +
                    "(${encResult.exceptionOrNull()?.message?.take(60) ?: "unknown"}). "
            )
        }
        // 3. Software fallback (keystore-independent — PAIR-3).
        val swResult = runCatching { softwareKeyPair(context) }
        if (swResult.isSuccess) {
            val kp = swResult.getOrNull()!!
            val probe = probeKeyPair(kp)
            if (probe == null) {
                diag.append("Software fallback: load OK, sign OK. ")
                lastKeyDiagnosis = diag.toString()
                return kp to KeyStoreKind.SOFTWARE_FALLBACK
            }
            diag.append("Software fallback: load OK, $probe. ")
        } else {
            diag.append(
                "Software fallback: load FAIL " +
                    "(${swResult.exceptionOrNull()?.message?.take(60) ?: "unknown"}). "
            )
        }
        lastKeyDiagnosis = diag.toString()
        throw IllegalStateException("Ed25519 keypair banaya nahi ja saka (teeno stores fail)")
    }

    /**
     * Probe one keypair: sign a fixed probe, verify with the public
     * key, and parse the public key to 32 raw bytes (the register
     * path needs it). Returns null when the pair works, else a short
     * failure step ("sign FAIL ..." / "verify FAIL ..." /
     * "pubkey FAIL ...") — PAIR-6: the step is named per store.
     */
    private fun probeKeyPair(kp: KeyPair): String? {
        val probe = "jarvis-pairing-selftest".toByteArray(Charsets.UTF_8)
        val sigBytes = try {
            signWith(kp.private, probe)
        } catch (e: Exception) {
            return "sign FAIL (${e.message?.take(40) ?: e.javaClass.simpleName})"
        }
        val verified = try {
            val verifier = Signature.getInstance("Ed25519")
            verifier.initVerify(kp.public)
            verifier.update(probe)
            verifier.verify(sigBytes)
        } catch (e: Exception) {
            return "verify FAIL (${e.message?.take(40) ?: e.javaClass.simpleName})"
        }
        if (!verified) return "verify FAIL (signature match nahi hui)"
        try {
            rawPublicKeyBytes(kp.public)
        } catch (e: Exception) {
            return "pubkey FAIL (${e.message?.take(60) ?: "format"})"
        }
        return null
    }

    private fun deleteKeystoreEntry() {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        ks.deleteEntry(KEYSTORE_ALIAS)
    }

    private fun keystoreSkipped(context: Context): Boolean =
        context.getSharedPreferences(FLAGS_FILE, Context.MODE_PRIVATE)
            .getBoolean(KEY_KEYSTORE_SKIP, false)

    private fun markKeystoreSkipped(context: Context) =
        context.getSharedPreferences(FLAGS_FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_KEYSTORE_SKIP, true).apply()

    /**
     * Clear the forced keystore skip (the card's "Keystore dobara
     * try karo" button) — the next key load tries the keystore again.
     */
    fun retryKeystore(context: Context) =
        context.getSharedPreferences(FLAGS_FILE, Context.MODE_PRIVATE)
            .edit().remove(KEY_KEYSTORE_SKIP).apply()

    fun keyStoreKind(context: Context): KeyStoreKind = ensureKeyPair(context).second

    private fun keystoreKeyPair(): KeyPair {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val entry = ks.getEntry(KEYSTORE_ALIAS, null) as? KeyStore.PrivateKeyEntry
        if (entry != null) return KeyPair(entry.certificate.publicKey, entry.privateKey)
        // Generate. Ed25519 is a pure signature (no digest) — try
        // DIGEST_SHA512 first (accepted on API 31+), DIGEST_NONE on
        // failure. Each retry re-reads the entry above, so a key
        // created by an earlier attempt is returned, not regenerated.
        val firstError = runCatching {
            generateKeystoreKey(KeyProperties.DIGEST_SHA512)
        }.exceptionOrNull()
        if (firstError == null) return keystoreKeyPair()
        val secondError = runCatching {
            generateKeystoreKey(KeyProperties.DIGEST_NONE)
        }.exceptionOrNull()
        if (secondError == null) return keystoreKeyPair()
        throw firstError
    }

    private fun generateKeystoreKey(digest: String) {
        // NOTE: KeyProperties has NO KEY_ALGORITHM_ED25519 constant
        // (compileSdk 34) — the algorithm is the plain string
        // "Ed25519" (Keystore supports it from API 31).
        val kpg = KeyPairGenerator.getInstance("Ed25519", "AndroidKeyStore")
        kpg.initialize(
            KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            ).setDigests(digest).build()
        )
        kpg.generateKeyPair()
    }

    private fun fallbackKeyPair(context: Context): KeyPair {
        val prefs = secretsPrefs(context)
        val privB64 = prefs.getString(KEY_FALLBACK_PRIVATE_B64, null)
        val pubB64 = prefs.getString(KEY_FALLBACK_PUBLIC_SPKI_B64, null)
        if (!privB64.isNullOrBlank() && !pubB64.isNullOrBlank()) {
            val kf = KeyFactory.getInstance("Ed25519")
            val priv = kf.generatePrivate(
                PKCS8EncodedKeySpec(Base64.decode(privB64, Base64.NO_WRAP))
            )
            val pub = kf.generatePublic(
                X509EncodedKeySpec(Base64.decode(pubB64, Base64.NO_WRAP))
            )
            return KeyPair(pub, priv)
        }
        val kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        prefs.edit()
            .putString(KEY_FALLBACK_PRIVATE_B64, Base64.encodeToString(kp.private.encoded, Base64.NO_WRAP))
            .putString(KEY_FALLBACK_PUBLIC_SPKI_B64, Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP))
            .apply()
        return kp
    }

    /**
     * 1.32.0 (PAIR-3): the keystore-INDEPENDENT software fallback.
     * Plain SharedPreferences ("jarvis_pairing_sw"): the private
     * key is PKCS8 AES-GCM-encrypted under a PBKDF2-HmacSHA256
     * key (10k iters) derived from ANDROID_ID + a fixed salt +
     * the package name; the public key is base64 in plain prefs
     * (public, safe). Device-bound obfuscation, NOT hardware-
     * backed — the UI names it "Software fallback", never
     * pretends it is the keystore. A corrupted entry is dropped
     * + regenerated. The private key NEVER leaves this function
     * as a string and is NEVER logged.
     */
    private fun softwareKeyPair(context: Context): KeyPair {
        val prefs = context.getSharedPreferences(SW_FILE, Context.MODE_PRIVATE)
        val privEnc = prefs.getString(KEY_SW_PRIVATE_ENC_B64, null)
        val pubB64 = prefs.getString(KEY_SW_PUBLIC_B64, null)
        val kf = KeyFactory.getInstance("Ed25519")
        if (!privEnc.isNullOrBlank() && !pubB64.isNullOrBlank()) {
            val privBytes = runCatching {
                decryptSoftwarePrivate(context, Base64.decode(privEnc, Base64.NO_WRAP))
            }.getOrNull()
            val pub = runCatching {
                kf.generatePublic(X509EncodedKeySpec(Base64.decode(pubB64, Base64.NO_WRAP)))
            }.getOrNull()
            if (privBytes != null && pub != null) {
                val priv = runCatching {
                    kf.generatePrivate(PKCS8EncodedKeySpec(privBytes))
                }.getOrNull()
                if (priv != null) return KeyPair(pub, priv)
            }
            // Corrupted entry — drop it and regenerate below.
            prefs.edit().remove(KEY_SW_PRIVATE_ENC_B64).remove(KEY_SW_PUBLIC_B64).apply()
        }
        val kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val enc = encryptSoftwarePrivate(context, kp.private.encoded)
        prefs.edit()
            .putString(KEY_SW_PRIVATE_ENC_B64, Base64.encodeToString(enc, Base64.NO_WRAP))
            .putString(KEY_SW_PUBLIC_B64, Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP))
            .apply()
        return kp
    }

    private fun softwareKey(context: Context): SecretKey {
        val salt = (SW_SALT + ":" + context.packageName).toByteArray(Charsets.UTF_8)
        val spec = PBEKeySpec(deviceId(context).toCharArray(), salt, 10_000, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }

    private fun encryptSoftwarePrivate(context: Context, pkcs8: ByteArray): ByteArray {
        val key = softwareKey(context)
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        return iv + cipher.doFinal(pkcs8)
    }

    private fun decryptSoftwarePrivate(context: Context, blob: ByteArray): ByteArray {
        require(blob.size > 12) { "software key blob too short" }
        val key = softwareKey(context)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob.copyOfRange(0, 12)))
        return cipher.doFinal(blob.copyOfRange(12, blob.size))
    }

    /** Raw 32-byte Ed25519 public key (server importKey("raw")). */
    fun rawPublicKeyBytes(publicKey: PublicKey): ByteArray {
        // 1.32.0 (PAIR-2): a proper SPKI parse — the old 32/44
        // size whitelist threw KEY_ERROR for the Vivo keystore
        // certificate's SPKI size even though the key EXISTS.
        return Ed25519SpkiParser.parseRawPublicKey(publicKey.encoded)
    }

    fun publicKeyB64(context: Context): String {
        val (kp, _) = ensureKeyPair(context)
        return Base64.encodeToString(rawPublicKeyBytes(kp.public), Base64.NO_WRAP)
    }

    /** Sign for 2b-2 (WS HELLO / STEP_RESULT). Proved in 2b-1 by the
     *  UI self-test (sign -> verify with the same public key). */
    fun sign(context: Context, data: ByteArray): ByteArray {
        val (kp, _) = ensureKeyPair(context)
        return signWith(kp.private, data)
    }

    fun signWith(privateKey: PrivateKey, data: ByteArray): ByteArray {
        // 1.32.0 (PAIR-6): a Keystore-backed key signs ONLY through
        // the Keystore provider; a software key only through the
        // default provider. The old self-test used the default
        // provider for a keystore key and failed on the phone even
        // though the key was fine. Try the keystore provider
        // first (it rejects non-keystore keys fast), then default.
        runCatching {
            val sig = Signature.getInstance("Ed25519", "AndroidKeyStore")
            sig.initSign(privateKey)
            sig.update(data)
            return sig.sign()
        }
        val sig = Signature.getInstance("Ed25519")
        sig.initSign(privateKey)
        sig.update(data)
        return sig.sign()
    }

    /** Self-test: sign a fixed probe, verify with the public key. */
    fun selfTestSign(context: Context): Boolean {
        return runCatching {
            val (kp, _) = ensureKeyPair(context)
            val probe = "jarvis-pairing-selftest".toByteArray(Charsets.UTF_8)
            val sigBytes = signWith(kp.private, probe)
            val verifier = Signature.getInstance("Ed25519")
            verifier.initVerify(kp.public)
            verifier.update(probe)
            verifier.verify(sigBytes)
        }.getOrDefault(false)
    }

    /** Device id — SAME source as the licence binding
     *  (LicenceScreen.deviceId): Settings.Secure.ANDROID_ID. */
    fun deviceId(context: Context): String {
        return android.provider.Settings.Secure.getString(
            context.contentResolver,
            android.provider.Settings.Secure.ANDROID_ID
        ) ?: ""
    }

    // ---- Pending token (encrypted prefs only) ----

    fun pendingToken(context: Context): Pair<String, Long>? {
        val prefs = secretsPrefs(context)
        val token = prefs.getString(KEY_PENDING_TOKEN, null) ?: return null
        val expiresAt = prefs.getLong(KEY_PENDING_EXPIRES_AT, 0L)
        if (token.isBlank() || expiresAt <= 0L) return null
        return token to expiresAt
    }

    private fun storePendingToken(context: Context, token: String, expiresAtMs: Long) {
        secretsPrefs(context).edit()
            .putString(KEY_PENDING_TOKEN, token)
            .putLong(KEY_PENDING_EXPIRES_AT, expiresAtMs)
            .apply()
    }

    fun clearPendingToken(context: Context) {
        secretsPrefs(context).edit()
            .remove(KEY_PENDING_TOKEN)
            .remove(KEY_PENDING_EXPIRES_AT)
            .apply()
    }

    // ---- Hub public key (M-4 §4 — register response / HELLO_ACK) ----

    /** Stored hub public key (base64 raw 32-byte), null = never received. */
    fun hubPublicKeyB64(context: Context): String? {
        return secretsPrefs(context).getString(KEY_HUB_PUBLIC_B64, null)?.takeIf { it.isNotBlank() }
    }

    /** Stored hub key id (e.g. "hub-1"), null = never received. */
    fun hubKeyId(context: Context): String? {
        return secretsPrefs(context).getString(KEY_HUB_KEY_ID, null)?.takeIf { it.isNotBlank() }
    }

    /** Store the hub key (register response is authoritative — it
     *  overwrites a HELLO_ACK bootstrap key on re-pair). */
    fun storeHubPublicKey(context: Context, publicKeyB64: String, keyId: String) {
        secretsPrefs(context).edit()
            .putString(KEY_HUB_PUBLIC_B64, publicKeyB64)
            .putString(KEY_HUB_KEY_ID, keyId)
            .apply()
    }

    /** Clear the hub key (unpair — re-pair brings a new one). */
    fun clearHubPublicKey(context: Context) {
        secretsPrefs(context).edit()
            .remove(KEY_HUB_PUBLIC_B64)
            .remove(KEY_HUB_KEY_ID)
            .apply()
    }

    // ---- Seen hub nonces (M-4 §3.5 — replay protection, persisted) ----

    /** True when this hub nonce was already seen (replay). Entries are
     *  "nonce:seen_at_ms" strings; >10-min entries are pruned here. */
    fun isHubNonceSeen(context: Context, nonce: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        return prunedHubNonces(context, nowMs).any { it.substringBefore(":") == nonce }
    }

    /** Record a hub nonce as seen (call only after the signature
     *  verified — a failed verify must not burn the nonce). Bounded
     *  to 200 entries (oldest dropped first). */
    fun markHubNonceSeen(context: Context, nonce: String, nowMs: Long = System.currentTimeMillis()) {
        val fresh = prunedHubNonces(context, nowMs).toMutableList()
        fresh.add("$nonce:$nowMs")
        while (fresh.size > MAX_HUB_NONCES) fresh.removeAt(0)
        secretsPrefs(context).edit().putStringSet(KEY_HUB_SEEN_NONCES, fresh.toSet()).apply()
    }

    /** Fresh (<=10-min) nonce entries; prunes stale ones (writes back
     *  only when something was pruned). Values never leave this file. */
    private fun prunedHubNonces(context: Context, nowMs: Long): List<String> {
        val prefs = secretsPrefs(context)
        val stored = prefs.getStringSet(KEY_HUB_SEEN_NONCES, emptySet()) ?: emptySet()
        val fresh = stored.mapNotNull { entry ->
            val at = entry.substringAfter(":", "").toLongOrNull() ?: return@mapNotNull null
            if (nowMs - at <= HUB_NONCE_TTL_MS) entry else null
        }
        if (fresh.size != stored.size) {
            prefs.edit().putStringSet(KEY_HUB_SEEN_NONCES, fresh.toSet()).apply()
        }
        return fresh
    }

    // ---- Hub calls (blocking — call from Dispatchers.IO) ----

    /** POST /api/pairing/init {device_id, licence_key}. */
    fun initPairing(context: Context, deviceId: String, licenceKey: String): InitResult {
        if (licenceKey.isBlank()) return InitResult.Err(PairingError.NO_LICENCE)
        val bodyJson = JSONObject()
            .put("device_id", deviceId)
            .put("licence_key", licenceKey)
            .toString()
        val request = Request.Builder()
            .url("$HUB_URL/api/pairing/init")
            .post(bodyJson.toRequestBody("application/json".toMediaType()))
            .build()
        val response = runCatching { httpClient.newCall(request).execute() }
            .getOrElse { return InitResult.Err(PairingError.NETWORK) }
        response.use { resp ->
            val text = runCatching { resp.body?.string() ?: "" }.getOrDefault("")
            return when (resp.code) {
                200 -> {
                    val json = runCatching { JSONObject(text) }.getOrNull()
                        ?: return InitResult.Err(PairingError.SERVER)
                    val token = json.optString("token", "")
                    val code = json.optString("code", "")
                    val expiresAt = json.optLong("expires_at", 0L)
                    if (token.isBlank() || code.isBlank() || expiresAt <= 0L) {
                        return InitResult.Err(PairingError.SERVER)
                    }
                    // 1.32.0 (PAIR-6): a token-store failure (broken
                    // keystore under EncryptedSharedPreferences) is
                    // a KEY_ERROR, not a silent crash.
                    runCatching { storePendingToken(context, token, expiresAt) }
                        .onFailure { return InitResult.Err(PairingError.KEY_ERROR) }
                    InitResult.Ok(code, expiresAt)
                }
                403 -> InitResult.Err(PairingError.LICENCE_INVALID)
                // U10 (R1): 409 device_mismatch — the licence is
                // bound to another device. The hub init route does
                // NOT emit 409 today (hub.ts init: 400/403/429 only;
                // verifyLicenceKey returns a boolean), so this is a
                // defensive branch like the 503 below: if a future
                // device-binding check answers 409, the UI names it
                // instead of showing a generic "Server error".
                409 -> InitResult.Err(PairingError.DEVICE_MISMATCH)
                429 -> InitResult.Err(PairingError.RATE_LIMITED)
                503 -> InitResult.Err(PairingError.CONFIG_MISSING)
                400 -> InitResult.Err(PairingError.BAD_REQUEST)
                else -> InitResult.Err(PairingError.SERVER)
            }
        }
    }

    /** POST /api/pairing/register {token, device_id, public_key}. */
    fun registerPairing(context: Context, deviceId: String): RegisterResult {
        // 1.32.0 (PAIR-6): a token-READ failure (broken keystore
        // under EncryptedSharedPreferences) is a KEY_ERROR — a
        // missing token is NO_PENDING, a failed read is not.
        val pending = runCatching { pendingToken(context) }
            .getOrElse { return RegisterResult.Err(PairingError.KEY_ERROR) }
            ?: return RegisterResult.Err(PairingError.NO_PENDING)
        val (token, _) = pending
        val publicKey = runCatching { publicKeyB64(context) }
            .getOrElse { return RegisterResult.Err(PairingError.KEY_ERROR) }
        val bodyJson = JSONObject()
            .put("token", token)
            .put("device_id", deviceId)
            .put("public_key", publicKey)
            .toString()
        val request = Request.Builder()
            .url("$HUB_URL/api/pairing/register")
            .post(bodyJson.toRequestBody("application/json".toMediaType()))
            .build()
        val response = runCatching { httpClient.newCall(request).execute() }
            .getOrElse { return RegisterResult.Err(PairingError.NETWORK) }
        response.use { resp ->
            val text = runCatching { resp.body?.string() ?: "" }.getOrDefault("")
            return when (resp.code) {
                200 -> {
                    // 1.32.0 (PAIR-6): a token-clear failure AFTER a
                    // successful register must not turn the result
                    // into an error — the pairing IS done.
                    runCatching { clearPendingToken(context) }
                    // M-4 §4.5: the register response carries the hub
                    // public key + key_id (authoritative — overwrites
                    // any HELLO_ACK bootstrap key). Old apps ignore
                    // the extra fields; the key is PUBLIC (base64 raw
                    // 32-byte), so storing it is safe.
                    runCatching {
                        val json = JSONObject(text)
                        val hubKey = json.optString("hub_public_key", "")
                        val hubKeyId = json.optString("key_id", "")
                        if (hubKey.isNotBlank() && hubKeyId.isNotBlank()) {
                            storeHubPublicKey(context, hubKey, hubKeyId)
                        }
                    }
                    RegisterResult.Ok
                }
                403 -> {
                    // One-time token is spent even on failure.
                    runCatching { clearPendingToken(context) }
                    RegisterResult.Err(PairingError.TOKEN_INVALID)
                }
                // U10 (R1): 409 device_mismatch — same defensive
                // branch as init (the hub register route does not
                // emit 409 today: 400/403 only). The pending token
                // is NOT cleared here — unlike a spent/invalid
                // token, a device mismatch says nothing about the
                // token, so the user can retry after releasing the
                // old binding instead of starting pairing over.
                409 -> RegisterResult.Err(PairingError.DEVICE_MISMATCH)
                429 -> RegisterResult.Err(PairingError.RATE_LIMITED)
                400 -> RegisterResult.Err(PairingError.BAD_REQUEST)
                else -> RegisterResult.Err(PairingError.SERVER)
            }
        }
    }

    // ---- R4.1 — pairing auto-flow (licence activation merges it) ----

    /**
     * POST /api/pairing/auto {device_id, licence_key, public_key} —
     * one call that verifies the licence AND registers the device
     * (hub registerDevice, tenant derived from the licence key).
     * No 6-digit code, no second step. Callers keep the manual
     * code path (init + register) as the fallback: auto is a
     * convenience, never a gate — activation must never fail
     * because auto-pairing did.
     *
     * Pure response mapping lives in parseAutoResponse (unit-tested);
     * this function only does the network call + the keypair lookup.
     */
    fun autoPairing(context: Context, deviceId: String, licenceKey: String): AutoResult {
        if (licenceKey.isBlank()) return AutoResult.Err(PairingError.NO_LICENCE)
        val publicKey = runCatching { publicKeyB64(context) }
            .getOrElse { return AutoResult.Err(PairingError.KEY_ERROR) }
        val bodyJson = JSONObject()
            .put("device_id", deviceId)
            .put("licence_key", licenceKey)
            .put("public_key", publicKey)
            .toString()
        val request = Request.Builder()
            .url("$HUB_URL/api/pairing/auto")
            .post(bodyJson.toRequestBody("application/json".toMediaType()))
            .build()
        val response = runCatching { httpClient.newCall(request).execute() }
            .getOrElse { return AutoResult.Err(PairingError.NETWORK) }
        response.use { resp ->
            val text = runCatching { resp.body?.string() ?: "" }.getOrDefault("")
            val result = parseAutoResponse(resp.code, text)
            if (result is AutoResult.Ok) {
                // Same hub-key store as register (M-4 §4.5): the auto
                // response carries hub_public_key + key_id when the
                // hub has one. Absent fields = old hub, ignore.
                runCatching {
                    val json = JSONObject(text)
                    val hubKey = json.optString("hub_public_key", "")
                    val hubKeyId = json.optString("key_id", "")
                    if (hubKey.isNotBlank() && hubKeyId.isNotBlank()) {
                        storeHubPublicKey(context, hubKey, hubKeyId)
                    }
                }
            }
            return result
        }
    }

    /** Pure mapping of the /api/pairing/auto response (no I/O). */
    fun parseAutoResponse(httpCode: Int, bodyText: String): AutoResult {
        return when (httpCode) {
            200 -> {
                val json = runCatching { JSONObject(bodyText) }.getOrNull()
                    ?: return AutoResult.Err(PairingError.SERVER)
                if (!json.optBoolean("ok", false) || !json.optBoolean("paired", false)) {
                    return AutoResult.Err(PairingError.SERVER)
                }
                AutoResult.Ok(json.optString("tenant_id", ""))
            }
            403 -> {
                // licence_invalid vs device_limit — the error string
                // decides; an unknown 403 is a licence failure.
                val json = runCatching { JSONObject(bodyText) }.getOrNull()
                if (json?.optString("error", "") == "device_limit") {
                    AutoResult.Err(PairingError.DEVICE_LIMIT)
                } else {
                    AutoResult.Err(PairingError.LICENCE_INVALID)
                }
            }
            429 -> AutoResult.Err(PairingError.RATE_LIMITED)
            400 -> AutoResult.Err(PairingError.BAD_REQUEST)
            else -> AutoResult.Err(PairingError.SERVER)
        }
    }
}

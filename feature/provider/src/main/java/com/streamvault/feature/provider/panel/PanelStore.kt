package com.streamvault.feature.provider.panel

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class StoredMapping(val panelId: String, val localProviderId: Long, val fingerprint: String)

@Serializable
data class PanelState(
    val code: String? = null,
    val token: String? = null,
    val everActive: Boolean = false,
    val activeExpiresAt: String? = null,
    val stableIdentity: Boolean = false,
    val mappings: List<StoredMapping> = emptyList()
) {
    override fun toString(): String = "PanelState(enrolled=${code != null}, mappings=${mappings.size})"
}

interface PanelStore {
    fun read(): PanelState
    fun write(state: PanelState)
}

class InMemoryPanelStore(var state: PanelState = PanelState()) : PanelStore {
    override fun read() = state
    override fun write(state: PanelState) { this.state = state }
}

/** AES-GCM envelope under an Android Keystore key, atomic file in no-backup storage. Never erases on key loss. */
class KeystorePanelStore(context: Context) : PanelStore {
    private val alias = "${context.packageName}.panel.v2"
    private val file = AtomicFile(File(context.noBackupFilesDir, "alaa-panel-state.bin"))
    private val json = Json { ignoreUnknownKeys = true }

    override fun read(): PanelState {
        if (!hasStoredEnvelope()) return PanelState()
        val raw = file.openRead().use { it.readBytes() }
        if (raw.size < 30 || raw[0].toInt() != 1) throw IllegalStateException("Invalid envelope")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 1, 12))
        c.updateAAD(alias.toByteArray())
        return json.decodeFromString(PanelState.serializer(), String(c.doFinal(raw, 13, raw.size - 13)))
    }

    override fun write(state: PanelState) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        c.updateAAD(alias.toByteArray())
        val enc = c.doFinal(json.encodeToString(PanelState.serializer(), state).toByteArray())
        val out = file.startWrite()
        try {
            out.write(1); out.write(c.iv); out.write(enc)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out); throw e
        }
    }

    private fun hasStoredEnvelope(): Boolean = file.baseFile.exists() ||
        File(file.baseFile.path + ".bak").exists()

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias(alias)) {
            if (hasStoredEnvelope()) throw IllegalStateException("Panel key lost; admin-assisted recovery required")
            val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            g.init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build()
            )
            return g.generateKey()
        }
        return ks.getKey(alias, null) as SecretKey
    }
}

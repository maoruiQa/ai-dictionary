package dev.aidict.app.data

import android.content.Context
import android.util.Base64
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager

/**
 * API Key、GitHub token 等敏感信息：Tink AES-256-GCM 加密，主密钥在 Android Keystore 里。
 * 加密后的值放在单独的 SharedPreferences 文件中，且不参与系统备份（见 backup_rules）。
 */
class SecretStore(context: Context) {
    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    private val aead: Aead by lazy {
        AeadConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(context, "aidict_keyset", "aidict_keyset_prefs")
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri("android-keystore://aidict_master_key")
            .build()
            .keysetHandle
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    fun get(name: String): String? {
        val enc = prefs.getString(name, null) ?: return null
        return runCatching {
            String(aead.decrypt(Base64.decode(enc, Base64.NO_WRAP), name.toByteArray()), Charsets.UTF_8)
        }.getOrNull()
    }

    fun put(name: String, value: String?) {
        if (value.isNullOrBlank()) {
            prefs.edit().remove(name).apply()
            return
        }
        val enc = aead.encrypt(value.trim().toByteArray(Charsets.UTF_8), name.toByteArray())
        prefs.edit().putString(name, Base64.encodeToString(enc, Base64.NO_WRAP)).apply()
    }

    fun has(name: String) = prefs.contains(name)

    companion object {
        /** 旧版设置，仅用于迁移到 [cloudKey]。 */
        const val CLAUDE = "claude_api_key"
        const val OPENAI_PREFIX = "openai_key_"
        const val DEEPL = "deepl_key"
        const val BAIDU_APPID = "baidu_appid"
        const val BAIDU_SECRET = "baidu_secret"
        const val GITHUB_TOKEN = "github_token"
        const val TTS_API_KEY = "tts_api_key"

        /** 每个云端 AI 配置各自的 Key。 */
        fun cloudKey(profileId: String) = "cloud_key_$profileId"
    }
}

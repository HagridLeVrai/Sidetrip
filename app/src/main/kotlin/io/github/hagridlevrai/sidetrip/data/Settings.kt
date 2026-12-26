package io.github.hagridlevrai.sidetrip.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Colour everything else is derived from, or the wallpaper's (Android 12 and later). */
sealed interface Accent {
    data object Wallpaper : Accent

    data class Fixed(val argb: Int) : Accent

    companion object {
        val Default = Fixed(0xFF005AC2.toInt())
    }
}

data class Settings(
    val account: Account? = null,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val accent: Accent = Accent.Default,
    val autoFix: Boolean = true,
    /** Minutes between two checks in the background, 0 for never. */
    val syncMinutes: Int = 15,
    /** True once the permissions have been explained. */
    val onboarded: Boolean = false,
)

/** Encrypts the token before it touches the disk. */
interface SecretBox {
    fun seal(plain: String): String

    fun open(sealed: String): String?
}

class SettingsStore(private val prefs: SharedPreferences, private val box: SecretBox) {
    constructor(context: Context) : this(
        context.getSharedPreferences("settings", Context.MODE_PRIVATE),
        KeystoreBox(),
    )

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings.asStateFlow()
    val current: Settings get() = _settings.value

    fun update(change: (Settings) -> Settings) {
        val next = change(current)
        prefs.edit {
            if (next.account != current.account) {
                putString("repo", next.account?.repo)
                putString("login", next.account?.login)
                putString("token", next.account?.token?.let(box::seal))
            }
            putString("theme", next.theme.name)
            when (val accent = next.accent) {
                Accent.Wallpaper -> putString("accent", "wallpaper")
                is Accent.Fixed -> putString("accent", "#%08X".format(accent.argb))
            }
            putBoolean("autoFix", next.autoFix)
            putInt("syncMinutes", next.syncMinutes)
            putBoolean("onboarded", next.onboarded)
        }
        _settings.value = next
    }

    /** Last app opened from Sidetrip: a screenshot shared next is probably about it. */
    var lastLaunched: String?
        get() = prefs.getString("lastLaunched", null)
        set(value) = prefs.edit { putString("lastLaunched", value) }

    /** Tells our own notifications from an intent forged by another app. */
    val privateKey: String by lazy {
        prefs.getString("privateKey", null) ?: UUID.randomUUID().toString().also { key -> prefs.edit { putString("privateKey", key) } }
    }

    /** Points already checked by the tester for one version. */
    fun checks(appId: String, versionCode: Long): Set<String> =
        prefs.getStringSet("checks/$appId/$versionCode", emptySet()).orEmpty()

    fun setChecks(appId: String, versionCode: Long, done: Set<String>) {
        prefs.edit { putStringSet("checks/$appId/$versionCode", done) }
    }

    private fun read(): Settings {
        val repo = prefs.getString("repo", null)
        val token = prefs.getString("token", null)?.let(box::open)
        val accent = prefs.getString("accent", null)
        return Settings(
            account = if (repo != null && token != null) Account(repo, token, prefs.getString("login", null).orEmpty()) else null,
            theme = ThemeMode.entries.firstOrNull { it.name == prefs.getString("theme", null) } ?: ThemeMode.SYSTEM,
            accent = when {
                accent == "wallpaper" -> Accent.Wallpaper
                accent != null && accent.startsWith("#") -> Accent.Fixed(accent.drop(1).toLong(16).toInt())
                else -> Accent.Default
            },
            autoFix = prefs.getBoolean("autoFix", true),
            syncMinutes = prefs.getInt("syncMinutes", 15),
            onboarded = prefs.getBoolean("onboarded", false),
        )
    }
}

/** AES key that never leaves the phone's secure storage. */
class KeystoreBox(private val alias: String = "sidetrip-token") : SecretBox {
    override fun seal(plain: String): String {
        val cipher = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    override fun open(sealed: String): String? = runCatching {
        val bytes = Base64.decode(sealed, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(MODE)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV))
        cipher.doFinal(bytes, IV, bytes.size - IV).decodeToString()
    }.getOrNull()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val MODE = "AES/GCM/NoPadding"
        const val IV = 12
    }
}

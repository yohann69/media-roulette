package com.yohann69.mediaroulette.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.core.content.edit
import com.yohann69.mediaroulette.net.AppJson

const val MAX_NAME_LENGTH = 16

/** Chat apps that fill the gallery with what others sent. [folder] is found in all their paths, whatever the version. */
enum class ChatApp(val folder: String) { WhatsApp("whatsapp"), Telegram("telegram") }

/** The few things remembered between games. */
class Prefs(private val context: Context) {
    private val prefs = context.getSharedPreferences("game", Context.MODE_PRIVATE)

    init { if (!prefs.contains(MIGRATED)) migrate() }

    var username: String
        get() = prefs.getString("username", "").orEmpty()
        set(value) = prefs.edit { putString("username", value.take(MAX_NAME_LENGTH).trim()) }

    /** Albums (MediaStore bucket ids) the game never picks from. */
    var excludedAlbums: Set<String>
        get() = prefs.getStringSet("excludedAlbums", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet("excludedAlbums", value) }

    /** Chat apps whose folders the game may use. None at first: those photos are rarely ours, and often private. */
    var allowedChats: Set<ChatApp>
        get() = prefs.getStringSet("allowedChats", emptySet()).orEmpty().mapNotNull { name -> ChatApp.entries.find { it.name == name } }.toSet()
        set(value) = prefs.edit { putStringSet("allowedChats", value.map { it.name }.toSet()) }

    /**
     * Phones updated from the React Native app keep their name and, above all, the albums
     * they excluded: those must never come back into the game because of an update.
     */
    private fun migrate() {
        val file = context.getDatabasePath("RKStorage")
        if (file.exists()) runCatching {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                fun read(key: String): String? = listOf("@mediaroulette:", "@photoroulette:").firstNotNullOfOrNull { prefix ->
                    db.rawQuery("SELECT value FROM catalystLocalStorage WHERE key = ?", arrayOf(prefix + key))
                        .use { if (it.moveToFirst()) it.getString(0) else null }
                }
                read("username")?.let { username = it }
                read("excludedAlbums")?.let { excludedAlbums = AppJson.decodeFromString<Set<String>>(it) }
            }
        }.onFailure { return } // Try again next time rather than forget the exclusions.
        prefs.edit { putBoolean(MIGRATED, true) }
    }

    private companion object { const val MIGRATED = "migratedFromReactNative" }
}

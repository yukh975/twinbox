package net.yukh.twinbox.smb

import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.yukh.twinbox.data.Share
import java.io.File

/** Кэш можно удалить штатной очисткой Android. У видео с новой датой или размером другой ключ. */
class SmbMediaCache(directory: File) {
    private val file = File(directory, "smb-info.db")
    private val lock = Any()
    private var connection: SQLiteDatabase? = null
    private val db: SQLiteDatabase get() = connection ?: run {
        SQLiteDatabase.openOrCreateDatabase(file, null).apply {
            execSQL("CREATE TABLE IF NOT EXISTS info (id TEXT UNIQUE, duration INTEGER, width INTEGER, height INTEGER)")
        }.also { connection = it }
    }

    val bytes get() = synchronized(lock) { file.length() }

    fun expire(cutoff: Long) = synchronized(lock) {
        if (connection == null && file.exists() && file.lastModified() < cutoff)
            SQLiteDatabase.deleteDatabase(file)
    }

    fun clear() = synchronized(lock) {
        connection?.close()
        connection = null
        check(!file.exists() || SQLiteDatabase.deleteDatabase(file))
    }

    private fun key(share: Share, item: SmbItem) =
        "${share.id}|${item.path}|${item.size}|${item.mtime}"

    suspend fun cached(share: Share, files: List<SmbItem>) = withContext(Dispatchers.IO) {
        val result = mutableMapOf<SmbItem, SmbMediaInfo>()
        if (files.isEmpty()) return@withContext result
        try {
            synchronized(lock) {
                for (file in files) {
                    db.rawQuery("SELECT duration, width, height FROM info WHERE id=?", arrayOf(key(share, file))).use {
                        if (it.moveToFirst()) {
                            result[file] = SmbMediaInfo(
                                it.getLong(0).takeIf { value -> value > 0 },
                                it.getInt(1).takeIf { value -> value > 0 },
                                it.getInt(2).takeIf { value -> value > 0 },
                            )
                        }
                    }
                }
            }
        } catch (_: android.database.SQLException) {
            // Если кэш недоступен, читаем характеристики с сервера.
        }
        result
    }

    suspend fun save(share: Share, item: SmbItem, info: SmbMediaInfo) = withContext(Dispatchers.IO) {
        try {
            synchronized(lock) {
                db.execSQL(
                    "INSERT OR REPLACE INTO info (id,duration,width,height) VALUES (?,?,?,?)",
                    arrayOf(key(share, item), info.durationMs, info.width, info.height),
                )
                db.execSQL("DELETE FROM info WHERE rowid <= (SELECT rowid FROM info ORDER BY rowid DESC LIMIT 1 OFFSET 1000)")
            }
        } catch (_: android.database.SQLException) {
            // На экране всё равно показываем уже прочитанные сведения.
        }
    }
}

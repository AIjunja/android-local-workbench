package dev.mobileworkbench

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dev.mobileworkbench.engine.EnginePrivacy
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Line(val role: String, val body: String)
data class Conversation(
    val id: String = UUID.randomUUID().toString(),
    val project: String,
    val title: String = "새 대화",
    val remote: String? = null,
    val messages: List<Line> = emptyList(),
    val state: String = "",
    val updated: Long = System.currentTimeMillis()
)
data class Record(val title: String, val detail: String, val time: Long)

internal class ConversationStore(context: Context) : SQLiteOpenHelper(context, "pocket.db", null, 1) {
    private val vault by lazy {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "mobileworkbench-v1"
        store.getKey(alias, null) as? SecretKey ?: KeyGenerator
            .getInstance("AES", "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build())
            }.generateKey()
    }
    private fun encrypt(id: String, text: String) = Cipher.getInstance("AES/GCM/NoPadding").run {
        init(Cipher.ENCRYPT_MODE, vault)
        updateAAD(id.toByteArray())
        iv + doFinal(text.toByteArray())
    }
    private fun decrypt(id: String, bytes: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").run {
        init(Cipher.DECRYPT_MODE, vault, GCMParameterSpec(128, bytes, 0, 12))
        updateAAD(id.toByteArray())
        doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE threads(id TEXT PRIMARY KEY, updated INTEGER, data BLOB NOT NULL)")
        db.execSQL("CREATE TABLE audit(id TEXT PRIMARY KEY, updated INTEGER, data BLOB NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private fun put(table: String, id: String, updated: Long, json: JSONObject) {
        val row = ContentValues().apply {
            put("id", id)
            put("updated", updated)
            put("data", encrypt(id, json.toString()))
        }
        check(writableDatabase.insertWithOnConflict(table, null, row, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
    }

    fun save(chat: Conversation) {
        val lines = JSONArray()
        var left = 360_000
        val tail = chat.messages.asReversed().takeWhile {
            left -= it.body.length
            left >= 0
        }
        tail.asReversed().forEach {
            lines.put(JSONArray().put(it.role).put(EnginePrivacy.mask(it.body)))
        }
        put("threads", chat.id, chat.updated, JSONObject().put("project", chat.project)
            .put("name", EnginePrivacy.mask(chat.title)).put("session", chat.remote)
            .put("state", chat.state).put("lines", lines))
    }

    fun log(v: Record) {
        put("audit", UUID.randomUUID().toString(), v.time, JSONObject()
            .put("name", v.title).put("detail", EnginePrivacy.mask(v.detail.take(280))))
        writableDatabase.execSQL("DELETE FROM audit WHERE id NOT IN (SELECT id FROM audit ORDER BY updated DESC LIMIT 150)")
    }

    private fun <T> rows(table: String, make: (String, Long, JSONObject) -> T): List<T> {
        return readableDatabase.rawQuery("SELECT id,updated,data FROM $table ORDER BY updated DESC", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val data = JSONObject(decrypt(id, c.getBlob(2)))
                    add(make(id, c.getLong(1), data))
                }
            }
        }
    }

    fun chats() = rows("threads") { id, date, j ->
        val lines = j.getJSONArray("lines")
        val state = j.optString("state")
        Conversation(id, j.getString("project"), j.getString("name"), j.optString("session").ifBlank { null },
            List(lines.length()) { i -> lines.getJSONArray(i).let { Line(it.getString(0), it.getString(1)) } },
            if (state == "진행 중") "실행 중 연결 끊김" else state, date)
    }
    fun records() = rows("audit") { _, time, j -> Record(j.getString("name"), j.getString("detail"), time) }
}

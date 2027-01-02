package com.abdullah.jalees

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteProgram
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import jalees.base.JObj
import jalees.novels.Secrets
import jalees.novels.Sql
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The novels' database on the phone. */
class PhoneSql(f: File) : Sql {
    private val db = SQLiteDatabase.openOrCreateDatabase(f.apply { parentFile?.mkdirs() }, null).apply { setForeignKeyConstraintsEnabled(true); enableWriteAheadLogging() }
    private fun SQLiteProgram.put(a: Array<out Any?>) = a.forEachIndexed { i, v -> val n = i + 1; when (v) { null -> bindNull(n); is Boolean -> bindLong(n, if (v) 1 else 0); is Double -> bindDouble(n, v); is Float -> bindDouble(n, v.toDouble()); is Number -> bindLong(n, v.toLong()); is ByteArray -> bindBlob(n, v); else -> bindString(n, v.toString()) } }
    override fun run(sql: String, vararg args: Any?): Long = try { db.compileStatement(sql).use { s -> s.put(args); if (sql.startsWith("INSERT", true)) s.executeInsert().coerceAtLeast(0) else { s.execute(); 0 } } } catch (e: android.database.SQLException) { android.util.Log.w("jalees", "db: ${e.message} — ${sql.take(120)}"); 0 }
    // (Android's own query binds everything as words: a number compared with a sum would then never be equal)
    override fun query(sql: String, vararg args: Any?): List<JObj> = try { db.rawQueryWithFactory({ _, d, t, q -> q.put(args); SQLiteCursor(d, t, q) }, sql, null, "").use { c -> val names = c.columnNames; val out = ArrayList<JObj>(c.count)
        while (c.moveToNext()) out.add(LinkedHashMap<String, Any?>().apply { for (i in names.indices) when (c.getType(i)) { Cursor.FIELD_TYPE_INTEGER -> put(names[i], c.getLong(i)); Cursor.FIELD_TYPE_FLOAT -> put(names[i], c.getDouble(i)); Cursor.FIELD_TYPE_STRING -> put(names[i], c.getString(i)); Cursor.FIELD_TYPE_BLOB -> put(names[i], c.getBlob(i)) } }); out } } catch (e: android.database.SQLException) { android.util.Log.w("jalees", "db: ${e.message} — ${sql.take(120)}"); emptyList() }
    override fun together(body: () -> Unit) { db.beginTransaction(); try { body(); db.setTransactionSuccessful() } finally { db.endTransaction() } }
    override var version: Int get() = db.version; set(v) { db.version = v }
}

/** His server's token and his keys: locked with a key the phone's own keystore holds, and left out of Android's backups. */
class PhoneSecrets(c: Context) : Secrets {
    private val kept = c.getSharedPreferences("secrets", Context.MODE_PRIVATE)
    private fun key(): SecretKey { val s = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }; (s.getKey("jalees", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(KeyGenParameterSpec.Builder("jalees", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()) }.generateKey() }
    override fun get(k: String): String? = try { kept.getString(k, null)?.let { Base64.decode(it, Base64.NO_WRAP) }?.let { d -> Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, d, 0, 12)); doFinal(d, 12, d.size - 12).toString(Charsets.UTF_8) } } } catch (_: Exception) { null }
    override fun set(k: String, v: String?) { if (v == null) { kept.edit().remove(k).apply(); return }; try { Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, key()); kept.edit().putString(k, Base64.encodeToString(iv + doFinal(v.toByteArray()), Base64.NO_WRAP)).apply() } } catch (_: Exception) {} }
}

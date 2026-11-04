package com.moneytracker.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest

data class Txn(
    val id: Long,
    val ts: Long,
    val amount: Double,
    val isDebit: Boolean,
    val merchant: String,
    val category: String,
    val source: String,
    val upi: String?,
    val ref: String?,
    val note: String?
)

/** Local database. Everything stays on the phone. */
class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "money.db", null, 2) {

    companion object {
        @Volatile
        private var inst: Db? = null

        fun get(ctx: Context): Db {
            val existing = inst
            if (existing != null) return existing
            return synchronized(this) {
                inst ?: Db(ctx.applicationContext).also { inst = it }
            }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE txns (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "ts INTEGER NOT NULL, " +
                "amount REAL NOT NULL, " +
                "debit INTEGER NOT NULL, " +
                "merchant TEXT NOT NULL, " +
                "category TEXT NOT NULL, " +
                "source TEXT NOT NULL, " +
                "hash TEXT, " +
                "upi TEXT, " +
                "ref TEXT, " +
                "note TEXT)"
        )
        db.execSQL("CREATE INDEX idx_txns_ts ON txns(ts)")
        db.execSQL("CREATE TABLE meta (k TEXT PRIMARY KEY, v TEXT)")
        db.execSQL("CREATE TABLE payees (upi TEXT PRIMARY KEY, name TEXT NOT NULL, kind TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE txns ADD COLUMN upi TEXT")
            db.execSQL("ALTER TABLE txns ADD COLUMN ref TEXT")
            db.execSQL("ALTER TABLE txns ADD COLUMN note TEXT")
            db.execSQL("CREATE TABLE IF NOT EXISTS payees (upi TEXT PRIMARY KEY, name TEXT NOT NULL, kind TEXT NOT NULL)")
            // SMS entries are cleared; the app re-imports them (now with reference numbers).
            db.execSQL("DELETE FROM txns WHERE source='SMS'")
            db.execSQL("DELETE FROM meta WHERE k IN ('bal','bal_ts')")
        }
    }

    private fun sha(s: String): String {
        val d = MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
        return d.joinToString("") { "%02x".format(it) }
    }

    private fun kindCategory(kind: String): String = if (kind == "Friend") "Friends" else "Shopping"

    // ---- meta (balance) ----

    private fun getMeta(db: SQLiteDatabase, k: String): String? {
        val c = db.rawQuery("SELECT v FROM meta WHERE k=?", arrayOf(k))
        return c.use { if (it.moveToFirst()) it.getString(0) else null }
    }

    private fun setMeta(db: SQLiteDatabase, k: String, v: String) {
        db.execSQL("INSERT OR REPLACE INTO meta(k, v) VALUES(?, ?)", arrayOf<Any>(k, v))
    }

    private fun applyBalance(db: SQLiteDatabase, ts: Long, p: Parsed) {
        val curTs = getMeta(db, "bal_ts")?.toLongOrNull() ?: 0L
        val cur = getMeta(db, "bal")?.toDoubleOrNull()
        if (ts < curTs) return
        val smsBalance = p.balance
        if (smsBalance != null) {
            setMeta(db, "bal", smsBalance.toString())
            setMeta(db, "bal_ts", ts.toString())
        } else if (cur != null) {
            val next = if (p.isDebit) cur - p.amount else cur + p.amount
            setMeta(db, "bal", next.toString())
            setMeta(db, "bal_ts", ts.toString())
        }
    }

    @Synchronized
    fun balance(): Pair<Double, Long>? {
        val db = readableDatabase
        val b = getMeta(db, "bal")?.toDoubleOrNull() ?: return null
        val t = getMeta(db, "bal_ts")?.toLongOrNull() ?: 0L
        return Pair(b, t)
    }

    @Synchronized
    fun setBalance(v: Double) {
        val db = writableDatabase
        setMeta(db, "bal", v.toString())
        setMeta(db, "bal_ts", System.currentTimeMillis().toString())
    }

    // ---- transactions ----

    /** Returns false if this message was already recorded. */
    @Synchronized
    fun addFromSms(ts: Long, body: String, p: Parsed): Boolean {
        val db = writableDatabase
        val h = sha(body.trim())
        db.rawQuery("SELECT 1 FROM txns WHERE hash=? AND ABS(ts-$ts)<600000 LIMIT 1", arrayOf(h)).use { c ->
            if (c.moveToFirst()) return false
        }
        val r = p.ref
        if (r != null) {
            db.rawQuery("SELECT 1 FROM txns WHERE ref=? LIMIT 1", arrayOf(r)).use { c ->
                if (c.moveToFirst()) return false
            }
        }

        var merchant = p.merchant
        var category = p.category
        val u = p.upi
        if (u != null) {
            db.rawQuery("SELECT name, kind FROM payees WHERE upi=?", arrayOf(u)).use { c ->
                if (c.moveToFirst()) {
                    merchant = c.getString(0)
                    if (p.isDebit) category = kindCategory(c.getString(1))
                }
            }
        }

        val cv = ContentValues()
        cv.put("ts", ts)
        cv.put("amount", p.amount)
        cv.put("debit", if (p.isDebit) 1 else 0)
        cv.put("merchant", merchant)
        cv.put("category", category)
        cv.put("source", "SMS")
        cv.put("hash", h)
        cv.put("upi", u)
        cv.put("ref", r)
        db.insert("txns", null, cv)
        applyBalance(db, ts, p)
        return true
    }

    @Synchronized
    fun addManual(ts: Long, amount: Double, isDebit: Boolean, note: String, category: String) {
        val cv = ContentValues()
        cv.put("ts", ts)
        cv.put("amount", amount)
        cv.put("debit", if (isDebit) 1 else 0)
        cv.put("merchant", note)
        cv.put("category", category)
        cv.put("source", "MANUAL")
        writableDatabase.insert("txns", null, cv)
    }

    @Synchronized
    fun setCategory(id: Long, category: String) {
        val cv = ContentValues()
        cv.put("category", category)
        writableDatabase.update("txns", cv, "id=?", arrayOf(id.toString()))
    }

    @Synchronized
    fun setNote(id: Long, note: String) {
        val cv = ContentValues()
        cv.put("note", note)
        writableDatabase.update("txns", cv, "id=?", arrayOf(id.toString()))
    }

    @Synchronized
    fun rename(id: Long, name: String) {
        val cv = ContentValues()
        cv.put("merchant", name)
        writableDatabase.update("txns", cv, "id=?", arrayOf(id.toString()))
    }

    /** Names a UPI id (friend or shop) and updates every payment to it, past and future. */
    @Synchronized
    fun setPayee(upi: String, name: String, kind: String) {
        val db = writableDatabase
        db.execSQL("INSERT OR REPLACE INTO payees(upi, name, kind) VALUES(?, ?, ?)", arrayOf<Any>(upi, name, kind))
        db.execSQL("UPDATE txns SET merchant=? WHERE upi=?", arrayOf<Any>(name, upi))
        db.execSQL("UPDATE txns SET category=? WHERE upi=? AND debit=1", arrayOf<Any>(kindCategory(kind), upi))
    }

    @Synchronized
    fun delete(id: Long) {
        writableDatabase.delete("txns", "id=?", arrayOf(id.toString()))
    }

    @Synchronized
    fun list(from: Long, to: Long): List<Txn> {
        val out = ArrayList<Txn>()
        readableDatabase.rawQuery(
            "SELECT id, ts, amount, debit, merchant, category, source, upi, ref, note FROM txns " +
                "WHERE ts>=$from AND ts<$to ORDER BY ts DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Txn(
                        c.getLong(0), c.getLong(1), c.getDouble(2), c.getInt(3) == 1,
                        c.getString(4), c.getString(5), c.getString(6),
                        c.getString(7), c.getString(8), c.getString(9)
                    )
                )
            }
        }
        return out
    }

    /** Returns (income, spent) for the period. */
    @Synchronized
    fun totals(from: Long, to: Long): Pair<Double, Double> {
        var income = 0.0
        var spent = 0.0
        readableDatabase.rawQuery(
            "SELECT debit, SUM(amount) FROM txns WHERE ts>=$from AND ts<$to GROUP BY debit",
            null
        ).use { c ->
            while (c.moveToNext()) {
                if (c.getInt(0) == 1) spent = c.getDouble(1) else income = c.getDouble(1)
            }
        }
        return Pair(income, spent)
    }

    @Synchronized
    fun categoryTotals(from: Long, to: Long): List<Pair<String, Double>> {
        val out = ArrayList<Pair<String, Double>>()
        readableDatabase.rawQuery(
            "SELECT category, SUM(amount) AS s FROM txns WHERE debit=1 AND ts>=$from AND ts<$to " +
                "GROUP BY category ORDER BY s DESC",
            null
        ).use { c ->
            while (c.moveToNext()) out.add(Pair(c.getString(0), c.getDouble(1)))
        }
        return out
    }
}

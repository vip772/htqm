package com.hongtai.qimao.data

import android.content.Context
import android.database.Cursor
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.content.contentValuesOf
import androidx.core.database.sqlite.transaction
import java.time.Clock
import java.time.LocalDateTime

internal const val PEOPLE = "p.id,p.name,p.phone,p.star,p.tag,p.removed"
internal const val VISITS = "v.id,v.person,v.at,v.created,v.kind,v.model,v.budget,v.note"
internal const val PHOTO_COUNT = "(SELECT COUNT(*) FROM visit_photos i WHERE i.visit=v.id)"
internal const val TASKS = "t.id,t.person,t.due,t.done,t.result,t.note"
internal const val ACTIVE_TASKS = "tasks t JOIN people p ON p.id=t.person WHERE p.removed IS NULL"

internal fun <T> SQLiteDatabase.select(
    sql: String, args: List<String> = emptyList(), read: Cursor.() -> T
): List<T> = rawQuery(sql, args.toTypedArray()).use { c ->
    buildList { while (c.moveToNext()) add(read(c)) }
}

internal fun SQLiteDatabase.number(sql: String, vararg args: String): Long =
    DatabaseUtils.longForQuery(this, sql, args)
internal fun Cursor.optionalLong(i: Int) = if (isNull(i)) null else getLong(i)
internal fun Cursor.person() = Person(getLong(0), getString(1), getString(2), getInt(3) == 1, getString(4), optionalLong(5))
internal fun Cursor.visit(i: Int = 0, photoCount: Int = 0) = Visit(
    getLong(i), getLong(i + 1), LocalDateTime.parse(getString(i + 2), stampFormat), getLong(i + 3),
    Kind.valueOf(getString(i + 4)), getString(i + 5), getString(i + 6), getString(i + 7), photoCount
)
internal fun Cursor.task(i: Int = 0) = Task(getLong(i), getLong(i + 1), getLong(i + 2),
    optionalLong(i + 3), getString(i + 4), getString(i + 5))

/** One helper per application. All calls (including reads and backups) run off the main thread. */
class Store(context: Context, name: String? = "showroom.db", private val clock: Clock = Clock.systemUTC()) :
    SQLiteOpenHelper(context.applicationContext, name, null, 2) {
    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE people (
            id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, phone TEXT NOT NULL UNIQUE,
            star INTEGER NOT NULL DEFAULT 0 CHECK(star IN (0,1)), tag TEXT NOT NULL DEFAULT '', removed INTEGER
        )""")
        db.execSQL("""CREATE TABLE visits (
            id INTEGER PRIMARY KEY AUTOINCREMENT, person INTEGER NOT NULL REFERENCES people(id) ON DELETE CASCADE,
            at TEXT NOT NULL, created INTEGER NOT NULL, kind TEXT NOT NULL, model TEXT NOT NULL,
            budget TEXT NOT NULL, note TEXT NOT NULL
        )""")
        db.createPhotoTable()
        db.execSQL("CREATE INDEX visit_date ON visits(at DESC,id DESC)")
        db.execSQL("CREATE INDEX visit_customer ON visits(person,at DESC,id DESC)")
        db.execSQL("""CREATE TABLE tasks (
            id INTEGER PRIMARY KEY AUTOINCREMENT, person INTEGER NOT NULL REFERENCES people(id) ON DELETE CASCADE,
            due INTEGER NOT NULL, done INTEGER, result TEXT NOT NULL DEFAULT '', note TEXT NOT NULL DEFAULT '',
            notified INTEGER NOT NULL DEFAULT 0
        )""")
        db.execSQL("CREATE INDEX task_due ON tasks(done,due)")
        db.execSQL("CREATE INDEX task_customer ON tasks(person,due)")
        db.execSQL("CREATE TABLE choices(book TEXT NOT NULL,value TEXT NOT NULL,PRIMARY KEY(book,value))")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        check(oldVersion == 1 && newVersion == 2) { "Missing migration: $oldVersion → $newVersion" }
        db.createPhotoTable()
    }

    fun findPhone(input: String): Person? {
        val key = phoneKey(input) ?: return null
        return readableDatabase.select("SELECT $PEOPLE FROM people p WHERE p.phone=?", listOf(key)) { person() }.singleOrNull()
    }

    fun person(id: Long): Person = readableDatabase.select(
        "SELECT $PEOPLE FROM people p WHERE p.id=? AND p.removed IS NULL", listOf(id.toString())
    ) { person() }.singleOrNull() ?: throw InputError("客户不存在或已移至回收站")

    fun visit(id: Long, customer: Long): Visit = readableDatabase.select(
        "SELECT $VISITS,$PHOTO_COUNT FROM visits v WHERE v.id=? AND v.person=?", listOf("$id", "$customer")
    ) { visit(photoCount = getInt(8)) }.singleOrNull() ?: throw InputError("未找到这次进店记录")

    /** A repeated phone must be explicitly linked by ID; a stale lookup never silently merges people. */
    fun save(
        draft: Draft, existing: Long? = null, editing: Long? = null, photos: List<VisitPhoto>? = null
    ): Long = writableDatabase.transaction {
        val stamp = clock.millis()
        val now = stamp.localTime()
        draft.validate(now)
        val phone = requireNotNull(phoneKey(draft.phone))
        val found = findPhone(phone)
        checkInput(found?.removed == null, "该电话在回收站中，请先恢复客户")
        checkInput(found?.id == existing, "号码已登记或档案已变化，请核对后再保存")
        checkInput(found == null || found.name == draft.name.trim(), "姓名不一致，请确认已有档案")
        val owner = existing ?: insertOrThrow("people", null, contentValuesOf(
            "name" to draft.name.trim(), "phone" to phone, "tag" to draft.tag.trim()
        ))
        val at = draft.day.atTime(draft.time ?: now.toLocalTime()).format(stampFormat)
        val values = contentValuesOf(
            "at" to at, "kind" to requireNotNull(draft.kind).name, "model" to draft.model.trim(),
            "budget" to draft.budget.trim(), "note" to draft.note.trim()
        )
        val visitId = if (editing == null) {
            values.put("person", owner)
            values.put("created", stamp)
            val id = insertOrThrow("visits", null, values)
            draft.followAt?.let { insertPlan(owner, it, stamp) }
            id
        } else {
            checkInput(existing != null && draft.followAt == null, "只能修改原客户的进店记录")
            checkInput(update("visits", values, "id=? AND person=?", arrayOf("$editing", "$owner")) == 1, "进店记录已变化")
            editing
        }
        if (photos != null) savePhotos(visitId, photos)
        owner
    }

    fun updatePerson(id: Long, name: String, phone: String, tag: String) = writableDatabase.transaction {
        val key = phoneKey(phone) ?: throw InputError("请输入有效电话")
        checkInput(name.isNotBlank() && name.length <= 60 && tag.length <= 40, "请核对姓名和标签")
        val used = findPhone(key)
        checkInput(used == null || used.id == id, "该电话已关联其他档案（包括回收站）")
        val values = contentValuesOf("name" to name.trim(), "phone" to key, "tag" to tag.trim())
        checkInput(update("people", values, "id=? AND removed IS NULL", arrayOf("$id")) == 1, "客户已变化")
    }

    fun star(id: Long, value: Boolean) {
        writableDatabase.update("people", contentValuesOf("star" to value), "id=? AND removed IS NULL", arrayOf("$id"))
    }

    fun archive(id: Long, remove: Boolean) = writableDatabase.transaction {
        val at: Long? = if (remove) clock.millis() else null
        checkInput(update("people", contentValuesOf("removed" to at), "id=?", arrayOf("$id")) == 1, "未找到该客户")
    }

    fun purge(id: Long) {
        checkInput(writableDatabase.delete("people", "id=? AND removed IS NOT NULL", arrayOf("$id")) == 1, "仅可永久删除回收站中的客户")
    }

    fun removeVisit(customer: Long, id: Long) = writableDatabase.transaction {
        person(customer)
        checkInput(number("SELECT COUNT(*) FROM visits WHERE person=?", "$customer") > 1, "最后一条记录请随档案移至回收站")
        checkInput(delete("visits", "id=? AND person=?", arrayOf("$id", "$customer")) == 1, "该记录已不存在")
    }

    private fun SQLiteDatabase.insertPlan(customer: Long, due: Long, now: Long, note: String = "") {
        checkInput(due > now, "跟进时间必须晚于现在")
        checkInput(note.length <= 2000, "备注过长")
        insertOrThrow("tasks", null, contentValuesOf("person" to customer, "due" to due, "note" to note.trim()))
    }

    fun plan(customer: Long, due: Long, note: String) = writableDatabase.transaction {
        person(customer)
        insertPlan(customer, due, clock.millis(), note)
    }

    fun cancel(customer: Long, task: Long) {
        val count = writableDatabase.delete("tasks", "id=? AND person=? AND done IS NULL", arrayOf("$task", "$customer"))
        checkInput(count == 1, "该待办已处理")
    }

    /** A result is not a change of customer classification. Only an explicit edit to a visit changes it. */
    fun finish(customer: Long, task: Long?, result: String, note: String, next: Long?) = writableDatabase.transaction {
        person(customer)
        checkInput(result.isNotBlank() && result.length <= 60 && note.length <= 2000, "请填写跟进结果")
        val now = clock.millis()
        val values = contentValuesOf("done" to now, "result" to result.trim(), "note" to note.trim())
        if (task == null) {
            values.put("person", customer)
            values.put("due", now)
            insertOrThrow("tasks", null, values)
        } else {
            val n = update("tasks", values, "id=? AND person=? AND done IS NULL", arrayOf("$task", "$customer"))
            checkInput(n == 1, "该待办已处理")
        }
        next?.let { insertPlan(customer, it, now) }
        Unit
    }

    fun choices(book: Book): List<String> = readableDatabase.select(
        "SELECT value FROM choices WHERE book=? ORDER BY value", listOf(book.name)
    ) { getString(0) }

    fun choice(book: Book, text: String, add: Boolean) {
        val value = text.trim()
        checkInput(value.isNotEmpty() && value.length <= (if (book == Book.TAG) 40 else 100), "请输入有效内容")
        if (add) {
            val values = contentValuesOf("book" to book.name, "value" to value)
            val id = writableDatabase.insertWithOnConflict("choices", null, values, SQLiteDatabase.CONFLICT_IGNORE)
            checkInput(id != -1L, "已有相同内容")
        } else {
            writableDatabase.delete("choices", "book=? AND value=?", arrayOf(book.name, value))
        }
    }
}

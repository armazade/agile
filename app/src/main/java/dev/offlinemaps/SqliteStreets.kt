package dev.offlinemaps

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import java.io.File

/** Reads `<region>-streets.db` in [dataDir], built by `cli build-streets`. Never closed, so keep one per process. */
class SqliteStreets(region: Region, dataDir: File) : Streets {
    private val file = region.streets(dataDir)

    // Android's own error handler would delete a damaged file.
    private val db by lazy {
        if (!file.canRead()) throw SQLiteException("${file.name} is missing")
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS) {}
    }

    override val version by lazy { query("SELECT version FROM info") { it.getString(0) }.single() }

    override fun districts() = query("SELECT id, name, meters FROM district") { District(it.getInt(0), it.getString(1), it.getDouble(2)) }

    override fun ofWays(wayIds: Set<Long>) = pieces("way", wayIds)

    override fun withIds(ids: Set<Int>) = pieces("id", ids)

    override fun beside(side: StreetPiece) =
        query("SELECT side_slot, piece, slot FROM beside WHERE side = ${side.id}") { Beside(it.getInt(0), it.getInt(1), it.getInt(2)) }

    private fun pieces(column: String, values: Set<Number>) = values.chunked(500).flatMap { some ->
        query("SELECT id, way, slots, meters, district, shape FROM piece WHERE $column IN (${some.joinToString()})") {
            val district = if (it.isNull(4)) null else it.getInt(4)
            StreetPiece(it.getInt(0), it.getLong(1), it.getInt(2), it.getDouble(3), district, decodePolyline(it.getString(5)))
        }
    }

    private fun <T> query(sql: String, row: (Cursor) -> T): List<T> =
        db.rawQuery(sql, null).use { cursor -> buildList { while (cursor.moveToNext()) add(row(cursor)) } }
}

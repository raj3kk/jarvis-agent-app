package com.jarvis.autonomous.data

import android.content.Context
import pw.binom.db.ksqlite.SQLiteConnection
import java.io.File

/**
 * 1.40.0 (M1) — Vector store: the real sqlite-vec implementation
 * (ksqlite 0.1.6, sqlite-vec 0.1.9 auto-registered). The interface
 * ([VectorStore]) + [VectorHit] live in SemanticMemoryTypes.kt
 * (pure, harness-compiled). This file needs the ksqlite native
 * library, so it is CI-gated and phone-proven, not harness-run.
 *
 * ksqlite API (verified from the published 0.1.6 sources jar —
 * the klibs.io page's `bind` / `queryForLong` / `getString`
 * names do NOT exist): prepared statements bind via typed
 * `bindText` / `bindLong` / `bindInt` / `bindVector` (1-based),
 * result getters are nullable (`getLong` / `getDouble` /
 * `getText` — NOT `getString`), `lastInsertRowId` is a
 * connection property, and there are no `queryFor*` helpers.
 * `bindVector` writes a float32 BLOB in exactly the format
 * sqlite-vec's `float[N]` columns accept.
 *
 * Schema (DB: filesDir/memory-vec.db):
 * - `memory_vectors` — vec0 virtual table, one row per embedded
 *   chunk: `embedding float[384] distance_metric=cosine`.
 * - `memory_items` — metadata, rowid-joined to the vec table:
 *   `rowid INTEGER PRIMARY KEY, ref_id TEXT, kind TEXT,
 *   chunk_index INTEGER, source TEXT, created_at INTEGER`.
 * The JSON stores (DocumentMemoryStore / MemoryIndex) stay the
 * source of truth — this DB only maps a vector back to a doc /
 * turn. A hit whose doc/turn is gone is skipped (and pruned).
 *
 * Threading: a single connection, every public method guarded by
 * one lock. All calls happen on Dispatchers.IO/Default (the
 * coordinator's recall path runs there too) — never on Main.
 */
class KsqliteVectorStore(context: Context) : VectorStore {

    private val dbFile = File(context.filesDir, "memory-vec.db")
    private val lock = Any()
    private var conn: SQLiteConnection? = null

    override fun open(): Boolean {
        synchronized(lock) {
            if (conn != null) return true
            return runCatching {
                // The library's androidMain loads the native .so
                // itself (System.loadLibrary("ksqlite")) — no
                // explicit load call is needed from the app.
                val c = SQLiteConnection.open(dbFile.absolutePath)
                c.exec(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS ${SemanticMemoryPolicy.VEC_TABLE} " +
                        "USING vec0(embedding float[${SemanticMemoryPolicy.MODEL_DIM}] " +
                        "distance_metric=cosine)"
                )
                c.exec(
                    "CREATE TABLE IF NOT EXISTS ${SemanticMemoryPolicy.META_TABLE} (" +
                        "rowid INTEGER PRIMARY KEY, " +
                        "ref_id TEXT NOT NULL, " +
                        "kind TEXT NOT NULL, " +
                        "chunk_index INTEGER NOT NULL, " +
                        "source TEXT NOT NULL, " +
                        "created_at INTEGER NOT NULL)"
                )
                conn = c
                true
            }.getOrDefault(false)
        }
    }

    override fun upsert(
        refId: String,
        kind: String,
        chunkIndex: Int,
        source: String,
        embedding: FloatArray
    ): Boolean {
        synchronized(lock) {
            val c = conn ?: return false
            if (embedding.size != SemanticMemoryPolicy.MODEL_DIM) return false
            return runCatching {
                c.beginTransaction()
                try {
                    // Replace any existing row for this ref/kind/chunk.
                    c.prepare(
                        "DELETE FROM ${SemanticMemoryPolicy.VEC_TABLE} WHERE rowid IN " +
                            "(SELECT rowid FROM ${SemanticMemoryPolicy.META_TABLE} " +
                            "WHERE ref_id = ? AND kind = ? AND chunk_index = ?)"
                    ).use { stmt ->
                        stmt.bindText(1, refId)
                        stmt.bindText(2, kind)
                        stmt.bindLong(3, chunkIndex.toLong())
                        stmt.executeUpdate()
                    }
                    c.prepare(
                        "DELETE FROM ${SemanticMemoryPolicy.META_TABLE} " +
                            "WHERE ref_id = ? AND kind = ? AND chunk_index = ?"
                    ).use { stmt ->
                        stmt.bindText(1, refId)
                        stmt.bindText(2, kind)
                        stmt.bindLong(3, chunkIndex.toLong())
                        stmt.executeUpdate()
                    }
                    c.prepare(
                        "INSERT INTO ${SemanticMemoryPolicy.META_TABLE} " +
                            "(ref_id, kind, chunk_index, source, created_at) " +
                            "VALUES (?, ?, ?, ?, ?)"
                    ).use { stmt ->
                        stmt.bindText(1, refId)
                        stmt.bindText(2, kind)
                        stmt.bindLong(3, chunkIndex.toLong())
                        stmt.bindText(4, source)
                        stmt.bindLong(5, System.currentTimeMillis())
                        stmt.executeUpdate()
                    }
                    // The rowid of the meta row just inserted.
                    val rowid = c.lastInsertRowId
                    c.prepare(
                        "INSERT INTO ${SemanticMemoryPolicy.VEC_TABLE}(rowid, embedding) " +
                            "VALUES (?, ?)"
                    ).use { stmt ->
                        stmt.bindLong(1, rowid)
                        stmt.bindVector(2, embedding)
                        stmt.executeUpdate()
                    }
                    c.commit()
                    true
                } catch (e: Throwable) {
                    runCatching { c.rollback() }
                    false
                }
            }.getOrDefault(false)
        }
    }

    override fun search(queryEmbedding: FloatArray, topK: Int): List<VectorHit> {
        synchronized(lock) {
            val c = conn ?: return emptyList()
            if (queryEmbedding.size != SemanticMemoryPolicy.MODEL_DIM) return emptyList()
            val k = topK.coerceIn(1, 20)
            return runCatching {
                val rowIds = ArrayList<Pair<Long, Double>>()
                c.prepare(
                    "SELECT rowid, distance FROM ${SemanticMemoryPolicy.VEC_TABLE} " +
                        "WHERE embedding MATCH ? ORDER BY distance LIMIT ?"
                ).use { stmt ->
                    stmt.bindVector(1, queryEmbedding)
                    stmt.bindInt(2, k)
                    stmt.executeQuery().use { rs ->
                        while (rs.next()) {
                            // Getters are nullable; rowid/distance
                            // are never NULL in this query, but a
                            // null here means a corrupt row — skip it.
                            val rowid = rs.getLong(0) ?: continue
                            val distance = rs.getDouble(1) ?: continue
                            rowIds.add(rowid to distance)
                        }
                    }
                }
                rowIds.mapNotNull { (rowid, distance) ->
                    var hit: VectorHit? = null
                    c.prepare(
                        "SELECT ref_id, kind, chunk_index, source FROM " +
                            "${SemanticMemoryPolicy.META_TABLE} WHERE rowid = ?"
                    ).use { stmt ->
                        stmt.bindLong(1, rowid)
                        stmt.executeQuery().use { rs ->
                            if (rs.next()) {
                                val refId = rs.getText(0) ?: return@mapNotNull null
                                val kind = rs.getText(1) ?: return@mapNotNull null
                                val chunkIndex = rs.getLong(2)?.toInt()
                                    ?: return@mapNotNull null
                                val source = rs.getText(3) ?: ""
                                hit = VectorHit(
                                    rowid = rowid,
                                    refId = refId,
                                    kind = kind,
                                    chunkIndex = chunkIndex,
                                    source = source,
                                    similarity = 1.0 - distance
                                )
                            }
                        }
                    }
                    hit
                }
            }.getOrDefault(emptyList())
        }
    }

    override fun deleteForRef(refId: String): Boolean {
        synchronized(lock) {
            val c = conn ?: return false
            return runCatching {
                c.beginTransaction()
                try {
                    c.prepare(
                        "DELETE FROM ${SemanticMemoryPolicy.VEC_TABLE} WHERE rowid IN " +
                            "(SELECT rowid FROM ${SemanticMemoryPolicy.META_TABLE} WHERE ref_id = ?)"
                    ).use { stmt ->
                        stmt.bindText(1, refId)
                        stmt.executeUpdate()
                    }
                    c.prepare(
                        "DELETE FROM ${SemanticMemoryPolicy.META_TABLE} WHERE ref_id = ?"
                    ).use { stmt ->
                        stmt.bindText(1, refId)
                        stmt.executeUpdate()
                    }
                    c.commit()
                    true
                } catch (e: Throwable) {
                    runCatching { c.rollback() }
                    false
                }
            }.getOrDefault(false)
        }
    }

    override fun count(): Int {
        synchronized(lock) {
            val c = conn ?: return 0
            return runCatching {
                c.prepare(
                    "SELECT COUNT(*) FROM ${SemanticMemoryPolicy.META_TABLE}"
                ).use { stmt ->
                    stmt.executeQuery().use { rs ->
                        if (rs.next()) rs.getInt(0) ?: 0 else 0
                    }
                }
            }.getOrDefault(0)
        }
    }

    override fun close() {
        synchronized(lock) {
            runCatching { conn?.close() }
            conn = null
        }
    }
}

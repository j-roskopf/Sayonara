package com.sayonara.app.backend

import com.sayonara.app.db.SayonaraServerDatabase

/**
 * SQLite has a single writer; SQLDelight's JDBC driver hands out one connection, so all
 * access is serialized here. Every store and the job engine share this instance.
 */
class SayonaraDb(val database: SayonaraServerDatabase) {
    private val lock = Any()

    fun <T> withDb(block: (SayonaraServerDatabase) -> T): T = synchronized(lock) {
        block(database)
    }
}

package com.ilkinbayramov.ninjatalk.database

import org.jetbrains.exposed.sql.Table

object BlockedUsers : Table() {
    val id = varchar("id", 36)
    val blockerId = varchar("blocker_id", 36).references(Users.id)
    val blockedId = varchar("blocked_id", 36).references(Users.id)
    val blockedAt = long("blocked_at")
    // The chat the block was made in. Null only for old blocks whose chat no longer exists; those
    // apply to the person as a whole.
    val conversationId = varchar("conversation_id", 36).nullable()

    override val primaryKey = PrimaryKey(id)
}

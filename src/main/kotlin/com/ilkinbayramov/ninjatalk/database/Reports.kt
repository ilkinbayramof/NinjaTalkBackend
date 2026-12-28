package com.ilkinbayramov.ninjatalk.database

import org.jetbrains.exposed.sql.Table

/**
 * A user's complaint about another user. Rows are kept after they are handled so repeat offenders
 * stay visible; [status] moves from "open" to "closed" instead.
 */
object Reports : Table() {
    val id = varchar("id", 36)
    val reporterId = varchar("reporter_id", 36).references(Users.id)
    val reportedId = varchar("reported_id", 36).references(Users.id)
    // Where it happened. Null when the report was not made from a chat.
    val conversationId = varchar("conversation_id", 36).references(Conversations.id).nullable()
    val reason = varchar("reason", 30) // see ReportReason
    val details = varchar("details", 500).nullable()
    val status = varchar("status", 20).default("open") // open / closed
    val createdAt = long("created_at")

    override val primaryKey = PrimaryKey(id)
}

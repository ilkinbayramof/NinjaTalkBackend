package com.ilkinbayramov.ninjatalk.services

import com.ilkinbayramov.ninjatalk.database.AnonymousIdentities
import com.ilkinbayramov.ninjatalk.database.Conversations
import com.ilkinbayramov.ninjatalk.database.Messages
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.select

/*
 * Who may see whose name. The person who started a conversation picked the other one from their
 * profile and sees the real name; the person who was written to only ever sees anon1234567.
 *
 * Two people can therefore share two conversations, one started by each. Nothing the recipient
 * sees may connect them, or they would learn who is behind the anonymous one.
 *
 * All of these must be called inside a transaction.
 */

private fun firstMessage(conversationId: String): ResultRow? =
        Messages.select { Messages.conversationId eq conversationId }
                .orderBy(Messages.timestamp to SortOrder.ASC)
                .limit(1)
                .singleOrNull()

/** The first to write. An empty conversation belongs to whoever opened it. */
internal fun startedBy(conversation: ResultRow): String =
        firstMessage(conversation[Conversations.id])?.get(Messages.senderId)
                ?: conversation[Conversations.user1Id]

/** When the first message was sent, or null while the conversation is still empty. */
internal fun startedAt(conversation: ResultRow): Long? =
        firstMessage(conversation[Conversations.id])?.get(Messages.timestamp)

internal fun anonymousNameOf(userId: String, conversationId: String?): String =
        conversationId
                ?.let { id ->
                    AnonymousIdentities.select {
                                (AnonymousIdentities.userId eq userId) and
                                        (AnonymousIdentities.conversationId eq id)
                            }
                            .singleOrNull()
                }
                ?.get(AnonymousIdentities.anonymousName)
                ?: "anon0000000"

package com.ilkinbayramov.ninjatalk.services

import com.ilkinbayramov.ninjatalk.database.BlockedUsers
import com.ilkinbayramov.ninjatalk.database.Conversations
import com.ilkinbayramov.ninjatalk.database.DatabaseFactory.dbQuery
import com.ilkinbayramov.ninjatalk.database.Users
import com.ilkinbayramov.ninjatalk.models.BlockedUser
import java.util.UUID
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq

/**
 * A block belongs to one chat. Blocking the person behind an anonymous chat must not show up
 * anywhere next to their real name (see ConversationIdentity.kt).
 */
class BlockService {

    /** False if the chat is already blocked, or is not one between these two people. */
    suspend fun blockUser(
            blockerId: String,
            blockedId: String,
            conversationId: String?
    ): Boolean = dbQuery {
        val conversation =
                Conversations.select {
                            ((Conversations.user1Id eq blockerId) and
                                    (Conversations.user2Id eq blockedId)) or
                                    ((Conversations.user1Id eq blockedId) and
                                            (Conversations.user2Id eq blockerId))
                        }
                        .orderBy(Conversations.lastMessageAt to SortOrder.DESC_NULLS_LAST)
                        // App versions before per-chat blocks do not say which chat they mean
                        .firstOrNull {
                            conversationId == null || it[Conversations.id] == conversationId
                        }
                        ?.get(Conversations.id)
                        ?: return@dbQuery false

        val alreadyBlocked =
                BlockedUsers.select {
                            (BlockedUsers.blockerId eq blockerId) and
                                    (BlockedUsers.conversationId eq conversation)
                        }
                        .count() > 0
        if (alreadyBlocked) return@dbQuery false

        BlockedUsers.insert {
            it[id] = UUID.randomUUID().toString()
            it[BlockedUsers.blockerId] = blockerId
            it[BlockedUsers.blockedId] = blockedId
            it[blockedAt] = System.currentTimeMillis()
            it[BlockedUsers.conversationId] = conversation
        }
        true
    }

    /** [target] is a block id or a conversation id; app versions before those send a user id. */
    suspend fun unblock(blockerId: String, target: String): Boolean = dbQuery {
        BlockedUsers.deleteWhere {
            (BlockedUsers.blockerId eq blockerId) and
                    ((BlockedUsers.id eq target) or
                            (BlockedUsers.conversationId eq target) or
                            (BlockedUsers.blockedId eq target))
        } > 0
    }

    suspend fun getBlockedUsers(userId: String): List<BlockedUser> = dbQuery {
        // Manual join to avoid ambiguity with multiple foreign keys
        BlockedUsers.join(Users, JoinType.INNER, BlockedUsers.blockedId, Users.id)
                .select { BlockedUsers.blockerId eq userId }
                .orderBy(BlockedUsers.blockedAt to SortOrder.DESC)
                .map { row ->
                    val known = isBlockedPersonKnown(row)
                    BlockedUser(
                            id = row[BlockedUsers.id],
                            conversationId = row[BlockedUsers.conversationId],
                            displayName =
                                    row[Users.displayName].takeIf { known }
                                            ?: anonymousNameOf(
                                                    row[Users.id],
                                                    row[BlockedUsers.conversationId]
                                            ),
                            bio = row[Users.bio].takeIf { known },
                            profileImageUrl = row[Users.profileImageUrl].takeIf { known }
                    )
                }
    }

    /**
     * Whether a message from [senderId] in [conversation] must be kept from [recipientId].
     *
     * Besides the blocked chat itself this covers a chat the sender starts after being blocked, so
     * a block cannot be dodged by opening a new one. Chats the recipient started are untouched,
     * and so is an anonymous chat that was already running: going silent would give away who it is.
     */
    suspend fun isBlockedIn(
            conversation: ResultRow,
            recipientId: String,
            senderId: String
    ): Boolean = dbQuery {
        val blocks =
                BlockedUsers.select {
                            (BlockedUsers.blockerId eq recipientId) and
                                    (BlockedUsers.blockedId eq senderId)
                        }
                        .toList()
        if (blocks.isEmpty()) return@dbQuery false

        blocks.any { block ->
            val blockedChat = block[BlockedUsers.conversationId]
            blockedChat == null ||
                    blockedChat == conversation[Conversations.id] ||
                    (startedBy(conversation) == senderId &&
                            (startedAt(conversation) ?: Long.MAX_VALUE) >
                                    block[BlockedUsers.blockedAt])
        }
    }

    /**
     * People left out of [userId]'s discovery list: everybody who blocked them, and the ones they
     * blocked by name. A profile vanishing right after blocking an anonymous chat would reveal it.
     */
    suspend fun hiddenFromDiscovery(userId: String): Set<String> = dbQuery {
        BlockedUsers.select {
                    (BlockedUsers.blockerId eq userId) or (BlockedUsers.blockedId eq userId)
                }
                .mapNotNull { row ->
                    when {
                        row[BlockedUsers.blockedId] == userId -> row[BlockedUsers.blockerId]
                        row[BlockedUsers.conversationId] == null || isBlockedPersonKnown(row) ->
                                row[BlockedUsers.blockedId]
                        else -> null
                    }
                }
                .toSet()
    }

    /** True if the blocker started the chat, and so chose this person by name. */
    private fun isBlockedPersonKnown(block: ResultRow): Boolean {
        val conversationId = block[BlockedUsers.conversationId] ?: return false
        val conversation =
                Conversations.select { Conversations.id eq conversationId }.singleOrNull()
                        ?: return false
        return startedBy(conversation) == block[BlockedUsers.blockerId]
    }
}

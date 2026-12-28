package com.ilkinbayramov.ninjatalk.models

import kotlinx.serialization.Serializable

@Serializable
data class BlockUserRequest(val blockedUserId: String, val conversationId: String? = null)

/**
 * An entry of the blocked list. When the blocked person wrote anonymously, [displayName] is their
 * anon name and there is no photo or bio. Their user id is never included: it would lead straight
 * to the profile.
 */
@Serializable
data class BlockedUser(
        /** Id of the block, used to undo it. */
        val id: String,
        val conversationId: String? = null,
        val displayName: String,
        val bio: String? = null,
        val profileImageUrl: String? = null
)

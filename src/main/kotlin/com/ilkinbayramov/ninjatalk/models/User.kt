package com.ilkinbayramov.ninjatalk.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** The full profile. Only ever sent to its owner - use [PublicUser] for everybody else. */
@Serializable
data class User(
        val id: String,
        val email: String,
        /** The name other people see. Falls back to the e-mail prefix for older accounts. */
        val displayName: String,
        val gender: String,
        val birthDate: String,
        val bio: String? = null,
        val profileImageUrl: String? = null,
        val isPremium: Boolean = false,
        /** Server-side only: with it anyone could be sent push notifications. Never serialized. */
        @Transient val fcmToken: String? = null
)

/** What other people get to see. E-mail and birth date must never be added here. */
@Serializable
data class PublicUser(
        val id: String,
        val displayName: String,
        val gender: String,
        val bio: String? = null,
        val profileImageUrl: String? = null,
        val isPremium: Boolean = false
)

fun User.toPublic() = PublicUser(id, displayName, gender, bio, profileImageUrl, isPremium)

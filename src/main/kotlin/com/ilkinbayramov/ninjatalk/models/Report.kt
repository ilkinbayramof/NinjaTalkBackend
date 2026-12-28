package com.ilkinbayramov.ninjatalk.models

import kotlinx.serialization.Serializable

/** Sent by the app as the enum name. Keep in sync with ReportReason in the app. */
enum class ReportReason {
    HARASSMENT,
    SEXUAL_CONTENT,
    SPAM,
    UNDERAGE,
    OTHER
}

@Serializable
data class ReportUserRequest(
        val reportedUserId: String,
        val reason: String,
        val details: String? = null,
        val conversationId: String? = null
)

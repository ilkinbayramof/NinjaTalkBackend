package com.ilkinbayramov.ninjatalk.services

import com.ilkinbayramov.ninjatalk.database.Conversations
import com.ilkinbayramov.ninjatalk.database.DatabaseFactory.dbQuery
import com.ilkinbayramov.ninjatalk.database.Reports
import com.ilkinbayramov.ninjatalk.database.Users
import com.ilkinbayramov.ninjatalk.models.ReportReason
import com.ilkinbayramov.ninjatalk.models.ReportUserRequest
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.or
import org.jetbrains.exposed.sql.select

class ReportService {

    private val mailScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private class SavedReport(val id: String, val reportedName: String, val conversationId: String?)

    suspend fun reportUser(reporterId: String, request: ReportUserRequest): Result<Unit> {
        val reason =
                ReportReason.entries.find { it.name == request.reason }
                        ?: return Result.failure(IllegalArgumentException("Unknown report reason"))

        if (reporterId == request.reportedUserId) {
            return Result.failure(IllegalArgumentException("You cannot report yourself"))
        }

        val details = request.details?.trim()?.take(DETAILS_MAX_LENGTH)?.takeIf { it.isNotEmpty() }

        val saved =
                dbQuery {
                    val reported =
                            Users.select { Users.id eq request.reportedUserId }.singleOrNull()
                                    ?: return@dbQuery null

                    // Only trust a conversation both people are actually in; otherwise the report
                    // could point the moderator at somebody else's private chat.
                    val conversationId =
                            request.conversationId?.takeIf { id ->
                                Conversations.select {
                                            (Conversations.id eq id) and
                                                    (((Conversations.user1Id eq reporterId) and
                                                            (Conversations.user2Id eq
                                                                    request.reportedUserId)) or
                                                            ((Conversations.user2Id eq
                                                                    reporterId) and
                                                                    (Conversations.user1Id eq
                                                                            request.reportedUserId)))
                                        }
                                        .count() > 0
                            }

                    // One open report per pair is enough: repeats would only flood the inbox.
                    val alreadyOpen =
                            Reports.select {
                                        (Reports.reporterId eq reporterId) and
                                                (Reports.reportedId eq request.reportedUserId) and
                                                (Reports.reason eq reason.name) and
                                                (Reports.status eq "open")
                                    }
                                    .count() > 0
                    if (alreadyOpen) return@dbQuery SavedReport("", "", null)

                    val newId = UUID.randomUUID().toString()
                    Reports.insert {
                        it[id] = newId
                        it[Reports.reporterId] = reporterId
                        it[reportedId] = request.reportedUserId
                        it[Reports.conversationId] = conversationId
                        it[Reports.reason] = reason.name
                        it[Reports.details] = details
                        it[createdAt] = System.currentTimeMillis()
                    }
                    SavedReport(newId, reported[Users.displayName].orEmpty(), conversationId)
                }
                        ?: return Result.failure(NoSuchElementException("User not found"))

        if (saved.id.isNotEmpty()) {
            // Mail is slow and may fail; the report is already stored, so never make the user wait.
            mailScope.launch {
                EmailService.sendReportEmail(
                        reportId = saved.id,
                        reason = reason.name,
                        details = details,
                        reporterId = reporterId,
                        reportedId = request.reportedUserId,
                        reportedName = saved.reportedName,
                        conversationId = saved.conversationId
                )
            }
        }

        return Result.success(Unit)
    }

    companion object {
        const val DETAILS_MAX_LENGTH = 500
    }
}

package com.ilkinbayramov.ninjatalk.routes

import com.ilkinbayramov.ninjatalk.models.ReportUserRequest
import com.ilkinbayramov.ninjatalk.services.ReportService
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.reportRoutes(reportService: ReportService = ReportService()) {
    route("/api/users") {
        authenticate("auth-jwt") {
            // Report a user to the moderators
            post("/report") {
                val reporterId =
                        call.principal<JWTPrincipal>()?.payload?.subject
                                ?: return@post call.respond(HttpStatusCode.Unauthorized)

                reportService
                        .reportUser(reporterId, call.receive<ReportUserRequest>())
                        .onSuccess {
                            call.respond(HttpStatusCode.Created, mapOf("message" to "Report received"))
                        }
                        .onFailure { error ->
                            val status =
                                    if (error is NoSuchElementException) HttpStatusCode.NotFound
                                    else HttpStatusCode.BadRequest
                            call.respond(status, mapOf("error" to (error.message ?: "Invalid report")))
                        }
            }
        }
    }
}

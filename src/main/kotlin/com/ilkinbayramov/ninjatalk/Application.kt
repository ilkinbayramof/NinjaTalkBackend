package com.ilkinbayramov.ninjatalk

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.ilkinbayramov.ninjatalk.database.DatabaseFactory
import com.ilkinbayramov.ninjatalk.routes.authRoutes
import com.ilkinbayramov.ninjatalk.routes.blockRoutes
import com.ilkinbayramov.ninjatalk.routes.boostRoutes
import com.ilkinbayramov.ninjatalk.routes.chatRoutes
import com.ilkinbayramov.ninjatalk.routes.reportRoutes
import com.ilkinbayramov.ninjatalk.routes.userRoutes
import com.ilkinbayramov.ninjatalk.routes.webSocketRoutes
import com.ilkinbayramov.ninjatalk.services.AuthService
import com.ilkinbayramov.ninjatalk.services.ChatService
import com.ilkinbayramov.ninjatalk.services.FileService
import com.ilkinbayramov.ninjatalk.services.JwtService
import com.ilkinbayramov.ninjatalk.services.UserService
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.engine.*
import io.ktor.server.http.content.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.io.File

fun main() {
    // Initialize database
    DatabaseFactory.init()

    // Initialize Firebase Admin SDK
    com.ilkinbayramov.ninjatalk.config.FirebaseConfig.initialize()

    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    embeddedServer(Netty, port = port, host = "0.0.0.0", module = Application::module)
            .start(wait = true)
}

fun Application.module() {

    // No usable fallback on purpose. A default secret that sits in a public repository lets
    // anyone mint a valid token for any account, so refuse to boot instead of running wide open.
    val jwtSecret =
            System.getenv("JWT_SECRET")?.takeIf { it.isNotBlank() }
                    ?: if (System.getenv("ALLOW_INSECURE_DEFAULTS") == "true") {
                        println("\u26a0\ufe0f  JWT_SECRET not set - using the insecure development secret.")
                        "your-secret-key-change-in-production"
                    } else {
                        error(
                                "JWT_SECRET is not set. Set it to a long random string, or set " +
                                        "ALLOW_INSECURE_DEFAULTS=true for local development only."
                        )
                    }
    val jwtService = JwtService(jwtSecret)
    val authService = AuthService(jwtService)
    val boostService =
            com.ilkinbayramov.ninjatalk.services.BoostService(
                    com.ilkinbayramov.ninjatalk.billing.BillingConfig.createVerifier()
            )
    val userService = UserService(boostService)
    val fileService = FileService()
    val notificationService = com.ilkinbayramov.ninjatalk.services.NotificationService(userService)
    val chatService =
            ChatService(com.ilkinbayramov.ninjatalk.services.BlockService(), notificationService)

    install(ContentNegotiation) { json() }

    install(CORS) {
        // The mobile apps are not browsers and ignore CORS entirely; this only matters for the
        // reset-password page and any future web client. Wide open unless ALLOWED_ORIGINS is set.
        val allowedOrigins =
                System.getenv("ALLOWED_ORIGINS")
                        ?.split(",")
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        .orEmpty()
        if (allowedOrigins.isEmpty()) {
            anyHost()
        } else {
            allowedOrigins.forEach { origin ->
                val withoutScheme = origin.substringAfter("://")
                val scheme = origin.substringBefore("://", "https")
                allowHost(withoutScheme, schemes = listOf(scheme))
            }
        }
        allowHeader("Content-Type")
        allowHeader("Authorization")
    }

    install(io.ktor.server.websocket.WebSockets)

    install(Authentication) {
        jwt("auth-jwt") {
            verifier(JWT.require(Algorithm.HMAC256(jwtSecret)).build())
            validate { credential ->
                val userId = credential.payload.subject
                if (userId != null && userService.isActive(userId)) {
                    JWTPrincipal(credential.payload)
                } else {
                    null
                }
            }
        }
    }

    routing {
        authRoutes(authService)
        userRoutes(userService, jwtService, fileService, boostService)
        chatRoutes(chatService)
        blockRoutes()
        reportRoutes()
        boostRoutes(boostService)
        webSocketRoutes(chatService, userService)

        // Serve static files
        staticFiles("/uploads", File("uploads"))

        get("/") { call.respondText("NinjaTalk Backend is running!") }
    }
}

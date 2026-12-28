package com.ilkinbayramov.ninjatalk.services

import com.ilkinbayramov.ninjatalk.database.DatabaseFactory.dbQuery
import com.ilkinbayramov.ninjatalk.database.Users
import com.ilkinbayramov.ninjatalk.models.requests.LoginRequest
import com.ilkinbayramov.ninjatalk.models.requests.RegisterRequest
import com.ilkinbayramov.ninjatalk.models.responses.AuthResponse
import com.ilkinbayramov.ninjatalk.utils.PasswordHasher
import java.time.LocalDate
import java.util.UUID
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import com.ilkinbayramov.ninjatalk.database.PasswordResetTokens

class AccountSuspendedException :
        Exception("This account has been closed for breaking the Terms of Use")

class AuthService(private val jwtService: JwtService) {

    companion object {
        const val USERNAME_MIN_LENGTH = 2
        const val USERNAME_MAX_LENGTH = 20
        const val MINIMUM_AGE = 18
        private const val MAXIMUM_AGE = 120

        /** False for anything that is not a believable ISO birth date of an adult. */
        fun isAdult(birthDate: String, today: LocalDate = LocalDate.now()): Boolean {
            val born = runCatching { LocalDate.parse(birthDate) }.getOrNull() ?: return false
            return !born.plusYears(MINIMUM_AGE.toLong()).isAfter(today) &&
                    born.plusYears(MAXIMUM_AGE.toLong()).isAfter(today)
        }
    }

    suspend fun register(request: RegisterRequest): Result<AuthResponse> {
        return dbQuery {
            val username = request.username.trim()
            if (username.length !in USERNAME_MIN_LENGTH..USERNAME_MAX_LENGTH) {
                return@dbQuery Result.failure(
                        Exception(
                                "Username must be between $USERNAME_MIN_LENGTH and $USERNAME_MAX_LENGTH characters"
                        )
                )
            }

            if (!isAdult(request.birthDate)) {
                return@dbQuery Result.failure(
                        Exception("You must be at least $MINIMUM_AGE years old to use Psst")
                )
            }

            if (isUsernameTaken(username, excludeUserId = null)) {
                return@dbQuery Result.failure(Exception("Username already taken"))
            }

            val existingUser = Users.select { Users.email eq request.email }.singleOrNull()
            if (existingUser != null) {
                return@dbQuery Result.failure(Exception("Email already registered"))
            }

            val hashedPassword = PasswordHasher.hashPassword(request.password)
            val userId = UUID.randomUUID().toString()

            Users.insert {
                it[id] = userId
                it[email] = request.email
                it[displayName] = username
                it[password] = hashedPassword
                it[gender] = request.gender
                it[birthDate] = request.birthDate
                it[createdAt] = System.currentTimeMillis()
            }

            val token = jwtService.generateToken(userId, request.email)

            Result.success(AuthResponse(token = token, userId = userId, email = request.email))
        }
    }

    suspend fun login(request: LoginRequest): Result<AuthResponse> {
        return dbQuery {
            val user =
                    Users.select { Users.email eq request.email }.singleOrNull()
                            ?: return@dbQuery Result.failure(Exception("Invalid email or password"))

            if (!PasswordHasher.checkPassword(request.password, user[Users.password])) {
                return@dbQuery Result.failure(Exception("Invalid email or password"))
            }

            // A deleted account must not come back to life. Newly deleted rows no longer carry
            // their real e-mail, but ones deleted before that change still do.
            if (user[Users.isDeleted]) {
                return@dbQuery Result.failure(Exception("Invalid email or password"))
            }

            // Checked after the password, so only the owner learns the account is closed
            if (user[Users.isBanned]) {
                return@dbQuery Result.failure(AccountSuspendedException())
            }

            val userId = user[Users.id]
            val token = jwtService.generateToken(userId, user[Users.email])

            Result.success(AuthResponse(token = token, userId = userId, email = user[Users.email]))
        }
    }

    suspend fun forgotPassword(email: String): Result<Unit> {
        // Without this, anyone can loop this endpoint and burn the whole daily sending quota,
        // after which real users stop receiving reset links. Keyed per address, in memory: good
        // enough for a single instance, and the window is short.
        if (!resetThrottle.allow(email.trim().lowercase())) {
            println("\u26a0\ufe0f  AUTH: reset request throttled for $email")
            return Result.success(Unit)
        }
        return dbQuery {
            val user = Users.select { Users.email eq email }.singleOrNull()
                ?: return@dbQuery Result.success(Unit) // Başarılı dön ki e-posta tespiti yapılamasın

            val userId = user[Users.id]
            val token = UUID.randomUUID().toString()

            PasswordResetTokens.insert {
                it[this.id] = UUID.randomUUID().toString()
                it[this.userId] = userId
                it[this.token] = token
                it[createdAt] = System.currentTimeMillis()
            }

            // Public address of this server. Must be set in production: the link is opened on the
            // user's own phone, where localhost points at the phone itself and the page is dead.
            val baseUrl = System.getenv("APP_BASE_URL")?.trimEnd('/') ?: "http://localhost:8080"
            val resetLink = "$baseUrl/api/auth/reset-password-page?token=$token"
            EmailService.sendPasswordResetEmail(email, resetLink)

            Result.success(Unit)
        }
    }

    suspend fun resetPassword(token: String, newPassword: String): Result<Unit> {
        return dbQuery {
            val resetTokenRow = PasswordResetTokens.select { PasswordResetTokens.token eq token }.singleOrNull()
                ?: return@dbQuery Result.failure(Exception("Geçersiz veya süresi dolmuş bağlantı"))

            // 1 saat (3600000 ms) geçerlilik kontrolü
            val createdAt = resetTokenRow[PasswordResetTokens.createdAt]
            if (System.currentTimeMillis() - createdAt > 3600000) {
                PasswordResetTokens.deleteWhere { PasswordResetTokens.token eq token }
                return@dbQuery Result.failure(Exception("Bağlantı süresi dolmuş"))
            }

            val userId = resetTokenRow[PasswordResetTokens.userId]
            val hashedPassword = PasswordHasher.hashPassword(newPassword)

            Users.update({ Users.id eq userId }) {
                it[password] = hashedPassword
            }

            PasswordResetTokens.deleteWhere { PasswordResetTokens.token eq token }
            Result.success(Unit)
        }
    }

    /** Allows [MAX_RESET_REQUESTS] requests per address per [RESET_WINDOW_MS]. */
    private object resetThrottle {
        private const val MAX_RESET_REQUESTS = 3
        private const val RESET_WINDOW_MS = 60 * 60 * 1000L
        private val hits = java.util.concurrent.ConcurrentHashMap<String, MutableList<Long>>()

        fun allow(key: String): Boolean {
            val now = System.currentTimeMillis()
            val times = hits.computeIfAbsent(key) { mutableListOf() }
            synchronized(times) {
                times.removeAll { now - it > RESET_WINDOW_MS }
                if (times.size >= MAX_RESET_REQUESTS) return false
                times.add(now)
            }
            if (hits.size > 10_000) {
                hits.entries.removeIf { entry ->
                    synchronized(entry.value) { entry.value.all { now - it > RESET_WINDOW_MS } }
                }
            }
            return true
        }
    }

}

package io.github.frxdwashere.knowly.core.identity

/**
 * Domain identity types. Supabase shapes never leak past the transport
 * boundary; UI and ViewModels only ever see these.
 */

@JvmInline
value class AccountId(val value: String) {
    init {
        require(value.isNotBlank()) { "account id must not be blank" }
    }
}

/**
 * A live session. The access token is memory-only; only the refresh
 * token is persisted (encrypted, see SessionStore.kt). [toString] is
 * redacted so a stray log line can never carry a token.
 */
data class Session(
    val accountId: AccountId,
    val email: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochMs: Long,
    /** When the user last proved the password (reauth freshness). */
    val authenticatedAtEpochMs: Long,
) {
    fun isAccessExpired(nowEpochMs: Long, skewMs: Long = 30_000): Boolean =
        nowEpochMs + skewMs >= expiresAtEpochMs

    /** Recent-auth window for password change / account deletion. */
    fun hasRecentAuth(nowEpochMs: Long, windowMs: Long = 10 * 60_000): Boolean =
        nowEpochMs - authenticatedAtEpochMs in 0..windowMs

    override fun toString(): String =
        "Session(accountId=$accountId, email=<redacted>, tokens=<redacted>)"
}

sealed interface AuthState {
    data object SignedOut : AuthState

    /** Sign-up accepted; mailbox confirmation still outstanding. */
    data class AwaitingConfirmation(val email: String) : AuthState

    data class SignedIn(val session: Session) : AuthState

    /**
     * Stored session was corrupt, invalidated, or revoked. The local
     * library is untouched; the user simply signs in again.
     */
    data class ReauthRequired(val reason: ReauthReason) : AuthState
}

enum class ReauthReason { CORRUPT_STORE, KEY_INVALIDATED, REFRESH_REVOKED, ACCOUNT_SWITCHED }

/**
 * Enumeration-safe failures: wrong password, unconfirmed account, and
 * unknown email are indistinguishable to the caller (audit §5.3).
 */
enum class AuthFailure {
    INVALID_CREDENTIALS_OR_UNCONFIRMED,
    WEAK_PASSWORD,
    RATE_LIMITED,
    NETWORK,
    SESSION_EXPIRED,
    REAUTH_REQUIRED,
    CONFIRMATION_MISMATCH,
    /** Deletion could not be proven server-side. Never report success. */
    DELETION_UNPROVEN,
    GATE_CLOSED,
    UNKNOWN,
}

class AuthException(
    val failure: AuthFailure,
    message: String = failure.name,
) : Exception(message)

object CredentialPolicy {
    /** Client-side floor only; the server policy is authoritative. */
    const val MIN_PASSWORD_LENGTH = 8

    private val emailShape = Regex("""^[^@\s]+@[^@\s]+\.[^@\s]+$""")

    fun isEmailShapeValid(email: String): Boolean =
        email.length in 3..254 && emailShape.matches(email.trim())

    fun passwordProblem(password: String): AuthFailure? =
        if (password.length < MIN_PASSWORD_LENGTH) AuthFailure.WEAK_PASSWORD else null

    fun validateSignUp(email: String, password: String, confirm: String) {
        if (!isEmailShapeValid(email)) {
            throw AuthException(AuthFailure.INVALID_CREDENTIALS_OR_UNCONFIRMED)
        }
        passwordProblem(password)?.let { throw AuthException(it) }
        if (password != confirm) throw AuthException(AuthFailure.CONFIRMATION_MISMATCH)
    }
}

/** Sign-out scope: this device only, or every session everywhere. */
enum class SignOutScope { LOCAL, GLOBAL }

/** What the server actually proved about an account-deletion request. */
enum class DeletionOutcome {
    /** RPC confirmed the account is gone. */
    Deleted,

    /** delete_my_account does not exist on this backend (real state). */
    RpcMissing,

    /** Request outcome unknown; erasure must not be reported. */
    Unproven,
}

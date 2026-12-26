package de.unistuttgart.iste.meitrex.programming.git

import de.unistuttgart.iste.meitrex.programming.ProgrammingProperties
import de.unistuttgart.iste.meitrex.programming.now
import de.unistuttgart.iste.meitrex.programming.persistence.GitTokenEntity
import de.unistuttgart.iste.meitrex.programming.persistence.GitTokenRepository
import de.unistuttgart.iste.meitrex.programming.persistence.TokenPurpose
import org.slf4j.LoggerFactory
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.OffsetDateTime
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val PREFIX = "mxg_"
private const val ID_LENGTH = 22
private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"

data class IssuedToken(val token: String, val expiresAt: OffsetDateTime)

/**
 * Tokens that git clients send as the password: `mxg_<id>_<HMAC of the id>`. The database holds the id but no token, and
 * the same token can be worked out again, which EduIDE needs: it recognises a session by the whole clone URL.
 */
@Service
class GitTokens(private val properties: ProgrammingProperties, private val tokens: GitTokenRepository) {
    private val random = SecureRandom()
    private val key = SecretKeySpec(readKey(properties), "HmacSHA256")

    private fun readKey(properties: ProgrammingProperties): ByteArray {
        if (properties.tokenKey.isNotBlank()) {
            return Base64.getDecoder().decode(properties.tokenKey.trim()).also {
                require(it.size >= 32) { "meitrex.programming.token-key must have at least 32 bytes" }
            }
        }
        if (properties.enabled) {
            LoggerFactory.getLogger(javaClass).warn("meitrex.programming.token-key is not set: git tokens become invalid with every restart")
        }
        return ByteArray(32).also(random::nextBytes)
    }

    /** Returns the user's present token if it lasts for two more days, or a new one. */
    @Transactional
    fun issue(userId: UUID, exerciseId: UUID, repositoryId: UUID?, purpose: TokenPurpose): IssuedToken {
        val enough = now().plusDays(2)
        val token = tokens.findByUserIdAndExerciseIdAndRevokedAtIsNull(userId, exerciseId)
            .filter { it.repositoryId == repositoryId && it.purpose == purpose && it.expiresAt.isAfter(enough) }
            .maxWithOrNull(compareBy({ it.expiresAt }, { it.id }))
            ?: tokens.save(GitTokenEntity(newId(), userId, exerciseId, repositoryId, purpose, now().plus(lifetime(purpose))))
        return IssuedToken(PREFIX + token.id + "_" + sign(token.id), token.expiresAt)
    }

    /** Returns false if there was nothing to revoke. */
    @Transactional
    fun revoke(userId: UUID, exerciseId: UUID): Boolean {
        val valid = tokens.findByUserIdAndExerciseIdAndRevokedAtIsNull(userId, exerciseId)
        valid.forEach { it.revokedAt = now() }
        return valid.isNotEmpty()
    }

    /** Checks the signature before it asks the database, so guessing costs the application nothing. */
    fun verify(token: String): GitTokenEntity? {
        if (!token.startsWith(PREFIX) || token.getOrNull(PREFIX.length + ID_LENGTH) != '_') return null
        val id = token.substring(PREFIX.length, PREFIX.length + ID_LENGTH)
        val signature = token.substring(PREFIX.length + ID_LENGTH + 1)
        if (!MessageDigest.isEqual(signature.toByteArray(), sign(id).toByteArray())) return null
        return tokens.findByIdOrNull(id)?.takeIf { it.revokedAt == null && it.expiresAt.isAfter(now()) }
    }

    private fun lifetime(purpose: TokenPurpose) = when (purpose) {
        TokenPurpose.CLONE -> properties.git.studentTokenDays
        TokenPurpose.STAFF -> properties.git.staffTokenDays
        TokenPurpose.IDE -> properties.git.ideTokenDays
    }.let(Duration::ofDays)

    private fun newId() = String(CharArray(ID_LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })

    private fun sign(id: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(Mac.getInstance("HmacSHA256").apply { init(key) }.doFinal(id.toByteArray()))
}

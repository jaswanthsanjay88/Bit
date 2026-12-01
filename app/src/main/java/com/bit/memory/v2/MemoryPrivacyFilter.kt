package com.bit.memory.v2

/**
 * Deterministic privacy & credential guard enforced across ALL write paths into Memory Vault v2.
 *
 * Rules:
 * 1. Hard-never-store (passwords, PINs, OTPs, API keys, private keys, SSN/Aadhaar/PAN/passport, Luhn-valid card numbers).
 * 2. Consent-gated sensitive categories (health, finances, legal, intimate) are blocked unless
 *    explicit one-time consent is granted AND stored isolated under `sensitive/`.
 */
object MemoryPrivacyFilter {

    private val passwordOrPinRegex = Regex(
        """(?i)\b(?:password|passphrase|pwd|pin\s*code|otp|one[- ]time\s*password|master\s*key|recovery\s*phrase|seed\s*phrase)\b\s*(?:is|=|:)\s*\S+"""
    )

    private val apiKeyOrTokenRegex = Regex(
        """(?:""" +
            """sk-[A-Za-z0-9_\-]{16,}|""" +
            """pk_(?:live|test)_[A-Za-z0-9]{12,}|""" +
            """gh[pousr]_[A-Za-z0-9_]{20,}|""" +
            """github_pat_[A-Za-z0-9_]{20,}|""" +
            """AIza[0-9A-Za-z_\-]{20,}|""" +
            """AKIA[0-9A-Z]{16}|""" +
            """xox[baprs]-[0-9A-Za-z\-]{10,}|""" +
            """-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----|""" +
            """(?i)\bbearer\s+[A-Za-z0-9._\-]{16,}|""" +
            """(?i)\b(?:api[_-]?key|secret[_-]?key|client[_-]?secret|access[_-]?token|refresh[_-]?token)\b\s*(?:is|=|:)\s*\S{8,}""" +
            """)"""
    )

    private val govIdRegex = Regex(
        """(?:""" +
            """\b\d{3}-\d{2}-\d{4}\b|""" +
            """\b[A-Z]{5}\d{4}[A-Z]\b|""" +
            """\b\d{4}[ -]\d{4}[ -]\d{4}\b|""" +
            """(?i)\b(?:ssn|social\s*security|aadhaar|passport\s*(?:number|no|#)|cvv|cvc)\b\s*(?:is|=|:|#)?\s*[A-Z0-9\-]{3,}""" +
            """)"""
    )

    private val cardCandidateRegex = Regex("""\b(?:\d[ \-]*?){13,19}\b""")

    private val healthRegex = Regex(
        """(?i)\b(?:diagnosed\s+with|diagnosis|prescription|medication|dosage|insulin|therapy|therapist|psychiatrist|chronic\s+illness|blood\s+pressure|depression|anxiety|medical\s+record)\b"""
    )

    private val financeRegex = Regex(
        """(?i)\b(?:salary|annual\s+income|net\s+worth|bank\s+account|iban|routing\s+number|ifsc|tax\s+return|credit\s+score|mortgage|debt\s+of|loan\s+balance)\b"""
    )

    private val legalRegex = Regex(
        """(?i)\b(?:lawsuit|litigation|custody\s+battle|criminal\s+record|attorney|legal\s+dispute|arrest\s+record|restraining\s+order)\b"""
    )

    private val intimateRegex = Regex(
        """(?i)\b(?:sex\s+life|intimate\s+partner|romantic\s+secret|erotic|std|sti)\b"""
    )

    fun evaluate(
        content: String,
        targetRelativePath: String,
        hasSensitiveConsent: Boolean
    ): MemoryPrivacyVerdict {
        if (content.isBlank()) return MemoryPrivacyVerdict.Allowed

        if (passwordOrPinRegex.containsMatchIn(content)) {
            return MemoryPrivacyVerdict.BlockedNeverStore(
                category = "credentials",
                reason = "Passwords, PINs, OTPs, and recovery phrases cannot be saved to memory."
            )
        }
        if (apiKeyOrTokenRegex.containsMatchIn(content)) {
            return MemoryPrivacyVerdict.BlockedNeverStore(
                category = "api_keys",
                reason = "API keys, bearer tokens, and private keys cannot be saved to memory."
            )
        }
        if (govIdRegex.containsMatchIn(content)) {
            return MemoryPrivacyVerdict.BlockedNeverStore(
                category = "government_or_security_id",
                reason = "Government IDs, SSN/Aadhaar/PAN, passport numbers, and CVVs cannot be saved to memory."
            )
        }
        if (containsLuhnCardNumber(content)) {
            return MemoryPrivacyVerdict.BlockedNeverStore(
                category = "payment_card",
                reason = "Payment card numbers cannot be saved to memory."
            )
        }

        val sensitiveMatch = when {
            healthRegex.containsMatchIn(content) -> "health" to "Health and medical details require explicit consent and isolated storage."
            financeRegex.containsMatchIn(content) -> "finances" to "Personal financial details require explicit consent and isolated storage."
            legalRegex.containsMatchIn(content) -> "legal" to "Legal matters require explicit consent and isolated storage."
            intimateRegex.containsMatchIn(content) -> "intimate" to "Intimate details require explicit consent and isolated storage."
            else -> null
        }

        if (sensitiveMatch != null) {
            val isIsolatedPath = targetRelativePath.trim().replace('\\', '/').trimStart('/')
                .lowercase().startsWith("sensitive/")
            if (!hasSensitiveConsent) {
                return MemoryPrivacyVerdict.RequiresConsent(
                    sensitiveCategory = sensitiveMatch.first,
                    reason = sensitiveMatch.second
                )
            }
            if (!isIsolatedPath) {
                return MemoryPrivacyVerdict.BlockedNeverStore(
                    category = "sensitive_isolation",
                    reason = "Sensitive '${sensitiveMatch.first}' notes must be stored inside sensitive/ instead of general memory files."
                )
            }
        }

        return MemoryPrivacyVerdict.Allowed
    }

    internal fun containsLuhnCardNumber(text: String): Boolean {
        cardCandidateRegex.findAll(text).forEach { match ->
            val digits = match.value.filter { it.isDigit() }
            if (digits.length in 13..19 && passesLuhn(digits)) {
                return true
            }
        }
        return false
    }

    private fun passesLuhn(digits: String): Boolean {
        var sum = 0
        var alternate = false
        for (i in digits.length - 1 downTo 0) {
            var n = digits[i] - '0'
            if (alternate) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            alternate = !alternate
        }
        return sum % 10 == 0
    }
}

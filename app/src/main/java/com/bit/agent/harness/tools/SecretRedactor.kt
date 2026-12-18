package com.bit.agent.harness.tools

import com.bit.github.redactGitHubSecrets

/**
 * Scrubs common secret shapes and credential URLs from tool output before returning
 * observations to the model, chat database, or UI.
 * Ported from AndroidHarness SecretRedactor (MIT License).
 */
object SecretRedactor {

    private class Rule(val regex: Regex, val replacement: String)

    private val PREFIX_RULES = listOf(
        Rule(
            Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z ]*PRIVATE KEY-----"""),
            "[redacted]",
        ),
        Rule(Regex("""\bsk-[A-Za-z0-9]{10,}"""), "[redacted]"),
        Rule(Regex("""\bsk-(?:proj|svcacct|admin|org|or-v1)-[A-Za-z0-9_\-]{12,}"""), "[redacted]"),
        Rule(Regex("""\bsk-ant-[A-Za-z0-9_\-]{12,}"""), "[redacted]"),
        Rule(Regex("""\bgsk_[A-Za-z0-9]{16,}"""), "[redacted]"),
        Rule(Regex("""\bxai-[A-Za-z0-9]{16,}"""), "[redacted]"),
        Rule(Regex("""\bpplx-[A-Za-z0-9]{16,}"""), "[redacted]"),
        Rule(Regex("""\bfw_[A-Za-z0-9]{16,}"""), "[redacted]"),
        Rule(Regex("""\br8_[A-Za-z0-9]{16,}"""), "[redacted]"),
        Rule(Regex("""\bhf_[A-Za-z0-9]{16,}"""), "[redacted]"),
        Rule(Regex("""\btgp_v1_[A-Za-z0-9_\-]{12,}"""), "[redacted]"),
        Rule(Regex("""\btvly-[A-Za-z0-9_\-]{12,}"""), "[redacted]"),
        Rule(Regex("""\bfc-[A-Za-z0-9]{24,}"""), "[redacted]"),
        Rule(Regex("""\bjina_[A-Za-z0-9_\-]{24,}"""), "[redacted]"),
        Rule(Regex("""\b(?:AKIA|ASIA)[0-9A-Z]{16}\b"""), "[redacted]"),
        Rule(Regex("""\bAIza[0-9A-Za-z\-_]{20,}"""), "[redacted]"),
        Rule(Regex("""\bya29\.[A-Za-z0-9_\-]{20,}"""), "[redacted]"),
        Rule(Regex("""\bdop_v1_[0-9a-f]{64}"""), "[redacted]"),
        Rule(Regex("""\bsbp_[A-Za-z0-9]{24,}"""), "[redacted]"),
        Rule(Regex("""\bsb_(?:publishable|secret)_[A-Za-z0-9_\-]{12,}"""), "[redacted]"),
        Rule(Regex("""\bgh[posru]_[A-Za-z0-9]{16,}"""), "[redacted]"),
        Rule(Regex("""github_pat_[A-Za-z0-9_]{20,}"""), "[redacted]"),
        Rule(Regex("""\bglpat-[A-Za-z0-9_\-]{16,}"""), "[redacted]"),
        Rule(Regex("""\bnpm_[A-Za-z0-9]{32,}"""), "[redacted]"),
        Rule(Regex("""\bdckr_pat_[A-Za-z0-9_\-]{16,}"""), "[redacted]"),
        Rule(Regex("""\bnapi-[A-Za-z0-9]{32,}"""), "[redacted]"),
        Rule(Regex("""\blin_api_[A-Za-z0-9]{24,}"""), "[redacted]"),
        Rule(Regex("""\b[sr]k_(?:live|test)_[A-Za-z0-9]{16,}"""), "[redacted]"),
        Rule(Regex("""\bwhsec_[A-Za-z0-9]{16,}"""), "[redacted]"),
        Rule(Regex("""\bSG\.[A-Za-z0-9_\-]{16,}\.[A-Za-z0-9_\-]{16,}"""), "[redacted]"),
        Rule(Regex("""\b(?:AC|SK)[0-9a-fA-F]{32}\b"""), "[redacted]"),
        Rule(Regex("""\bxox[abpros]-[A-Za-z0-9\-]{10,}"""), "[redacted]"),
        Rule(Regex("""\b\d{8,10}:[A-Za-z0-9_\-]{33,}"""), "[redacted]"),
        Rule(Regex("""\beyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]*"""), "[redacted]"),
        Rule(Regex("""(?i)\bBearer\s+\S+"""), "[redacted]"),
        Rule(Regex("""(?i)\bBasic\s+[A-Za-z0-9+/=]{16,}"""), "[redacted]"),
        Rule(
            Regex("""([a-zA-Z][A-Za-z0-9+.\-]{1,20}://)[^\s/@:]{1,64}:[^\s/@]{6,}@"""),
            "$1[redacted]@",
        ),
    )

    private val ASSIGNMENT = Regex(
        "(?m)(?<![A-Za-z0-9])([A-Za-z0-9_.\\-]{1,64})" +
            "([\"']?[^\\S\\r\\n]{0,8}[=:][^\\S\\r\\n]{0,8}[\"']?)" +
            "([A-Za-z0-9+/_\\-]{16,})(?![A-Za-z0-9_(])",
    )

    private val PASSWORD = Regex(
        "(?m)(?<![A-Za-z0-9])([A-Za-z0-9_.\\-]{1,64})" +
            "([\"']?[^\\S\\r\\n]{0,8}[=:][^\\S\\r\\n]{0,8}[\"']?)" +
            "([^\\s\"']{3,})",
    )

    private val SECRET_KEY_SUFFIXES = listOf("key", "token", "secret", "auth", "apikey", "pat", "bearer", "credential", "credentials")

    private fun looksCredentialName(name: String): Boolean {
        val lower = name.lowercase()
        return SECRET_KEY_SUFFIXES.any { lower == it || lower.endsWith("_$it") || lower.endsWith("-$it") || lower.endsWith(".$it") }
    }

    private fun looksPasswordName(name: String): Boolean {
        val lower = name.lowercase()
        return lower == "password" || lower == "passwd" || lower == "pwd" ||
            lower.endsWith("_password") || lower.endsWith("_passwd") || lower.endsWith("-password")
    }

    private val runtimeSecrets = java.util.concurrent.CopyOnWriteArraySet<String>()

    fun registerRuntimeSecret(secret: String?) {
        val trimmed = secret?.trim().orEmpty()
        if (trimmed.length >= 10) {
            runtimeSecrets.add(trimmed)
        }
    }

    fun redact(text: String): String {
        if (text.isEmpty()) return text
        var out = redactGitHubSecrets(text)
        for (secret in runtimeSecrets) {
            if (out.contains(secret)) {
                out = out.replace(secret, "[redacted]")
            }
        }
        for (rule in PREFIX_RULES) {
            out = rule.regex.replace(out, rule.replacement)
        }
        out = ASSIGNMENT.replace(out) { m ->
            if (looksCredentialName(m.groupValues[1])) {
                m.groupValues[1] + m.groupValues[2] + "[redacted]"
            } else {
                m.value
            }
        }
        out = PASSWORD.replace(out) { m ->
            if (looksPasswordName(m.groupValues[1])) {
                m.groupValues[1] + m.groupValues[2] + "[redacted]"
            } else {
                m.value
            }
        }
        return out
    }
}

package `in`.vickyapp.mnemo.backup

/** What the secret sheet accepts, apart from the screen, so it can be tested. */
object BackupSecretRules {
    private fun length(text: String) = text.codePointCount(0, text.length)

    fun passwordIsValid(password: String, confirmation: String) =
        length(password) >= BackupCrypto.MINIMUM_PASSWORD_LENGTH && password == confirmation

    /** Quiet while the person is still typing the first field; once there is enough for a password, says if the second does not match. */
    fun passwordProblem(password: String, confirmation: String): BackupError? = when {
        password.isEmpty() -> null
        length(password) < BackupCrypto.MINIMUM_PASSWORD_LENGTH -> BackupError.PasswordTooShort
        confirmation.isNotEmpty() && confirmation != password -> BackupError.PasswordsDoNotMatch
        else -> null
    }

    fun keyMatches(typed: String, expected: ByteArray): Boolean =
        runCatching { BackupCrypto.parseKey(typed).contentEquals(expected) }.getOrDefault(false)

    /** Says nothing until all 64 digits are in, then whether they are the right ones. */
    fun keyIsWrong(typed: String, expected: ByteArray): Boolean {
        val digits = typed.filter { !it.isWhitespace() && it != '-' && it != ':' }
        return digits.length >= BackupCrypto.KEY_LENGTH * 2 && !keyMatches(typed, expected)
    }
}

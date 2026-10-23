package `in`.vickyapp.mnemo.data.security

/**
 * Wraps and unwraps the database passphrase. Production uses the AndroidKeyStore
 * ([KeystoreKeyWrapper]); tests substitute a fake, because the Keystore does not exist on the JVM.
 */
interface KeyWrapper {
    /** Returns an opaque blob that only [unwrap] on this device can turn back into [plain]. */
    fun wrap(plain: ByteArray): ByteArray

    /** @throws KeyUnwrapException if the blob is damaged or the wrapping key is gone. */
    fun unwrap(wrapped: ByteArray): ByteArray
}

class KeyUnwrapException(cause: Throwable? = null) :
    Exception("The database key could not be unwrapped", cause)

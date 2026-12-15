package android.hardware.fingerprint;

import android.os.CancellationSignal;
import android.os.Handler;

import java.security.Signature;

import javax.crypto.Cipher;
import javax.crypto.Mac;

/** Compile-only stub (see build.gradle). Signatures match the Android framework class. */
@Deprecated
public class FingerprintManager {
    public static final int FINGERPRINT_ERROR_CANCELED = 5;

    public boolean isHardwareDetected() {
        throw new RuntimeException("Stub!");
    }

    public boolean hasEnrolledFingerprints() {
        throw new RuntimeException("Stub!");
    }

    public void authenticate(CryptoObject crypto, CancellationSignal cancel, int flags, AuthenticationCallback callback, Handler handler) {
        throw new RuntimeException("Stub!");
    }

    public static final class CryptoObject {
        public CryptoObject(Signature signature) {
            throw new RuntimeException("Stub!");
        }

        public CryptoObject(Cipher cipher) {
            throw new RuntimeException("Stub!");
        }

        public CryptoObject(Mac mac) {
            throw new RuntimeException("Stub!");
        }

        public Signature getSignature() {
            throw new RuntimeException("Stub!");
        }

        public Cipher getCipher() {
            throw new RuntimeException("Stub!");
        }

        public Mac getMac() {
            throw new RuntimeException("Stub!");
        }
    }

    public static class AuthenticationResult {
        public CryptoObject getCryptoObject() {
            throw new RuntimeException("Stub!");
        }
    }

    public abstract static class AuthenticationCallback {
        public void onAuthenticationError(int errorCode, CharSequence errString) {
        }

        public void onAuthenticationHelp(int helpCode, CharSequence helpString) {
        }

        public void onAuthenticationSucceeded(AuthenticationResult result) {
        }

        public void onAuthenticationFailed() {
        }
    }
}

package com.bit.ui.components

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.widget.Toast

/**
 * Fingerprint / biometric + device credential confirmation helper modeled on AndroidHarness's
 * Full Access biometric gate. Used when enabling [com.bit.agent.approval.ApprovalMode.TURBO].
 */
object TurboBiometricAuth {

    @Suppress("DEPRECATION")
    fun requireTurboApproval(
        context: Context,
        title: String = "Enable Turbo Mode",
        subtitle: String = "Confirm with your fingerprint or screen lock",
        onApproved: () -> Unit,
        onDenied: ((String) -> Unit)? = null
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val authenticators =
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            val manager = context.getSystemService(BiometricManager::class.java)
            val status = manager?.canAuthenticate(authenticators)
                ?: BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE
            if (status != BiometricManager.BIOMETRIC_SUCCESS) {
                val msg = if (status == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
                    "Set up a fingerprint or screen lock first to enable Turbo mode."
                } else {
                    "Biometric authentication is not available on this device."
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                onDenied?.invoke(msg)
                return
            }
            val prompt = BiometricPrompt.Builder(context)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(authenticators)
                .build()
            prompt.authenticate(
                CancellationSignal(),
                context.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        onApproved()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        onDenied?.invoke(errString?.toString().orEmpty())
                    }
                }
            )
            return
        }

        // API 29 path
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km == null || !km.isDeviceSecure) {
            val msg = "Set up a fingerprint or screen lock first to enable Turbo mode."
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            onDenied?.invoke(msg)
            return
        }
        val prompt = BiometricPrompt.Builder(context)
            .setTitle(title)
            .setSubtitle(subtitle)
            .setDeviceCredentialAllowed(true)
            .build()
        prompt.authenticate(
            CancellationSignal(),
            context.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    onApproved()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    onDenied?.invoke(errString?.toString().orEmpty())
                }
            }
        )
    }
}

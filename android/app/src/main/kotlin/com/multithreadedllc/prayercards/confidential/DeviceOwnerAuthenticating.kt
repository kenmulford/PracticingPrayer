package com.multithreadedllc.prayercards.confidential

import android.app.Activity
import android.app.KeyguardManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.annotation.StringRes
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class DeviceOwnerAuthOutcome { Success, Failed, PasscodeNotSet }

fun interface DeviceOwnerAuthenticating {
    /** Call on the main thread. */
    suspend fun authenticate(@StringRes reason: Int): DeviceOwnerAuthOutcome
}

/** An activity, as far as the system's prompts need one. */
internal interface PromptHost {
    val taskId: Int

    /** False unless the activity is started and has not saved its state, which drops a prompt unanswered. */
    val canShow: Boolean

    fun showBiometricPrompt(@StringRes reason: Int)

    /** False when the device has no screen lock to show. */
    fun showScreenLock(@StringRes reason: Int): Boolean
}

/**
 * The system's own prompt, one at a time. The request waits here and not in the activity, so that a
 * prompt open across a recreation still answers. Use on the main thread.
 */
class SystemDeviceOwnerAuthenticator(
    private val isDeviceSecure: () -> Boolean,
    private val apiLevel: Int = Build.VERSION.SDK_INT,
) : DeviceOwnerAuthenticating {
    private class Request(val taskId: Int) {
        val outcome = CompletableDeferred<DeviceOwnerAuthOutcome>()
    }

    private val onePrompt = Mutex()
    private val hosts = mutableListOf<PromptHost>()
    private var pending: Request? = null

    // Below API 28 `androidx.biometric` calls the fingerprint service, which needs a permission
    // that the app removes.
    internal val usesBiometricPrompt: Boolean get() = apiLevel >= Build.VERSION_CODES.P

    internal fun attach(host: PromptHost) {
        hosts += host
    }

    /**
     * Call as the host's activity is destroyed. A biometric prompt's result is kept across a change of
     * configuration and lost with any other destroyed activity. The screen-lock screen's result is
     * delivered to the activity that is built next, unless this one finishes.
     */
    internal fun detach(host: PromptHost, isFinishing: Boolean, isChangingConfigurations: Boolean) {
        hosts -= host
        val isResultLost = isFinishing || usesBiometricPrompt && !isChangingConfigurations
        // By task, because a recreation puts another host in the place of the one that showed it.
        if (isResultLost) pending?.takeIf { it.taskId == host.taskId }?.outcome?.complete(DeviceOwnerAuthOutcome.Failed)
    }

    override suspend fun authenticate(@StringRes reason: Int): DeviceOwnerAuthOutcome = onePrompt.withLock {
        val host = hosts.lastOrNull { it.canShow } ?: return@withLock DeviceOwnerAuthOutcome.Failed
        if (!isDeviceSecure()) return@withLock DeviceOwnerAuthOutcome.PasscodeNotSet
        val request = Request(host.taskId)
        pending = request
        try {
            if (usesBiometricPrompt) {
                host.showBiometricPrompt(reason)
            } else if (!host.showScreenLock(reason)) {
                request.outcome.complete(DeviceOwnerAuthOutcome.PasscodeNotSet)
            }
            request.outcome.await()
        } finally {
            pending = null
        }
    }

    internal fun onPromptSucceeded() = answer(DeviceOwnerAuthOutcome.Success)

    internal fun onPromptError(errorCode: Int) = answer(
        if (errorCode == BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL) {
            DeviceOwnerAuthOutcome.PasscodeNotSet
        } else {
            DeviceOwnerAuthOutcome.Failed
        },
    )

    internal fun onScreenLockResult(passed: Boolean) =
        answer(if (passed) DeviceOwnerAuthOutcome.Success else DeviceOwnerAuthOutcome.Failed)

    private fun answer(outcome: DeviceOwnerAuthOutcome) {
        pending?.outcome?.complete(outcome)
    }
}

/**
 * The prompts of one activity. Make one in every `onCreate`, which is what connects a prompt that is
 * already open, and its result, to [authenticator].
 */
internal class ActivityPromptHost(
    private val activity: FragmentActivity,
    private val authenticator: SystemDeviceOwnerAuthenticator,
) : PromptHost {
    private val screenLock = activity.registerForActivityResult(StartActivityForResult()) { result ->
        authenticator.onScreenLockResult(result.resultCode == Activity.RESULT_OK)
    }

    private val biometricPrompt = if (authenticator.usesBiometricPrompt) {
        BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            // `onAuthenticationFailed` is left alone, because a rejected finger or face leaves the
            // prompt open.
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    authenticator.onPromptSucceeded()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    authenticator.onPromptError(errorCode)
                }
            },
        )
    } else {
        null
    }

    override val taskId: Int get() = activity.taskId

    override val canShow: Boolean
        get() = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
            !activity.supportFragmentManager.isStateSaved

    override fun showBiometricPrompt(@StringRes reason: Int) {
        checkNotNull(biometricPrompt).authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(activity.getString(reason))
                .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                .build(),
        )
    }

    // The replacement is `androidx.biometric`, which is not used on the versions that call this.
    @Suppress("DEPRECATION")
    override fun showScreenLock(@StringRes reason: Int): Boolean {
        val intent = activity.getSystemService(KeyguardManager::class.java)
            .createConfirmDeviceCredentialIntent(activity.getString(reason), null)
            ?: return false
        screenLock.launch(intent)
        return true
    }
}

package com.example.data.cloud

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed interface GoogleSignInOutcome {
    data class Success(val user: FirebaseUser) : GoogleSignInOutcome
    data object Cancelled : GoogleSignInOutcome
    data object NoAuthorizedCredential : GoogleSignInOutcome
    data class Failure(val message: String) : GoogleSignInOutcome
}

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

object GoogleAuthHelper {

    private const val TAG = "Auth"

    fun isFirebaseAvailable(context: Context): Boolean {
        return runCatching { FirebaseApp.getApps(context.applicationContext).isNotEmpty() }
            .getOrDefault(false)
    }

    fun currentUserOrNull(context: Context): FirebaseUser? {
        if (!isFirebaseAvailable(context)) return null
        return runCatching { Firebase.auth.currentUser }.getOrNull()
    }

    private fun resolveWebClientId(context: Context): String? {
        return runCatching { context.getString(R.string.default_web_client_id) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    suspend fun attemptAutoSignIn(context: Context): GoogleSignInOutcome {
        if (!isFirebaseAvailable(context)) {
            return GoogleSignInOutcome.NoAuthorizedCredential
        }
        val existing = runCatching { Firebase.auth.currentUser }.getOrNull()
        if (existing != null) {
            return GoogleSignInOutcome.Success(existing)
        }
        val activity = context.findActivity() ?: return GoogleSignInOutcome.NoAuthorizedCredential
        val serverClientId = resolveWebClientId(activity)
            ?: return GoogleSignInOutcome.NoAuthorizedCredential

        return try {
            val credentialManager = CredentialManager.create(activity)
            val option = GetGoogleIdOption.Builder()
                .setServerClientId(serverClientId)
                .setFilterByAuthorizedAccounts(true)
                .setAutoSelectEnabled(true)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(option)
                .build()
            val result = credentialManager.getCredential(activity, request)
            val firebaseUser = exchangeCredential(result.credential)
            GoogleSignInOutcome.Success(firebaseUser)
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Auto Google sign-in cancelled", e)
            GoogleSignInOutcome.Cancelled
        } catch (e: NoCredentialException) {
            Log.d(TAG, "No previously authorized Google credential found")
            GoogleSignInOutcome.NoAuthorizedCredential
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Auto Google sign-in unavailable: ${e.message}")
            GoogleSignInOutcome.NoAuthorizedCredential
        } catch (e: Exception) {
            Log.w(TAG, "Auto Google sign-in failed", e)
            GoogleSignInOutcome.NoAuthorizedCredential
        }
    }

    suspend fun signInWithGoogle(context: Context): GoogleSignInOutcome {
        if (!isFirebaseAvailable(context)) {
            return GoogleSignInOutcome.Failure("Сервисы аккаунта недоступны на этом устройстве")
        }
        val activity = context.findActivity()
            ?: return GoogleSignInOutcome.Failure("Не удалось открыть окно входа Google")
        val serverClientId = resolveWebClientId(activity)
            ?: return GoogleSignInOutcome.Failure("Не найден идентификатор Google-входа")

        return try {
            val credentialManager = CredentialManager.create(activity)
            val option = GetSignInWithGoogleOption.Builder(serverClientId)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(option)
                .build()
            val result = credentialManager.getCredential(activity, request)
            val firebaseUser = exchangeCredential(result.credential)
            GoogleSignInOutcome.Success(firebaseUser)
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google sign-in cancelled by user", e)
            GoogleSignInOutcome.Cancelled
        } catch (e: NoCredentialException) {
            Log.w(TAG, "No Google accounts available on device", e)
            GoogleSignInOutcome.Failure("На устройстве не найден аккаунт Google")
        } catch (e: GetCredentialException) {
            Log.e(TAG, "Credential Manager error during Google sign-in", e)
            GoogleSignInOutcome.Failure(
                e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
                    ?: "Не удалось войти через Google",
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected Google sign-in error", e)
            GoogleSignInOutcome.Failure(
                e.message?.takeIf { it.isNotBlank() } ?: "Ошибка входа через Google",
            )
        }
    }

    suspend fun signOut(context: Context): Result<Unit> {
        return withContext(NonCancellable) {
            try {
                runCatching {
                    val credentialManager = CredentialManager.create(context.applicationContext)
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                }.onFailure { err ->
                    Log.w(TAG, "Failed to clear credential state on sign-out", err)
                }
                if (isFirebaseAvailable(context)) {
                    Firebase.auth.signOut()
                }
                Result.success(Unit)
            } catch (e: Exception) {
                Log.e(TAG, "Sign-out failed", e)
                Result.failure(e)
            }
        }
    }

    private suspend fun exchangeCredential(
        credential: androidx.credentials.Credential,
    ): FirebaseUser {
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
            val authResult = Firebase.auth.signInWithCredential(firebaseCred).await()
            return authResult.user
                ?: throw IllegalStateException("Firebase вернул пустого пользователя")
        }
        throw IllegalStateException("Получен неподдерживаемый тип учётных данных Google")
    }
}

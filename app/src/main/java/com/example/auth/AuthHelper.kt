package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val TAG = "Auth"

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    if (clientId.isBlank() || clientId == "YOUR_WEB_CLIENT_ID") {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    val hostContext = context.findActivity() ?: context
    scope.launch {
        try {
            val cred = credentialManager.getCredential(hostContext, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {},
    onLaunchLegacyFallback: ((Intent) -> Unit)? = null
) {
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
    }
    if (clientId.isBlank() || clientId == "YOUR_WEB_CLIENT_ID") {
        onAuthError("Google Sign-In is not configured. Add your Firebase Web client ID to app/src/main/res/values/strings.xml.")
        return
    }
    val activity = context.findActivity()
    if (activity == null) {
        onAuthError("Unable to resolve Activity for Google Sign-In.")
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type received.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: NoCredentialException) {
            Log.w(TAG, "No Google credentials found via CredentialManager: ${e.message}", e)
            val fallbackIntent = buildLegacyGoogleSignInIntent(activity, clientId)
            if (onLaunchLegacyFallback != null && fallbackIntent != null) {
                onLaunchLegacyFallback(fallbackIntent)
            } else {
                onAuthError("No Google account found on this device. Add a Google account in Settings and try again.")
            }
        } catch (e: GetCredentialUnsupportedException) {
            Log.w(TAG, "CredentialManager unsupported on device, trying GoogleSignIn fallback", e)
            val fallbackIntent = buildLegacyGoogleSignInIntent(activity, clientId)
            if (onLaunchLegacyFallback != null && fallbackIntent != null) {
                onLaunchLegacyFallback(fallbackIntent)
            } else {
                onAuthError(e.errorMessage?.toString() ?: "Google Sign-In is not supported on this device.")
            }
        } catch (e: GetCredentialProviderConfigurationException) {
            Log.w(TAG, "CredentialManager provider configuration error, trying GoogleSignIn fallback", e)
            val fallbackIntent = buildLegacyGoogleSignInIntent(activity, clientId)
            if (onLaunchLegacyFallback != null && fallbackIntent != null) {
                onLaunchLegacyFallback(fallbackIntent)
            } else {
                onAuthError(e.errorMessage?.toString() ?: "Google Play Services credential provider is unavailable.")
            }
        } catch (e: GetCredentialException) {
            Log.e(TAG, "CredentialManager failed (${e.type})", e)
            val fallbackIntent = buildLegacyGoogleSignInIntent(activity, clientId)
            if (onLaunchLegacyFallback != null && fallbackIntent != null) {
                onLaunchLegacyFallback(fallbackIntent)
            } else {
                onAuthError(e.errorMessage?.toString() ?: e.localizedMessage ?: "Google Sign-In failed (${e.type}).")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Sign in failed.")
        }
    }
}

@Suppress("DEPRECATION")
private fun buildLegacyGoogleSignInIntent(activity: Activity, clientId: String): Intent? {
    return try {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(clientId)
            .requestEmail()
            .build()
        GoogleSignIn.getClient(activity, gso).signInIntent
    } catch (e: Exception) {
        Log.w(TAG, "Failed to create GoogleSignIn intent", e)
        null
    }
}

@Suppress("DEPRECATION")
fun handleLegacyGoogleSignInResult(
    data: Intent?,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: () -> Unit
) {
    if (data == null) {
        onAuthCancelled()
        return
    }
    scope.launch {
        try {
            val task = GoogleSignIn.getSignedInAccountFromIntent(data)
            val account = task.getResult(ApiException::class.java)
            val idToken = account?.idToken
            if (idToken.isNullOrBlank()) {
                onAuthError("Google Sign-In did not return an ID token. Check SHA-1 configuration in Firebase.")
                return@launch
            }
            Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await()
            onAuthSuccess()
        } catch (e: ApiException) {
            Log.w(TAG, "Legacy GoogleSignIn failed with status=${e.statusCode}: ${e.message}", e)
            when (e.statusCode) {
                CommonStatusCodes.CANCELED, 12501 -> onAuthCancelled()
                CommonStatusCodes.DEVELOPER_ERROR -> onAuthError(
                    "Google Sign-In SHA-1 mismatch (code 10). If you installed a Release APK on phone, its signing SHA-1 must be added in Firebase Console."
                )
                CommonStatusCodes.NETWORK_ERROR -> onAuthError("Network error during Google Sign-In. Check internet connection.")
                else -> onAuthError("Google Sign-In failed (code ${e.statusCode}). Please ensure a Google account is active on this device.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Legacy GoogleSignIn Firebase auth failed", e)
            onAuthError(e.localizedMessage ?: "Google Sign-In failed.")
        }
    }
}

fun signOut(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}

package com.example.spendwit

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.spendwit.data.UserProfile
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlin.coroutines.cancellation.CancellationException

object GoogleAuth {

    private fun extractCredential(
        credential: androidx.credentials.Credential
    ): AuthCredential {
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val token = GoogleIdTokenCredential.createFrom(credential.data)
            return GoogleAuthProvider.getCredential(token.idToken, null)
        }
        throw IllegalStateException("Unexpected credential type")
    }

    // Opens Google's account picker and returns the chosen account as a Firebase credential
    private suspend fun pickCredential(context: Context): AuthCredential {
        // default_web_client_id is generated from google-services.json
        val option = GetSignInWithGoogleOption
            .Builder(context.getString(R.string.default_web_client_id))
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val credential = CredentialManager.create(context).getCredential(context, request).credential
        return extractCredential(credential)
    }

    // Tries silent / single-tap authorized account first so deleting doesn't jump to the full Gmail list
    private suspend fun pickAuthorizedCredential(context: Context): AuthCredential {
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(context.getString(R.string.default_web_client_id))
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        return try {
            val credential = CredentialManager.create(context)
                .getCredential(context, request)
                .credential
            extractCredential(credential)
        } catch (e: CancellationException) {
            throw e
        } catch (_: GetCredentialCancellationException) {
            throw GetCredentialCancellationException()
        } catch (_: Exception) {
            pickCredential(context)
        }
    }

    suspend fun signIn(context: Context): Result<FirebaseUser> = try {
        val user = FirebaseAuth.getInstance()
            .signInWithCredential(pickCredential(context))
            .await()
            .user
        if (user != null) Result.success(user)
        else Result.failure(IllegalStateException("Firebase returned no user"))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    // Confirms it's really the signed-in account (used when Firebase requires recent login before deleting).
    // Choosing a different Google account fails and doesn't switch accounts.
    suspend fun reauthenticate(context: Context): Result<Unit> = try {
        val user = FirebaseAuth.getInstance().currentUser
            ?: throw IllegalStateException("Not signed in")
        user.reauthenticate(pickAuthorizedCredential(context)).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    // Text to show the user. null = the user simply closed the picker, so say nothing.
    fun messageFor(e: Throwable): String? = when {
        e is GetCredentialCancellationException -> null
        e is NoCredentialException ->
            "No Google account found on this phone. Add one in Settings, then try again."
        e is GetCredentialException ->
            "Google sign-in failed. Check your internet connection and try again."
        e is FirebaseAuthException && e.errorCode == "ERROR_USER_MISMATCH" ->
            "That's a different Google account. Please choose the account you're signed in with."
        else -> "Something went wrong. Please try again."
    }

    fun profileOf(user: FirebaseUser): UserProfile {
        val email = user.email.orEmpty()
        val name = user.displayName?.takeIf { it.isNotBlank() } ?: email.substringBefore('@')
        return UserProfile(name = name, email = email)
    }
}
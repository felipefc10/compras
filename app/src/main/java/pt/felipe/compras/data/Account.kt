package pt.felipe.compras.data

import android.app.Activity
import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.tasks.await

/**
 * The Google account this phone uses the list with. Without one the phone is an anonymous device and a list's
 * code is all it has; with one, a list can name the accounts allowed to open it (see firestore.rules).
 */
object Account {
    private val auth get() = FirebaseAuth.getInstance()

    /** The signed-in Google address, lower-case; null on an anonymous device. */
    val email: String? get() = auth.currentUser?.takeIf { !it.isAnonymous }?.email?.lowercase()

    /** The app's sign-in id, written into the build by Firebase once Google sign-in is switched on for the project. */
    private fun clientId(ctx: Context): String? =
        ctx.resources.getIdentifier("default_web_client_id", "string", ctx.packageName).takeIf { it != 0 }?.let(ctx::getString)

    fun available(ctx: Context): Boolean = clientId(ctx) != null

    /** Shows Google's account chooser and signs this phone in. Returns the address. */
    suspend fun signIn(activity: Activity): String {
        val id = clientId(activity) ?: error("O início de sessão com Google ainda não está ativo nesta versão.")
        val request = GetCredentialRequest.Builder().addCredentialOption(GetSignInWithGoogleOption.Builder(id).build()).build()
        val got = CredentialManager.create(activity).getCredential(activity, request).credential
        check(got is CustomCredential && got.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) { "Conta não reconhecida." }
        val google = GoogleAuthProvider.getCredential(GoogleIdTokenCredential.createFrom(got.data).idToken, null)
        val user = auth.currentUser
        if (user != null && user.isAnonymous) {
            // The anonymous device becomes this account; if the account was used before, switch to it instead.
            try { user.linkWithCredential(google).await() } catch (e: FirebaseAuthUserCollisionException) { auth.signInWithCredential(google).await() }
        } else auth.signInWithCredential(google).await()
        auth.currentUser?.getIdToken(true)?.await() // the address must be in the token before the rules check it
        return email ?: error("A conta não tem endereço de e-mail.")
    }

    /** Back to an anonymous device. */
    suspend fun signOut(ctx: Context) {
        auth.signOut()
        runCatching { CredentialManager.create(ctx).clearCredentialState(androidx.credentials.ClearCredentialStateRequest()) }
        auth.signInAnonymously().await()
    }
}

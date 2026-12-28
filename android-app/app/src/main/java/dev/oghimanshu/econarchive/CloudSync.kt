package dev.oghimanshu.econarchive

import android.content.Context
import android.content.SharedPreferences
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

/**
 * Snapshot of a student's local or cloud-synced study progress.
 */
data class SyncedProgress(
    val bookmarks: Set<String>,
    val completedUnits: Set<String>,
    val updatedAtMs: Long,
)

/**
 * Guest-mode-first Firebase Auth (Google Sign-In via Credential Manager) and
 * Cloud Firestore sync helper matching `firestore.rules`.
 *
 * Allowed Firestore fields in `users/{uid}`:
 * `bookmarks`, `completedUnits`, `quizAccuracy`, `flashcards`, `streak`,
 * `marginNotes`, `updatedAt`.
 */
object CloudSync {
    const val PREFS_ECON = "econ_prefs"
    const val PREFS_QUIZ = "smart_tutor_prefs"
    const val KEY_BOOKMARKS = "econ_bookmarks_v1"
    const val KEY_COMPLETED = "econ_completed_v1"
    const val KEY_FLASHCARDS = "econ_flashcards_v1"
    const val KEY_STREAK = "study_streak"
    private const val KEY_MARGIN_PREFIX = "margin_note_"
    private const val GOOGLE_APP_ID_RES_NAME = "google_app_id"
    private const val DEFAULT_WEB_CLIENT_ID_RES = "default_web_client_id"

    /**
     * Returns `true` if Firebase configuration (`google_app_id` string resource,
     * generated from `google-services.json`) is present in the app resources.
     */
    fun isConfigured(context: Context): Boolean {
        val resId = context.resources.getIdentifier(
            GOOGLE_APP_ID_RES_NAME,
            "string",
            context.packageName,
        )
        if (resId == 0) return false
        return runCatching { context.getString(resId).isNotBlank() }.getOrDefault(false)
    }

    private fun getWebClientId(context: Context): String? {
        val resId = context.resources.getIdentifier(
            DEFAULT_WEB_CLIENT_ID_RES,
            "string",
            context.packageName,
        )
        if (resId == 0) return null
        return runCatching { context.getString(resId).takeIf { it.isNotBlank() } }.getOrNull()
    }

    fun currentUser(context: Context): FirebaseUser? {
        if (!isConfigured(context)) return null
        return runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
    }

    /**
     * Returns the signed-in user's email address, or `null` when in Guest Mode.
     */
    fun getSignedInEmail(context: Context): String? = currentUser(context)?.email

    /**
     * Returns the signed-in user's display name, falling back to email.
     */
    fun getDisplayName(context: Context): String? {
        val user = currentUser(context) ?: return null
        return user.displayName?.takeIf { it.isNotBlank() } ?: user.email
    }

    /**
     * Returns a short human-readable label describing the current sync state.
     */
    fun syncStatusLabel(context: Context): String {
        val email = getSignedInEmail(context)
        return when {
            !isConfigured(context) -> "Guest Mode (Firebase not configured)"
            email.isNullOrBlank() -> "Guest Mode (Local only)"
            else -> "Synced as $email"
        }
    }

    /**
     * Launches Android Credential Manager for Google Sign-In and exchanges the
     * Google ID token with Firebase Authentication.
     *
     * Note: [context] must be an Activity context.
     */
    suspend fun signInWithGoogle(context: Context): Result<FirebaseUser> {
        if (!isConfigured(context)) {
            return Result.failure(IllegalStateException("Firebase is not configured in this build."))
        }
        val webClientId = getWebClientId(context)
            ?: return Result.failure(
                IllegalStateException("Missing default_web_client_id. Check google-services.json Web OAuth client.")
            )

        return try {
            val googleIdOption = GetGoogleIdOption.Builder()
                .setServerClientId(webClientId)
                .setFilterByAuthorizedAccounts(false)
                .setAutoSelectEnabled(false)
                .build()

            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()

            val credentialManager = CredentialManager.create(context)
            val response = credentialManager.getCredential(
                request = request,
                context = context,
            )
            val credential = response.credential
            if (credential !is CustomCredential ||
                credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                return Result.failure(IllegalStateException("Unexpected credential type received."))
            }

            val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
            val authResult = withTimeout(20_000L) {
                FirebaseAuth.getInstance().signInWithCredential(firebaseCred).await()
            }
            val user = authResult.user
                ?: return Result.failure(IllegalStateException("Firebase returned no user."))
            Result.success(user)
        } catch (_: GetCredentialCancellationException) {
            Result.failure(Exception("Sign-in cancelled."))
        } catch (_: NoCredentialException) {
            Result.failure(Exception("No Google account found on this device. Add one in Android Settings."))
        } catch (e: GetCredentialException) {
            Result.failure(Exception(e.message ?: "Google Sign-In failed."))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Google Sign-In failed."))
        }
    }

    suspend fun signOut(context: Context) {
        runCatching { FirebaseAuth.getInstance().signOut() }
        runCatching {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        }
    }

    /**
     * Pushes local progress (bookmarks, completed units, flashcards, quiz accuracy,
     * study streak, and margin notes) to `users/{uid}` in Firestore using the exact
     * field names enforced by `firestore.rules`.
     */
    suspend fun pushToCloud(context: Context): Result<Unit> {
        val user = currentUser(context)
            ?: return Result.failure(IllegalStateException("Sign in first to sync."))
        return try {
            val econPrefs = context.getSharedPreferences(PREFS_ECON, Context.MODE_PRIVATE)
            val quizPrefs = context.getSharedPreferences(PREFS_QUIZ, Context.MODE_PRIVATE)

            val bookmarks = econPrefs.getStringSet(KEY_BOOKMARKS, emptySet())
                .orEmpty()
                .filter { it.isNotBlank() }
                .take(500)
                .associateWith { true }

            val completedUnits = econPrefs.getStringSet(KEY_COMPLETED, emptySet())
                .orEmpty()
                .filter { it.isNotBlank() }
                .take(1000)
                .associateWith { true }

            val flashcardsMap = runCatching {
                val raw = econPrefs.getString(KEY_FLASHCARDS, "{}").orEmpty()
                if (raw.isBlank()) emptyMap()
                else jsonObjectToMap(JSONObject(raw), maxEntries = 2000)
            }.getOrDefault(emptyMap())

            val quizAccuracy = mutableMapOf<String, Map<String, Int>>()
            val allQuiz = quizPrefs.all
            for ((k, v) in allQuiz) {
                if (k.startsWith("total_") && v is Int && quizAccuracy.size < 500) {
                    val unitKey = k.removePrefix("total_")
                    val correct = (allQuiz["correct_$unitKey"] as? Int) ?: 0
                    quizAccuracy[unitKey] = mapOf("correct" to correct, "total" to v)
                }
            }

            val marginNotes = mutableMapOf<String, String>()
            for ((k, v) in econPrefs.all) {
                if (k.startsWith(KEY_MARGIN_PREFIX) && v is String && v.isNotBlank() && marginNotes.size < 500) {
                    marginNotes[k.removePrefix(KEY_MARGIN_PREFIX)] = v
                }
            }

            val streak = econPrefs.getInt(KEY_STREAK, 0).coerceIn(0, 10000)

            val payload = hashMapOf<String, Any>(
                "bookmarks" to bookmarks,
                "completedUnits" to completedUnits,
                "quizAccuracy" to quizAccuracy,
                "flashcards" to flashcardsMap,
                "streak" to streak,
                "marginNotes" to marginNotes,
                "updatedAt" to FieldValue.serverTimestamp(),
            )

            withTimeout(12_000L) {
                FirebaseFirestore.getInstance()
                    .collection("users")
                    .document(user.uid)
                    .set(payload, SetOptions.merge())
                    .await()
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Cloud sync failed."))
        }
    }

    /**
     * Pulls progress from `users/{uid}` in Firestore and merges it into local prefs.
     * If no remote document exists yet, uploads the local snapshot instead.
     */
    suspend fun pullFromCloud(context: Context): Result<Boolean> {
        val user = currentUser(context)
            ?: return Result.failure(IllegalStateException("Sign in first to restore."))
        return try {
            val snap = withTimeout(12_000L) {
                FirebaseFirestore.getInstance()
                    .collection("users")
                    .document(user.uid)
                    .get()
                    .await()
            }

            if (!snap.exists()) {
                pushToCloud(context)
                return Result.success(false)
            }

            val econPrefs = context.getSharedPreferences(PREFS_ECON, Context.MODE_PRIVATE)
            val quizPrefs = context.getSharedPreferences(PREFS_QUIZ, Context.MODE_PRIVATE)
            val econEditor = econPrefs.edit()
            val quizEditor = quizPrefs.edit()
            var changed = false

            snap.get("bookmarks")?.let { raw ->
                val remoteSet = parseIdSet(raw)
                val localSet = econPrefs.getStringSet(KEY_BOOKMARKS, emptySet()).orEmpty().toSet()
                if (remoteSet != localSet) {
                    econEditor.putStringSet(KEY_BOOKMARKS, remoteSet.toSet())
                    changed = true
                }
            }

            snap.get("completedUnits")?.let { raw ->
                val remoteSet = parseIdSet(raw)
                val localSet = econPrefs.getStringSet(KEY_COMPLETED, emptySet()).orEmpty().toSet()
                if (remoteSet != localSet) {
                    econEditor.putStringSet(KEY_COMPLETED, remoteSet.toSet())
                    changed = true
                }
            }

            (snap.get("flashcards") as? Map<*, *>)?.let { rawMap ->
                val json = mapToJsonObject(rawMap).toString()
                if (econPrefs.getString(KEY_FLASHCARDS, "{}") != json) {
                    econEditor.putString(KEY_FLASHCARDS, json)
                    changed = true
                }
            }

            (snap.get("quizAccuracy") as? Map<*, *>)?.let { rawMap ->
                for ((k, v) in rawMap) {
                    val key = k as? String ?: continue
                    val entry = v as? Map<*, *> ?: continue
                    val total = (entry["total"] as? Number)?.toInt() ?: continue
                    val correct = (entry["correct"] as? Number)?.toInt() ?: 0
                    if (quizPrefs.getInt("total_$key", -1) != total ||
                        quizPrefs.getInt("correct_$key", -1) != correct
                    ) {
                        quizEditor.putInt("total_$key", total)
                        quizEditor.putInt("correct_$key", correct)
                        changed = true
                    }
                }
            }

            (snap.get("marginNotes") as? Map<*, *>)?.let { rawMap ->
                for ((k, v) in rawMap) {
                    val chapterId = k as? String ?: continue
                    val note = v as? String ?: continue
                    if (econPrefs.getString("$KEY_MARGIN_PREFIX$chapterId", "") != note) {
                        econEditor.putString("$KEY_MARGIN_PREFIX$chapterId", note)
                        changed = true
                    }
                }
            }

            (snap.get("streak") as? Number)?.toInt()?.coerceIn(0, 10000)?.let { remoteStreak ->
                val localStreak = econPrefs.getInt(KEY_STREAK, 0)
                if (remoteStreak > localStreak) {
                    econEditor.putInt(KEY_STREAK, remoteStreak)
                    changed = true
                }
            }

            if (changed) {
                econEditor.apply()
                quizEditor.apply()
            }

            Result.success(changed)
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Restore failed."))
        }
    }

    /**
     * Exports local bookmarks and completed units from [prefs] into a [SyncedProgress] snapshot.
     */
    fun exportLocalProgress(prefs: SharedPreferences): SyncedProgress {
        val bookmarks = prefs.getStringSet(KEY_BOOKMARKS, emptySet()).orEmpty().toSet()
        val completedUnits = prefs.getStringSet(KEY_COMPLETED, emptySet()).orEmpty().toSet()
        return SyncedProgress(
            bookmarks = bookmarks,
            completedUnits = completedUnits,
            updatedAtMs = System.currentTimeMillis(),
        )
    }

    /**
     * Writes a remote [SyncedProgress] snapshot into local [prefs].
     */
    fun importRemoteProgress(prefs: SharedPreferences, progress: SyncedProgress) {
        prefs.edit()
            .putStringSet(KEY_BOOKMARKS, progress.bookmarks.toSet())
            .putStringSet(KEY_COMPLETED, progress.completedUnits.toSet())
            .apply()
    }

    private fun parseIdSet(raw: Any): Set<String> = when (raw) {
        is Map<*, *> -> raw.entries
            .filter { (k, v) -> k is String && k.isNotBlank() && v != false }
            .map { it.key as String }
            .toSet()
        is List<*> -> raw.filterIsInstance<String>().filter { it.isNotBlank() }.toSet()
        else -> emptySet()
    }

    private fun jsonObjectToMap(obj: JSONObject, maxEntries: Int = Int.MAX_VALUE): Map<String, Any> {
        val out = mutableMapOf<String, Any>()
        val keys = obj.keys()
        while (keys.hasNext() && out.size < maxEntries) {
            val key = keys.next()
            val value = obj.opt(key) ?: continue
            if (value === JSONObject.NULL) continue
            out[key] = when (value) {
                is JSONObject -> jsonObjectToMap(value)
                is JSONArray -> jsonArrayToList(value)
                is Boolean, is Number, is String -> value
                else -> value.toString()
            }
        }
        return out
    }

    private fun jsonArrayToList(arr: JSONArray): List<Any> {
        val out = mutableListOf<Any>()
        for (i in 0 until arr.length()) {
            val value = arr.opt(i) ?: continue
            if (value === JSONObject.NULL) continue
            out.add(
                when (value) {
                    is JSONObject -> jsonObjectToMap(value)
                    is JSONArray -> jsonArrayToList(value)
                    is Boolean, is Number, is String -> value
                    else -> value.toString()
                }
            )
        }
        return out
    }

    private fun mapToJsonObject(map: Map<*, *>): JSONObject {
        val obj = JSONObject()
        for ((k, v) in map) {
            val key = k as? String ?: continue
            when (v) {
                is Map<*, *> -> obj.put(key, mapToJsonObject(v))
                is List<*> -> obj.put(key, listToJsonArray(v))
                is Boolean, is Number, is String -> obj.put(key, v)
                null -> Unit
                else -> obj.put(key, v.toString())
            }
        }
        return obj
    }

    private fun listToJsonArray(list: List<*>): JSONArray {
        val arr = JSONArray()
        for (v in list) {
            when (v) {
                is Map<*, *> -> arr.put(mapToJsonObject(v))
                is List<*> -> arr.put(listToJsonArray(v))
                is Boolean, is Number, is String -> arr.put(v)
                null -> Unit
                else -> arr.put(v.toString())
            }
        }
        return arr
    }
}

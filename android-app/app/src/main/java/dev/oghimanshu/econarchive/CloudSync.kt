package dev.oghimanshu.econarchive

import android.content.Context
import android.content.SharedPreferences

/**
 * Snapshot of a student's local or cloud-synced study progress.
 */
data class SyncedProgress(
    val bookmarks: Set<String>,
    val completedUnits: Set<String>,
    val updatedAtMs: Long,
)

/**
 * Guest-mode-first Firebase Cloud Sync helper.
 *
 * This helper is intentionally compilation-safe without `google-services.json`
 * or the Firebase Gradle plugins applied, so `gradle assembleRelease` continues
 * to pass immediately.
 *
 * Once `google-services.json` is dropped in `android-app/app/`, add these 2 lines
 * to `android-app/app/build.gradle.kts`:
 * ```kotlin
 * id("com.google.gms.google-services")
 * implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
 * ```
 */
object CloudSync {
    const val KEY_BOOKMARKS = "econ_bookmarks_v1"
    const val KEY_COMPLETED = "econ_completed_v1"
    private const val GOOGLE_APP_ID_RES_NAME = "google_app_id"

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

    /**
     * Returns the signed-in user's email address, or `null` when in Guest Mode
     * or before Firebase Auth is wired up.
     */
    fun getSignedInEmail(): String? = null

    /**
     * Returns a short human-readable label describing the current sync state.
     */
    fun syncStatusLabel(context: Context): String {
        val email = getSignedInEmail()
        return when {
            !isConfigured(context) -> "Guest Mode (Local only)"
            email.isNullOrBlank() -> "Ready to sync (Not signed in)"
            else -> "Synced as $email"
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
}

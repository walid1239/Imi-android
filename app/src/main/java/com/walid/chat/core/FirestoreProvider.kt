package com.walid.chat.core

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.walid.chat.R
import java.util.Collections
import java.util.IdentityHashMap

object FirestoreProvider {
    private val configuredInstances =
        Collections.synchronizedSet(Collections.newSetFromMap(IdentityHashMap<FirebaseFirestore, Boolean>()))

    /**
     * Resolves the appropriate Firestore instance.
     * When targeting the real Firebase project (imi-indroid), uses the project's default database.
     * Falls back to standard default instance if a custom database ID is invalid or not found.
     */
    fun get(context: Context): FirebaseFirestore {
        val appContext = context.applicationContext
        val firebaseApp = runCatching { FirebaseApp.getInstance() }.getOrNull()
            ?: FirebaseApp.initializeApp(appContext)
            ?: FirebaseApp.getApps(appContext).firstOrNull()
            ?: return applyOfflineSettings(FirebaseFirestore.getInstance())

        val configuredId = runCatching {
            appContext.getString(R.string.firestore_database_id).trim()
        }.getOrDefault("")
        val instance = if (configuredId.isEmpty() || configuredId == "(default)" || configuredId.startsWith("ai-studio-android-")) {
            FirebaseFirestore.getInstance(firebaseApp)
        } else {
            runCatching { FirebaseFirestore.getInstance(firebaseApp, configuredId) }
                .getOrElse { FirebaseFirestore.getInstance(firebaseApp) }
        }
        return applyOfflineSettings(instance)
    }

    private fun applyOfflineSettings(db: FirebaseFirestore): FirebaseFirestore {
        if (!configuredInstances.add(db)) return db
        runCatching {
            val settings = com.google.firebase.firestore.FirebaseFirestoreSettings.Builder(db.firestoreSettings)
                .setLocalCacheSettings(
                    com.google.firebase.firestore.PersistentCacheSettings.newBuilder()
                        .setSizeBytes(104857600L) // 100 MB persistent offline cache
                        .build()
                )
                .build()
            db.firestoreSettings = settings
        }
        return db
    }
}

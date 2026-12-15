package com.walid.chat.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.walid.chat.R
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FirestoreProviderTest {

    private var createdNamedApp: FirebaseApp? = null

    @After
    fun tearDown() {
        createdNamedApp?.let { runCatching { it.delete() } }
        createdNamedApp = null
    }

    @Test
    fun returnsValidFirestoreInstance() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testAppName = "imi-firestore-provider-test"
        val testApp = runCatching { FirebaseApp.getInstance() }.getOrNull()
            ?: FirebaseApp.initializeApp(context)
            ?: FirebaseApp.getApps(context).firstOrNull()
            ?: FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setProjectId("demo-imi-test")
                    .setApplicationId("1:1234567890:android:abcdef123456")
                    .setApiKey("AIzaSyDummyKeyForRobolectricTestOnly")
                    .build(),
                testAppName
            ).also { createdNamedApp = it }
        assertNotNull(testApp)
        val firestore = FirestoreProvider.get(context)
        assertNotNull(firestore)
        org.junit.Assert.assertSame(
            com.google.firebase.firestore.FirebaseFirestore.getInstance(
                testApp,
                context.getString(R.string.firestore_database_id)
            ),
            firestore
        )
    }
}

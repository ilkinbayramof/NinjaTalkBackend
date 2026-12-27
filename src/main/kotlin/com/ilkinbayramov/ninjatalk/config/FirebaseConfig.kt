package com.ilkinbayramov.ninjatalk.config

import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import java.io.File

object FirebaseConfig {
    /**
     * Loads the service account from, in order:
     *  1. FIREBASE_CREDENTIALS_FILE - a path to the JSON, mounted into the container as a secret.
     *  2. firebase-adminsdk.json on the classpath - how local development has always worked.
     *
     * The file is deliberately not part of the image: it is git-ignored, so a build made from a
     * fresh clone would otherwise produce a server whose push notifications silently never fire.
     */
    fun initialize() {
        try {
            val path = System.getenv("FIREBASE_CREDENTIALS_FILE")?.takeIf { it.isNotBlank() }
            val stream =
                    if (path != null) {
                        val file = File(path)
                        if (!file.isFile) {
                            println(
                                    "❌ Firebase: FIREBASE_CREDENTIALS_FILE points at $path, " +
                                            "which does not exist. Push notifications are disabled."
                            )
                            return
                        }
                        file.inputStream()
                    } else {
                        FirebaseConfig::class.java.classLoader
                                .getResourceAsStream("firebase-adminsdk.json")
                    }

            if (stream == null) {
                println(
                        "❌ Firebase: no credentials found. Set FIREBASE_CREDENTIALS_FILE or add " +
                                "firebase-adminsdk.json to resources/. Push notifications are disabled."
                )
                return
            }

            val options =
                    FirebaseOptions.builder()
                            .setCredentials(stream.use { GoogleCredentials.fromStream(it) })
                            .build()

            FirebaseApp.initializeApp(options)
            println("✅ Firebase Admin SDK initialized successfully")
        } catch (e: Exception) {
            println("❌ Failed to initialize Firebase: ${e.message}")
            e.printStackTrace()
        }
    }
}

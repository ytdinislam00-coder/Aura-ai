package com.example.data.cloud

import androidx.annotation.Keep
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

@Keep
@IgnoreExtraProperties
data class CloudChatSession(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sessionId: String = "",
    val role: String = "user",
    val content: String = "",
    val sourceMode: String = "TEXT",
    val errorFlag: Boolean = false,
    val interrupted: Boolean = false,
    val hasImage: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

class ChatCloudRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun sessionsCollection(userId: String) =
        db.collection("users").document(userId).collection("sessions")

    private fun messagesCollection(userId: String, sessionId: String) =
        sessionsCollection(userId).document(sessionId).collection("messages")

    fun observeSessions(userId: String): Flow<List<CloudChatSession>> {
        val path = "users/$userId/sessions"
        return sessionsCollection(userId)
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.mapNotNull { doc ->
                    doc.toObject(
                        CloudChatSession::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
            }
            .catch { cause ->
                val ex = (cause as? Exception) ?: Exception(cause)
                logFirestoreError(ex, OperationType.LIST, path)
                throw ex
            }
    }

    fun observeMessages(userId: String, sessionId: String): Flow<List<CloudChatMessage>> {
        val path = "users/$userId/sessions/$sessionId/messages"
        return messagesCollection(userId, sessionId)
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.mapNotNull { doc ->
                    doc.toObject(
                        CloudChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
            }
            .catch { cause ->
                val ex = (cause as? Exception) ?: Exception(cause)
                logFirestoreError(ex, OperationType.LIST, path)
                throw ex
            }
    }

    suspend fun getMessagesOnce(userId: String, sessionId: String): List<CloudChatMessage> {
        val path = "users/$userId/sessions/$sessionId/messages"
        return try {
            val snapshot = messagesCollection(userId, sessionId)
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .get()
                .await()
            snapshot.documents.mapNotNull { doc ->
                doc.toObject(
                    CloudChatMessage::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.LIST, path)
            emptyList()
        }
    }

    suspend fun createSession(userId: String, rawTitle: String): Result<String> {
        val uid = auth.currentUser?.uid
        if (uid != userId) {
            return Result.failure(IllegalStateException("Authenticated user mismatch"))
        }
        val cleanTitle = rawTitle.trim().ifEmpty { "Aura AI Chat" }.take(120)
        val docRef = sessionsCollection(userId).document()
        val path = "users/$userId/sessions/${docRef.id}"
        return try {
            val payload = hashMapOf(
                "userId" to userId,
                "title" to cleanTitle,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun touchSession(userId: String, sessionId: String): Result<Unit> {
        val path = "users/$userId/sessions/$sessionId"
        return try {
            sessionsCollection(userId).document(sessionId)
                .update("updatedAt", FieldValue.serverTimestamp())
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addMessage(
        userId: String,
        sessionId: String,
        role: String,
        rawContent: String,
        sourceMode: String = "TEXT",
        errorFlag: Boolean = false,
        interrupted: Boolean = false,
        hasImage: Boolean = false
    ): Result<String> {
        val uid = auth.currentUser?.uid
        if (uid != userId) {
            return Result.failure(IllegalStateException("Authenticated user mismatch"))
        }
        val safeRole = if (role == "user") "user" else "model"
        val safeSource = when (sourceMode) {
            "VOICE", "LIVE_VISION" -> sourceMode
            else -> "TEXT"
        }
        val safeContent = rawContent.trim().ifEmpty { " " }.take(32_768)
        val docRef = messagesCollection(userId, sessionId).document()
        val path = "users/$userId/sessions/$sessionId/messages/${docRef.id}"
        return try {
            val payload = hashMapOf(
                "userId" to userId,
                "sessionId" to sessionId,
                "role" to safeRole,
                "content" to safeContent,
                "sourceMode" to safeSource,
                "errorFlag" to errorFlag,
                "interrupted" to interrupted,
                "hasImage" to hasImage,
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSession(userId: String, sessionId: String): Result<Unit> {
        val sessionPath = "users/$userId/sessions/$sessionId"
        return try {
            val msgDocs = messagesCollection(userId, sessionId).get().await().documents
            if (msgDocs.isNotEmpty()) {
                msgDocs.chunked(400).forEach { chunk ->
                    val batch = db.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
            }
            sessionsCollection(userId).document(sessionId).delete().await()
            Result.success(Unit)
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.DELETE, sessionPath)
            Result.failure(e)
        }
    }

    suspend fun deleteAllSessions(userId: String): Result<Unit> {
        val path = "users/$userId/sessions"
        return try {
            val sessionDocs = sessionsCollection(userId).get().await().documents
            for (sessionDoc in sessionDocs) {
                deleteSession(userId, sessionDoc.id).getOrThrow()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            logFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}

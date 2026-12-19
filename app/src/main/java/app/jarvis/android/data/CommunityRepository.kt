package app.jarvis.android.data

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.functions.FirebaseFunctions
import java.util.concurrent.ConcurrentHashMap

/**
 * Authenticated Community API. The server is authoritative for identity, IDs, privacy,
 * blocking and rate limits. This client never receives the private routing ID.
 */
object CommunityRepository {
    private var callsListener: ListenerRegistration? = null
    private var abuseListener: ListenerRegistration? = null
    private var friendListener: ListenerRegistration? = null
    private val announced = ConcurrentHashMap.newKeySet<String>()

    fun start(
        context: Context,
        onReady: () -> Unit,
        onIncoming: (requestId: String, callerUsername: String) -> Unit,
        onAbuse: (callerUsername: String) -> Unit,
        onFriendRequest: (callerUid: String, callerUsername: String) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (FirebaseApp.getApps(context).isEmpty()) {
            onError("Community server is not configured on this build yet.")
            return
        }
        val auth = FirebaseAuth.getInstance()
        val attachListeners: (String) -> Unit = { uid ->
            val db = FirebaseFirestore.getInstance()
            callsListener?.remove()
            abuseListener?.remove()
            friendListener?.remove()
            callsListener = db.collection("callRequests")
                .whereEqualTo("receiverUid", uid)
                .whereEqualTo("status", "ringing")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        onError("Could not receive Community requests.")
                    } else {
                        snapshot?.documentChanges?.filter { it.type == com.google.firebase.firestore.DocumentChange.Type.ADDED }?.forEach { change ->
                            val id = change.document.id
                            val caller = change.document.getString("callerUsername") ?: "a JARVIS user"
                            val expiry = change.document.getTimestamp("expiresAt")?.toDate()?.time ?: 0L
                            if (expiry > System.currentTimeMillis() && announced.add(id)) onIncoming(id, caller)
                        }
                    }
                }
            friendListener = db.collection("users").document(uid).collection("friendRequests")
                .addSnapshotListener { snapshot, error ->
                    if (error == null) snapshot?.documentChanges?.filter { it.type == com.google.firebase.firestore.DocumentChange.Type.ADDED }?.forEach { change ->
                        onFriendRequest(change.document.id, change.document.getString("callerUsername") ?: "a JARVIS user")
                    }
                }
            abuseListener = db.collection("users").document(uid).collection("abuseAlerts")
                .addSnapshotListener { snapshot, error ->
                    if (error == null) {
                        snapshot?.documentChanges?.filter { it.type == com.google.firebase.firestore.DocumentChange.Type.ADDED }?.forEach { change ->
                            onAbuse(change.document.getString("callerUsername") ?: "a user")
                        }
                    }
                }
            onReady()
        }
        val verifyBackend: (String) -> Unit = { uid ->
            FirebaseFunctions.getInstance().getHttpsCallable("communityHealth").call()
                .addOnSuccessListener { result ->
                    val status = (result.data as? Map<*, *>)?.get("status") as? String
                    if (status == "ready") attachListeners(uid)
                    else onError("Community backend health check failed. Please retry.")
                }
                .addOnFailureListener { error ->
                    onError("Community backend is not deployed or Firestore is not initialized. Firebase setup is incomplete. Details: ${error.localizedMessage ?: "backend unavailable"}")
                }
        }
        val current = auth.currentUser
        if (current != null) verifyBackend(current.uid)
        else auth.signInAnonymously()
            .addOnSuccessListener { result ->
                val uid = result.user?.uid
                if (uid == null) onError("Community sign-in failed.") else verifyBackend(uid)
            }
            .addOnFailureListener { onError("Community sign-in failed: ${it.localizedMessage ?: "try again"}") }
    }

    fun register(username: String, onSuccess: () -> Unit, onError: (String) -> Unit) =
        call("registerCommunityProfile", mapOf("username" to username), onSuccess, onError)

    fun lookup(user: String, onSuccess: (String) -> Unit, onUnavailable: () -> Unit, onError: (String) -> Unit) {
        FirebaseFunctions.getInstance().getHttpsCallable("lookupCommunityUser").call(mapOf("user" to user))
            .addOnSuccessListener { result ->
                val data = result.data as? Map<*, *>
                if (data?.get("status") == "found") onSuccess(data["username"] as? String ?: "")
                else onUnavailable()
            }
            .addOnFailureListener { onError(it.localizedMessage ?: "Search failed.") }
    }

    fun requestCall(user: String, onSuccess: (String) -> Unit, onError: (String) -> Unit) {
        FirebaseFunctions.getInstance().getHttpsCallable("requestCommunityCall").call(mapOf("user" to user))
            .addOnSuccessListener { result ->
                val data = result.data as? Map<*, *>
                if (data?.get("status") == "ringing") onSuccess("Request sent.")
                else onSuccess("User unavailable")
            }
            .addOnFailureListener { onError(it.localizedMessage ?: "Could not send request.") }
    }

    fun respond(requestId: String, accept: Boolean, onSuccess: () -> Unit, onError: (String) -> Unit) =
        call("respondCommunityCall", mapOf("requestId" to requestId, "decision" to if (accept) "accept" else "decline"), onSuccess, onError)

    fun setPrivacy(mode: String, onError: (String) -> Unit) {
        val serverMode = when (mode) {
            "Friends / Mutuals" -> "Friends"
            "Specific Contacts" -> "Allowlist"
            else -> mode
        }
        call("setCommunityPrivacy", mapOf("mode" to serverMode), {}, onError)
    }

    fun allow(username: String, onSuccess: () -> Unit, onError: (String) -> Unit) =
        call("setCommunityContactPermission", mapOf("username" to username), onSuccess, onError)

    fun block(user: String, onSuccess: () -> Unit, onError: (String) -> Unit) =
        callStatus("blockCommunityUser", mapOf("user" to user), onSuccess, onError)

    fun unblock(user: String, onSuccess: () -> Unit, onError: (String) -> Unit) =
        callStatus("unblockCommunityUser", mapOf("user" to user), onSuccess, onError)

    private fun callStatus(name: String, data: Map<String, Any>, onSuccess: () -> Unit, onError: (String) -> Unit) {
        FirebaseFunctions.getInstance().getHttpsCallable(name).call(data)
            .addOnSuccessListener { result ->
                val status = (result.data as? Map<*, *>)?.get("status") as? String
                if (status == "ok") onSuccess() else onError("User unavailable")
            }
            .addOnFailureListener { onError(it.localizedMessage ?: "Community request failed.") }
    }

    fun requestFriend(username: String, onSuccess: () -> Unit, onError: (String) -> Unit) =
        call("requestCommunityFriend", mapOf("username" to username), onSuccess, onError)

    fun respondFriend(callerUid: String, accept: Boolean, onSuccess: () -> Unit, onError: (String) -> Unit) =
        call("respondCommunityFriendRequest", mapOf("callerUid" to callerUid, "accept" to accept), onSuccess, onError)

    fun stop() {
        callsListener?.remove()
        abuseListener?.remove()
        friendListener?.remove()
        callsListener = null
        abuseListener = null
        friendListener = null
    }

    private fun call(name: String, data: Map<String, Any>, onSuccess: () -> Unit, onError: (String) -> Unit) {
        FirebaseFunctions.getInstance().getHttpsCallable(name).call(data)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onError(it.localizedMessage ?: "Community request failed.") }
    }
}

package app.jarvis.android.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class IncomingCommunityCall(val id: String, val caller: String)
data class IncomingCommunityFriendRequest(val uid: String, val caller: String)

object CommunityBus {
    private val _ready = MutableStateFlow(false)
    val ready = _ready.asStateFlow()
    private val _message = MutableStateFlow("Connecting to Community…")
    val message = _message.asStateFlow()
    private val _calls = MutableStateFlow<List<IncomingCommunityCall>>(emptyList())
    val calls = _calls.asStateFlow()
    private val _friends = MutableStateFlow<List<IncomingCommunityFriendRequest>>(emptyList())
    val friends = _friends.asStateFlow()
    private val _abuseCaller = MutableStateFlow("")
    val abuseCaller = _abuseCaller.asStateFlow()

    fun connected() { _ready.value = true; _message.value = "Community secure connection ready." }
    fun disconnected(reason: String) { _ready.value = false; _message.value = reason }
    fun setMessage(value: String) { _message.value = value }
    fun addCall(id: String, caller: String) { if (_calls.value.none { it.id == id }) _calls.value = _calls.value + IncomingCommunityCall(id, caller) }
    fun removeCall(id: String) { _calls.value = _calls.value.filterNot { it.id == id } }
    fun addFriend(uid: String, caller: String) { if (_friends.value.none { it.uid == uid }) _friends.value = _friends.value + IncomingCommunityFriendRequest(uid, caller) }
    fun removeFriend(uid: String) { _friends.value = _friends.value.filterNot { it.uid == uid } }
    fun setAbuse(caller: String) { _abuseCaller.value = caller }
    fun clearAbuse() { _abuseCaller.value = "" }
}

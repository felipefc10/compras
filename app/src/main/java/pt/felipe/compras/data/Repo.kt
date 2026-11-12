package pt.felipe.compras.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.conflate

data class Snapshot(val meta: ListMeta, val items: List<Item>, val pendingWrites: Boolean = false, val fromCache: Boolean = false)

/**
 * The shared list in Firestore. The 12-character list code is the document id and acts as the shared secret
 * (see firestore.rules). Firestore keeps a local copy, so everything works offline and syncs later.
 */
class ListRepo(private val db: FirebaseFirestore = FirebaseFirestore.getInstance()) {

    companion object {
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        fun newCode(): String {
            val r = SecureRandom()
            return (1..12).map { ALPHABET[r.nextInt(ALPHABET.length)] }.joinToString("")
        }
        fun formatCode(c: String) = c.chunked(4).joinToString("-")
        fun parseCode(s: String) = s.uppercase().replace(Regex("[^A-Z0-9]"), "")

        suspend fun signIn() {
            val auth = FirebaseAuth.getInstance()
            if (auth.currentUser == null) auth.signInAnonymously().await()
        }
    }

    private fun listDoc(id: String) = db.collection("lists").document(id)
    private fun items(id: String) = listDoc(id).collection("items")

    suspend fun create(): String {
        signIn()
        val id = newCode()
        // Created from a Google account, the list is that account's from the start.
        listDoc(id).set(ListMeta().let { mapOf("name" to it.name, "markets" to it.markets.map { m -> m.toMap() }, "createdAt" to System.currentTimeMillis(), "members" to listOfNotNull(Account.email)) }).await()
        Seed.items().chunked(400).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { batch.set(items(id).document(it.id), it.toMap()) }
            batch.commit().await()
        }
        return id
    }

    /** Returns true if a list with this code exists. */
    suspend fun exists(code: String): Boolean {
        signIn()
        return listDoc(parseCode(code)).get().await().exists()
    }

    fun observe(listId: String): Flow<Snapshot> {
        val meta = callbackFlow {
            // An error ends the listener for good (no sign-in yet, no access): pass it on so the app can try again.
            val reg = listDoc(listId).addSnapshotListener { s, e -> if (e != null) close(e) else if (s != null) trySend(metaFrom(s.data)) }
            awaitClose { reg.remove() }
        }
        val itemsFlow = callbackFlow {
            // Read off the main thread, one snapshot at a time. An item that didn't change stays the very same
            // object from one snapshot to the next, so a tap redraws its own row and not the whole screen.
            val worker = Executors.newSingleThreadExecutor()
            var last = emptyMap<String, Item>()
            val reg = items(listId).addSnapshotListener(worker, MetadataChanges.INCLUDE) { s, e ->
                if (e != null) close(e)
                else if (s != null) {
                    val list = s.documents.map { d -> itemFrom(d.id, d.data ?: emptyMap()).let { fresh -> last[d.id]?.takeIf { it == fresh } ?: fresh } }
                    last = list.associateBy { it.id }
                    trySend(Triple(list, s.metadata.hasPendingWrites(), s.metadata.isFromCache))
                }
            }
            awaitClose { reg.remove(); worker.shutdown() }
        }.conflate()
        return combine(meta, itemsFlow) { m, (list, pending, cache) -> Snapshot(m, list, pending, cache) }
    }

    // Writes are fire-and-forget: Firestore applies them locally at once and syncs when online.
    fun save(listId: String, item: Item) {
        items(listId).document(item.id).set(item.copy(updatedAt = System.currentTimeMillis()).toMap())
    }

    /** Replaces exactly the given top-level fields (nested maps like `products` are replaced, not merged). */
    fun patch(listId: String, id: String, fields: Map<String, Any?>) {
        val f = fields + ("updatedAt" to System.currentTimeMillis())
        // Increments must go through update(): with set(mergeFields) the field is overwritten by the delta.
        if (f.values.any { it is FieldValue }) items(listId).document(id).update(f)
        else items(listId).document(id).set(f, SetOptions.mergeFields(f.keys.toList()))
    }

    fun patchMany(listId: String, patches: List<Pair<String, Map<String, Any?>>>) {
        val batch = db.batch()
        val now = System.currentTimeMillis()
        patches.forEach { (id, fields) ->
            val f = fields + ("updatedAt" to now)
            if (f.values.any { it is FieldValue }) batch.update(items(listId).document(id), f)
            else batch.set(items(listId).document(id), f, SetOptions.mergeFields(f.keys.toList()))
        }
        batch.commit()
    }

    /**
     * Joins item [otherId] into [keepId] as one atomic step against the latest server copy, so a count the other
     * phone just changed is added, not overwritten. Offline (no transaction possible) it falls back to [keep]/[other]
     * as this phone last saw them, applied as one batch. Returns the merged item.
     */
    suspend fun merge(listId: String, keep: Item, other: Item, fields: (Item, Item) -> Map<String, Any?>): Item {
        val k = items(listId).document(keep.id)
        val o = items(listId).document(other.id)
        val fresh = runCatching {
            db.runTransaction { t ->
                val ks = t.get(k); val os = t.get(o)
                val a = if (ks.exists()) itemFrom(ks.id, ks.data ?: emptyMap()) else keep
                val b = if (os.exists()) itemFrom(os.id, os.data ?: emptyMap()) else null
                if (b == null) return@runTransaction a // already merged elsewhere
                val f = fields(a, b) + ("updatedAt" to System.currentTimeMillis())
                t.set(k, f, SetOptions.mergeFields(f.keys.toList()))
                t.delete(o)
                a
            }.await()
        }.getOrNull()
        if (fresh != null) return fresh
        val f = fields(keep, other) + ("updatedAt" to System.currentTimeMillis())
        db.batch().set(k, f, SetOptions.mergeFields(f.keys.toList())).delete(o).commit()
        return keep
    }

    fun delete(listId: String, id: String) {
        items(listId).document(id).delete()
    }

    /** The lists that name this Google account, newest first. */
    suspend fun listsOf(email: String): List<String> =
        db.collection("lists").whereArrayContains("members", email).get().await().documents
            .sortedByDescending { (it.get("createdAt") as? Number)?.toLong() ?: 0 }.map { it.id }

    /** Waits for the server, so the caller knows the change was allowed. */
    suspend fun addMember(listId: String, email: String) { listDoc(listId).update("members", FieldValue.arrayUnion(email)).await() }
    suspend fun removeMember(listId: String, email: String) { listDoc(listId).update("members", FieldValue.arrayRemove(email)).await() }

    fun saveMarkets(listId: String, markets: List<Market>) {
        listDoc(listId).set(mapOf("markets" to markets.map { it.toMap() }), SetOptions.merge())
    }
}

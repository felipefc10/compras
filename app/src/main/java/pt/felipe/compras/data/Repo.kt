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
        listDoc(id).set(ListMeta().let { mapOf("name" to it.name, "markets" to it.markets.map { m -> m.toMap() }, "createdAt" to System.currentTimeMillis()) }).await()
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
            val reg = listDoc(listId).addSnapshotListener { s, _ -> if (s != null) trySend(metaFrom(s.data)) }
            awaitClose { reg.remove() }
        }
        val itemsFlow = callbackFlow {
            val reg = items(listId).addSnapshotListener(MetadataChanges.INCLUDE) { s, _ ->
                if (s != null) trySend(Triple(s.documents.map { itemFrom(it.id, it.data ?: emptyMap()) }, s.metadata.hasPendingWrites(), s.metadata.isFromCache))
            }
            awaitClose { reg.remove() }
        }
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

    fun delete(listId: String, id: String) {
        items(listId).document(id).delete()
    }

    fun saveMarkets(listId: String, markets: List<Market>) {
        listDoc(listId).set(mapOf("markets" to markets.map { it.toMap() }), SetOptions.merge())
    }
}

package com.zerotoone.bottlemap.data.owner

import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** TODO(Backend contract): device-only presentation metadata, never sent as API fields.
 * Stored in noBackupFilesDir, partitioned by account, bar and server menu-item ID.
 */
internal class LocalMenuCategoryStore(root: File) {
    private companion object { val lock = Any() }
    private val file = AtomicFile(File(root, "owner-menu-categories-v1.json"))

    private fun prefix(subject: String, barId: String): String =
        MessageDigest.getInstance("SHA-256").digest("$subject\u0000$barId".toByteArray())
            .joinToString("") { "%02x".format(it) } + ":"

    private fun read(): JSONObject = runCatching {
        file.openRead().bufferedReader().use { JSONObject(it.readText()) }
    }.getOrElse { JSONObject() }

    private fun write(value: JSONObject) {
        val stream = file.startWrite()
        try {
            stream.write(value.toString().toByteArray())
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    fun save(subject: String, barId: String, itemId: String, product: MockCatalogProduct) = synchronized(lock) {
        val data = read()
        val value = JSONObject().put("category", product.category)
            .put("alcoholKind", product.otherAlcoholKind?.trim().orEmpty())
        data.put(prefix(subject, barId) + itemId, value)
        write(data)
    }

    fun retain(subject: String, barId: String, itemIds: Set<String>) = synchronized(lock) {
        val data = read()
        val prefix = prefix(subject, barId)
        val removed = data.keys().asSequence().filter {
            it.startsWith(prefix) && it.removePrefix(prefix) !in itemIds
        }.toList()
        if (removed.isEmpty()) return@synchronized
        removed.forEach(data::remove)
        write(data)
    }

    fun apply(subject: String, snapshot: MockOwnerSnapshot): MockOwnerSnapshot = synchronized(lock) {
        val data = read()
        snapshot.copy(products = snapshot.products.map { product ->
            if (product.catalogMatched || product.category == "whisky") return@map product
            val row = snapshot.menuItems.singleOrNull { it.productId == product.productId }
                ?: return@map product
            val value = data.optJSONObject(prefix(subject, row.barId) + row.barMenuItemId)
                ?: return@map product
            val category = value.optString("category").takeIf { it.isNotBlank() }
                ?: return@map product
            product.copy(category = category,
                otherAlcoholKind = value.optString("alcoholKind").takeIf(String::isNotBlank))
        })
    }
}

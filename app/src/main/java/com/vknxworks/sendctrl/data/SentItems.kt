package com.vknxworks.sendctrl.data

import com.vknxworks.sendctrl.net.FileState
import com.vknxworks.sendctrl.net.Item
import com.vknxworks.sendctrl.net.Transfer
import com.vknxworks.sendctrl.net.TransferState
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Which picked things went out whole, to every device they were sent to at once. In the app they stay selected, to
 * send them to another device; after Android closed the app they don't come back.
 */
class SentItems {
    private class Batch(val open: MutableSet<String>, val items: List<Item>)

    private val batches = ArrayList<Batch>()
    private val sent: MutableSet<Item> = Collections.newSetFromMap(IdentityHashMap())

    @Synchronized fun sending(transfers: List<String>, items: List<Item>) {
        if (transfers.isNotEmpty()) batches += Batch(transfers.toMutableSet(), items)
    }

    fun update(t: Transfer) {
        // The other device can take only some of the files.
        if (t.state.ended) ended(t.id, t.state == TransferState.FINISHED && t.files.none { it.state == FileState.FAILED || it.state == FileState.SKIPPED })
    }

    @Synchronized fun ended(transfer: String, whole: Boolean) {
        val b = batches.firstOrNull { transfer in it.open } ?: return
        b.open -= transfer
        if (!whole) batches -= b
        else if (b.open.isEmpty()) {
            batches -= b
            sent += b.items
        }
    }

    @Synchronized operator fun contains(item: Item): Boolean = item in sent
}

package com.vknxworks.sendctrl.data

import android.content.Context
import android.net.Uri
import android.os.Bundle
import com.vknxworks.sendctrl.net.Item

/**
 * What was picked to send, for when Android ends SendCtrl in the background (behind its own file page, say). Only the
 * places and names of files are kept, by Android and only as long as SendCtrl's window: the permission to read them
 * lasts as long. A text isn't kept, it may be a password from the clipboard. What didn't come along is named.
 */
object KeptPicks {
    /** More doesn't fit in what Android keeps. */
    private const val MAX_CHARS = 200_000

    class Packed(val places: List<String>, val names: List<String>, val left: List<String>)

    /** [label] names a text. */
    fun pack(items: List<Item>, label: String, max: Int = MAX_CHARS): Packed {
        val places = ArrayList<String>()
        val names = ArrayList<String>()
        val left = ArrayList<String>()
        var room = max
        for (i in items) {
            val uri = i.uri
            val need = (uri?.length ?: 0) + i.name.length
            if (uri == null || need > room) {
                left += if (i.isText) label else i.name
            } else {
                places += uri
                names += i.name
                room -= need
            }
        }
        return Packed(places, names, left)
    }

    fun save(items: List<Item>, label: String): Bundle = pack(items, label).let { p ->
        Bundle().apply {
            putStringArrayList("places", ArrayList(p.places))
            putStringArrayList("names", ArrayList(p.names))
            putStringArrayList("left", ArrayList(p.left.take(MAX_LEFT)))
            putInt("leftAll", p.left.size)
        }
    }

    /** The files that can still be read, and the names of the rest with how many there are. Off the main thread. */
    fun read(context: Context, b: Bundle): Triple<List<Item>, List<String>, Int> {
        val names = b.getStringArrayList("names").orEmpty()
        val lost = ArrayList<String>()
        val items = b.getStringArrayList("places").orEmpty().mapIndexedNotNull { k, place ->
            val name = names.getOrNull(k)
            val item = runCatching { Picks.item(context, Uri.parse(place), name) }.getOrNull()
            if (item == null) lost += name ?: place
            item
        }
        val all = lost + b.getStringArrayList("left").orEmpty()
        return Triple(items, all.take(MAX_LEFT), lost.size + b.getInt("leftAll"))
    }

    /** As many names as a message shows. */
    const val MAX_LEFT = 10
}

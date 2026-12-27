package com.vknxworks.sendctrl.data

import com.vknxworks.sendctrl.net.Item
import org.junit.Assert.assertEquals
import org.junit.Test

class KeptPicksTest {
    private fun file(name: String, uri: String = "content://made-up/$name") = Item(name, 1, "text/plain", uri = uri)

    @Test fun filesAreKeptInTheirOrder() {
        val p = KeptPicks.pack(listOf(file("a.txt"), file("Folder/b.txt")), "Text")
        assertEquals(listOf("a.txt", "Folder/b.txt"), p.names)
        assertEquals(listOf("content://made-up/a.txt", "content://made-up/Folder/b.txt"), p.places)
        assertEquals(emptyList<String>(), p.left)
    }

    @Test fun aTextIsNamedNotKept() {
        val p = KeptPicks.pack(listOf(Item.text("a secret"), file("a.txt")), "Text")
        assertEquals(listOf("a.txt"), p.names)
        assertEquals(listOf("Text"), p.left)
    }

    @Test fun whatDoesNotFitIsNamed() {
        val p = KeptPicks.pack(listOf(file("a", "12345"), file("long", "1234567890"), file("b", "123")), "Text", max = 10)
        assertEquals(listOf("a", "b"), p.names)
        assertEquals(listOf("long"), p.left)
    }
}

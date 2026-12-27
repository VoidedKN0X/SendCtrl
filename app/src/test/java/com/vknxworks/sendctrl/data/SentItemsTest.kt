package com.vknxworks.sendctrl.data

import com.vknxworks.sendctrl.net.Item
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SentItemsTest {
    private val a = Item("a.txt", 1, "text/plain", uri = "content://made-up/a")
    private val sent = SentItems()

    @Test fun sentWhole() {
        sent.sending(listOf("1"), listOf(a))
        assertFalse(a in sent)
        sent.ended("1", whole = true)
        assertTrue(a in sent)
    }

    @Test fun onlyWhenEveryDeviceHasIt() {
        sent.sending(listOf("1", "2"), listOf(a))
        sent.ended("1", whole = true)
        assertFalse(a in sent)
        sent.ended("2", whole = true)
        assertTrue(a in sent)
    }

    @Test fun notWhenOneDeviceMissesSomething() {
        sent.sending(listOf("1", "2"), listOf(a))
        sent.ended("1", whole = false)
        sent.ended("2", whole = true)
        assertFalse(a in sent)
    }

    @Test fun pickedAgainIsNew() {
        sent.sending(listOf("1"), listOf(a))
        sent.ended("1", whole = true)
        assertFalse(Item("a.txt", 1, "text/plain", uri = "content://made-up/a") in sent)
    }
}

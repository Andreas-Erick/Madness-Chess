package com.andreaserick.multiversechess.ui

import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.ClipboardOwner
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CopyTest {
    /** Another program has it open for the first [busy] tries, as Windows' clipboard then tells. */
    private class BusyClipboard(private var busy: Int) : Clipboard("test") {
        override fun setContents(contents: Transferable?, owner: ClipboardOwner?) {
            if (busy-- > 0) throw IllegalStateException("cannot open system clipboard")
            super.setContents(contents, owner)
        }
    }

    @Test
    fun `a link is copied once another program lets go of the clipboard`() {
        val clipboard = BusyClipboard(busy = 2)
        assertTrue(clipboard.copy("link"))
        assertEquals("link", clipboard.getData(DataFlavor.stringFlavor))
    }

    @Test
    fun `a clipboard that stays busy is no copy and no crash`() = assertFalse(BusyClipboard(busy = 1_000).copy("link"))
}

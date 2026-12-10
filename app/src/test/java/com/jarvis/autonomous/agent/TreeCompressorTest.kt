package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TreeCompressorTest {

    private fun node(id: Int, text: String, clickable: Boolean = true) =
        TreeCompressor.TreeNode(id, text, "", "Button", clickable, false, false, 100, 200)

    @Test fun `compress numbers densely in screen order`() {
        val tree = TreeCompressor.compress(listOf(node(7, "Search"), node(9, "Settings")))
        assertEquals(2, tree.lines.size)
        assertEquals("[1] Button \"Search\" (100,200)", tree.lines[0].line)
        assertEquals("[2] Button \"Settings\" (100,200)", tree.lines[1].line)
    }

    @Test fun `bare containers without text or action are dropped`() {
        val tree = TreeCompressor.compress(
            listOf(
                TreeCompressor.TreeNode(1, "", "", "ViewGroup", false, false, false, 0, 0),
                node(2, "OK")
            )
        )
        assertEquals(1, tree.lines.size)
        assertEquals(1, tree.lines[0].number)
    }

    @Test fun `scrollable node emits more-above and more-below`() {
        val tree = TreeCompressor.compress(
            listOf(TreeCompressor.TreeNode(1, "List", "", "RecyclerView", false, false, true, 0, 0))
        )
        assertTrue(tree.moreAbove)
        assertTrue(tree.moreBelow)
    }

    @Test fun `context text carries more markers`() {
        val tree = TreeCompressor.compress(listOf(node(1, "A")), scrollUp = true)
        val text = TreeCompressor.toContextText(tree)
        assertTrue(text.startsWith("more-above"))
        assertTrue(text.contains("[1] Button \"A\""))
    }

    @Test fun `cap is 120 elements`() {
        val nodes = (1..200).map { node(it, "Item $it") }
        val tree = TreeCompressor.compress(nodes)
        assertEquals(120, tree.lines.size)
    }
}

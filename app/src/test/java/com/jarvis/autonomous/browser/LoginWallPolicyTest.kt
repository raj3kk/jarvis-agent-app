package com.jarvis.autonomous.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Samajhdar P2: deterministic login-wall detection + park ask. */
class LoginWallPolicyTest {

    private fun inventory(fields: List<InventoryField>) = PageInventory(
        url = "https://flow99.in/login",
        title = "Login",
        forms = listOf(
            InventoryForm(0, "/login", fields, "Login", "post")
        )
    )

    private fun field(
        label: String,
        type: String,
        hidden: Boolean = false
    ) = InventoryField(
        label = label, name = label.lowercase(), type = type,
        placeholder = "", id = label.lowercase(), hidden = hidden
    )

    @Test
    fun passwordFieldIsWallAnywhere() {
        val inv = inventory(
            listOf(field("Email", "email"), field("Password", "password"))
        )
        assertTrue(LoginWallPolicy.isLoginWall(inv, "https://flow99.in/dashboard"))
    }

    @Test
    fun loginPathPlusUsernameIsWall() {
        val inv = inventory(listOf(field("Email", "email")))
        assertTrue(LoginWallPolicy.isLoginWall(inv, "https://flow99.in/login"))
    }

    @Test
    fun usernameFormOffLoginPathIsNotWall() {
        val inv = inventory(listOf(field("Email", "email")))
        assertFalse(LoginWallPolicy.isLoginWall(inv, "https://flow99.in/newsletter"))
    }

    @Test
    fun hiddenPasswordFieldIgnored() {
        val inv = inventory(
            listOf(field("Password", "password", hidden = true))
        )
        assertFalse(LoginWallPolicy.isLoginWall(inv, "https://flow99.in/home"))
    }

    @Test
    fun parkAskNamesHostAndBothRoutes() {
        val noCreds = LoginWallPolicy.parkAskLine("flow99.in", autoLoginOff = false)
        assertTrue(noCreds.contains("flow99.in"))
        assertTrue(noCreds.contains("Browser tab"))
        assertTrue(noCreds.contains("vault"))
        val off = LoginWallPolicy.parkAskLine("flow99.in", autoLoginOff = true)
        assertTrue(off.contains("auto-login band"))
    }
}

package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.89.0-PRO (vc154) — C16 Spaces (gallery pehle,
 * describe-to-space, live update), C17 connector generator
 * (OpenAPI/MCP, allowlist, sandbox test, approve, unreviewed
 * write band), C18 sandboxed transform (approve, personal
 * data kabhi nahi, escape op reject, size cap). Pure JVM.
 */
class SpacesConnectors1890Test {

    private val now = 1_765_238_400_000L

    private val spec = """
        {"openapi":"3.0.0","info":{"title":"Shop API"},
         "servers":[{"url":"https://api.example.com/v1"}],
         "paths":{
           "/orders":{"get":{"operationId":"list_orders",
             "parameters":[{"name":"page","in":"query"}]},
                      "post":{"operationId":"create_order"}},
           "/orders/{id}":{"delete":{"operationId":"delete_order"}}
         },
         "components":{"securitySchemes":{"k":{"type":"apiKey",
           "in":"header","name":"X-Api-Key"}}}}
    """.trimIndent()

    @Test
    fun templateGalleryPehleAurSpaceBantaHai() {
        assertTrue(SpacesConnectors.TEMPLATES.size >= 6)
        assertEquals("order-tracker", SpacesConnectors.TEMPLATES[0].id)
        val sp = SpacesConnectors.spaceFromTemplate("order-tracker", "", now)
        assertNotNull(sp)
        assertTrue(sp!!.pinned)
        assertTrue(sp.fields.contains("status"))
        assertNull(SpacesConnectors.spaceFromTemplate("nope", "", now))
    }

    @Test
    fun describeToSpaceOrderTracker() {
        val sp = SpacesConnectors.describeToSpace(
            "mere order ka tracker space banao", now
        )
        assertNotNull(sp)
        assertEquals("order-tracker", sp!!.templateId)
        assertTrue(sp.title.isNotBlank())
        val custom = SpacesConnectors.describeToSpace("mera kuch khaas", now)
        assertEquals("custom", custom!!.templateId)
        assertNull(SpacesConnectors.describeToSpace("  ", now))
    }

    @Test
    fun liveUpdateSirfBadlavAurOtpMask() {
        val sp = SpacesConnectors.spaceFromTemplate("order-tracker", "Mera Order", now)!!
        val r1 = SpacesConnectors.applyLiveUpdate(
            sp, mapOf("status" to "Out for delivery", "eta" to "aaj 5 baje"), now + 1000
        )
        assertEquals(listOf("status", "eta"), r1.changedFields)
        assertTrue(r1.summary.contains("Out for delivery"))
        val r2 = SpacesConnectors.applyLiveUpdate(
            r1.space, mapOf("status" to "Out for delivery"), now + 2000
        )
        assertTrue(r2.changedFields.isEmpty())
        assertEquals("", r2.summary)
        val r3 = SpacesConnectors.applyLiveUpdate(
            r1.space, mapOf("status" to "OTP 482913 se lo"), now + 3000
        )
        assertFalse(r3.space.values["status"]!!.contains("482913"))
        // Space ke bahar ka field ignore hota hai.
        val r4 = SpacesConnectors.applyLiveUpdate(
            r1.space, mapOf("hacker" to "x"), now + 4000
        )
        assertTrue(r4.changedFields.isEmpty())
        assertTrue(SpacesConnectors.isStale(r1.space, now + 61 * 60_000L))
        assertFalse(SpacesConnectors.isStale(r1.space, now + 10 * 60_000L))
    }

    @Test
    fun openApiSeConnectorAllowlistLazmi() {
        val cn = SpacesConnectors.connectorFromOpenApi(
            spec, listOf("example.com"), now
        )
        assertNotNull(cn)
        assertEquals("api.example.com", cn!!.domain)
        assertEquals(3, cn.tools.size)
        assertEquals(
            SpacesConnectors.ToolKind.READ,
            cn.tools.first { it.name == "list_orders" }.kind
        )
        assertEquals(
            SpacesConnectors.ToolKind.WRITE,
            cn.tools.first { it.name == "create_order" }.kind
        )
        assertEquals("X-Api-Key", cn.authHeaderName)
        assertEquals(SpacesConnectors.ConnectorState.DRAFT, cn.state)
        // Allowlist me nahi to connector hi nahi banta.
        assertNull(
            SpacesConnectors.connectorFromOpenApi(spec, listOf("other.com"), now)
        )
        assertNull(SpacesConnectors.connectorFromOpenApi("not json", listOf("example.com"), now))
        // Wildcard allowlist kabhi nahi.
        assertFalse(SpacesConnectors.domainAllowed("api.example.com", listOf("*.example.com")))
        assertTrue(SpacesConnectors.domainAllowed("api.example.com", listOf("example.com")))
        assertFalse(SpacesConnectors.domainAllowed("evilexample.com", listOf("example.com")))
    }

    @Test
    fun mcpUrlHttpsAurAllowlist() {
        val cn = SpacesConnectors.connectorFromMcpUrl(
            "https://mcp.example.com/mcp", listOf("example.com"), now
        )
        assertNotNull(cn)
        assertEquals("mcp", cn!!.source)
        assertNull(SpacesConnectors.connectorFromMcpUrl(
            "http://mcp.example.com/mcp", listOf("example.com"), now))
        assertNull(SpacesConnectors.connectorFromMcpUrl(
            "https://mcp.other.com/mcp", listOf("example.com"), now))
    }

    @Test
    fun unreviewedWriteKabhiNahi() {
        var cn = SpacesConnectors.connectorFromOpenApi(
            spec, listOf("example.com"), now
        )!!
        // DRAFT: read bhi band, write bhi band.
        assertEquals(
            SpacesConnectors.InvokeDecision.BLOCKED_UNREVIEWED,
            SpacesConnectors.invokeDecision(cn, "create_order", true)
        )
        assertEquals(
            SpacesConnectors.InvokeDecision.BLOCKED_UNREVIEWED,
            SpacesConnectors.invokeDecision(cn, "list_orders", true)
        )
        // Bina test approve nahi hota.
        cn = SpacesConnectors.approveConnector(cn, true)
        assertEquals(SpacesConnectors.ConnectorState.DRAFT, cn.state)
        val test = SpacesConnectors.sandboxTestConnector(cn, listOf("example.com"))
        assertTrue(test.ok)
        assertTrue(test.lines.any { it.contains("network call nahi") })
        cn = SpacesConnectors.markTested(cn, test)
        assertEquals(SpacesConnectors.ConnectorState.TESTED, cn.state)
        // TESTED par bhi write band hai.
        assertEquals(
            SpacesConnectors.InvokeDecision.BLOCKED_UNREVIEWED,
            SpacesConnectors.invokeDecision(cn, "create_order", true)
        )
        cn = SpacesConnectors.approveConnector(cn, true)
        assertEquals(SpacesConnectors.ConnectorState.APPROVED, cn.state)
        assertEquals(
            SpacesConnectors.InvokeDecision.ALLOWED_READ,
            SpacesConnectors.invokeDecision(cn, "list_orders", false)
        )
        // Approved ke baad bhi write par usi waqt approval.
        assertEquals(
            SpacesConnectors.InvokeDecision.BLOCKED_WRITE_NO_APPROVAL,
            SpacesConnectors.invokeDecision(cn, "create_order", false)
        )
        assertEquals(
            SpacesConnectors.InvokeDecision.ALLOWED_WRITE_APPROVED,
            SpacesConnectors.invokeDecision(cn, "create_order", true)
        )
        assertEquals(
            SpacesConnectors.InvokeDecision.BLOCKED_NO_TOOL,
            SpacesConnectors.invokeDecision(cn, "nope", true)
        )
    }

    @Test
    fun sandboxTestAllowlistFail() {
        val cn = SpacesConnectors.connectorFromOpenApi(
            spec, listOf("example.com"), now
        )!!
        val res = SpacesConnectors.sandboxTestConnector(cn, listOf("other.com"))
        assertFalse(res.ok)
        assertEquals(
            SpacesConnectors.ConnectorState.DRAFT,
            SpacesConnectors.markTested(cn, res).state
        )
    }

    @Test
    fun transformGateApprovePersonalEscapeSize() {
        fun req(
            ops: List<SpacesConnectors.TransformOp>,
            input: String,
            approved: Boolean = true
        ) = SpacesConnectors.TransformRequest(ops, input, approved)
        val sort = listOf(SpacesConnectors.TransformOp("lines_sort"))
        assertEquals(
            SpacesConnectors.TransformGate.BLOCKED_NO_APPROVAL,
            SpacesConnectors.transformGate(req(sort, "b\na", false))
        )
        assertEquals(
            SpacesConnectors.TransformGate.BLOCKED_PERSONAL_DATA,
            SpacesConnectors.transformGate(req(sort, "mera number 9876543210 hai"))
        )
        assertEquals(
            SpacesConnectors.TransformGate.BLOCKED_PERSONAL_DATA,
            SpacesConnectors.transformGate(req(sort, "email a@b.com par bhejo"))
        )
        assertEquals(
            SpacesConnectors.TransformGate.BLOCKED_PERSONAL_DATA,
            SpacesConnectors.transformGate(req(sort, "Aadhaar 1234 5678 9012"))
        )
        assertEquals(
            SpacesConnectors.TransformGate.BLOCKED_BAD_OP,
            SpacesConnectors.transformGate(
                req(listOf(SpacesConnectors.TransformOp("eval")), "x")
            )
        )
        assertEquals(
            SpacesConnectors.TransformGate.BLOCKED_BAD_OP,
            SpacesConnectors.transformGate(
                req(
                    listOf(SpacesConnectors.TransformOp("replace", "a", "fetch('x')")),
                    "aaa"
                )
            )
        )
        assertEquals(
            SpacesConnectors.TransformGate.BLOCKED_TOO_BIG,
            SpacesConnectors.transformGate(req(sort, "x".repeat(20_001)))
        )
        assertEquals(
            SpacesConnectors.TransformGate.BLOCKED_EMPTY,
            SpacesConnectors.transformGate(req(sort, ""))
        )
        assertEquals(
            SpacesConnectors.TransformGate.READY,
            SpacesConnectors.transformGate(req(sort, "b\na"))
        )
    }

    @Test
    fun transformLocalOps() {
        fun run(op: SpacesConnectors.TransformOp, input: String) =
            SpacesConnectors.runTransformLocal(
                SpacesConnectors.TransformRequest(listOf(op), input, true)
            )
        assertEquals("a\nb", run(SpacesConnectors.TransformOp("lines_sort"), "b\na"))
        assertEquals("60", run(SpacesConnectors.TransformOp("sum_numbers"), "10 20 30"))
        assertEquals("3", run(SpacesConnectors.TransformOp("word_count"), "ek do teen"))
        assertEquals(
            "hello dost",
            run(SpacesConnectors.TransformOp("replace", "bhai", "dost"), "hello bhai")
        )
        assertEquals(
            "Namaste: ram",
            run(SpacesConnectors.TransformOp("template", "Namaste: {input}"), "ram")
        )
        assertNull(run(SpacesConnectors.TransformOp("eval"), "x"))
        assertNull(
            SpacesConnectors.runTransformLocal(
                SpacesConnectors.TransformRequest(
                    listOf(SpacesConnectors.TransformOp("upper")),
                    "call 9876543210", true
                )
            )
        )
    }

    @Test
    fun personalDataDetection() {
        assertTrue(SpacesConnectors.containsPersonalData("9876543210"))
        assertTrue(SpacesConnectors.containsPersonalData("a@b.co.in"))
        assertTrue(SpacesConnectors.containsPersonalData("ABCDE1234F"))
        assertFalse(SpacesConnectors.containsPersonalData("order status shipped hai"))
        assertFalse(SpacesConnectors.containsPersonalData("kul 1500 rupaye"))
    }
}

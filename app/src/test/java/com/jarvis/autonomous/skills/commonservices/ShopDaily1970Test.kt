package com.jarvis.autonomous.skills.commonservices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Common slice3 (1.97.0): shopping + daily-money policy. */
class ShopDaily1970Test {

    @Test fun classifyShoppingWithBudgetAndPlatform() {
        val c = CommonServicePolicy.classify(
            "amazon par phone kharidna hai 15000 ke andar"
        )
        assertEquals("shopping-compare", c.patternId)
        assertEquals("phone", c.entities.shop?.product)
        assertEquals(15000.0, c.entities.shop?.budgetRupees ?: 0.0, 0.001)
        assertEquals("Amazon", c.entities.shop?.platform)
        assertNull(c.missingQuestion)
    }

    @Test fun classifyShoppingMissingProductAsks() {
        val c = CommonServicePolicy.classify("kuch kharidna hai")
        assertEquals("shopping-compare", c.patternId)
        assertNotNull(c.missingQuestion)
    }

    @Test fun shoppingNeverStealsBookingOrRecharge() {
        assertEquals("train-booking", CommonServicePolicy.classify(
            "Patna se Delhi train ticket book karo 20/12/2026").patternId)
        assertEquals("bill-recharge", CommonServicePolicy.classify(
            "mobile recharge karna hai").patternId)
        assertEquals("hotel-booking", CommonServicePolicy.classify(
            "Patna me hotel book karo 20/12/2026").patternId)
    }

    @Test fun landedPriceAndGateHonesty() {
        val lines = ShopDaily1970.prepareCardLines(
            ShopDaily1970.ShopEntities(product = "phone", budgetRupees = 15000.0)
        ).joinToString("\n")
        assertTrue(lines.contains("delivery charge"))
        assertTrue(lines.contains("COD fee"))
        assertTrue(lines.contains("payment gate"))
        assertTrue(lines.contains("PIN"))
        assertTrue(lines.contains("fraud"))
        // No invented price anywhere in the card.
        assertFalse(lines.contains("₹15,000 me milega"))
    }

    @Test fun searchQueryEntityBuiltNoIds() {
        val q = ShopDaily1970.searchQuery(
            ShopDaily1970.ShopEntities(product = "phone", budgetRupees = 15000.0)
        )
        assertNotNull(q)
        assertTrue(q!!.contains("phone"))
        assertTrue(q.contains("under 15000"))
    }

    @Test fun orderIdCapture() {
        val c = CommonServicePolicy.classify(
            "order ho gaya hai, order id 403-1234567-8901234"
        )
        assertEquals("shopping-compare", c.patternId)
        assertNotNull(c.entities.shop?.orderId)
        assertNull(ShopDaily1970.extractOrderId("phone kharidna hai"))
    }

    @Test fun classifyUpiPayNeedsVpaAndAmount() {
        val ok = CommonServicePolicy.classify(
            "upi se 500 rupaye bhejo dost@okhdfc par"
        )
        assertEquals("daily-money", ok.patternId)
        assertEquals("dost@okhdfc", ok.entities.money?.vpa)
        assertEquals(500.0, ok.entities.money?.amountRupees ?: 0.0, 0.001)
        assertNull(ok.missingQuestion)

        val noVpa = CommonServicePolicy.classify("upi se 500 rupaye bhejo")
        assertEquals("daily-money", noVpa.patternId)
        assertNotNull(noVpa.missingQuestion)
        assertTrue(noVpa.missingQuestion!!.contains("guess nahi"))
    }

    @Test fun emailIsNotVpa() {
        assertNull(ShopDaily1970.extractVpa("mera email dost@gmail.com hai"))
        assertEquals("dost@okaxis", ShopDaily1970.extractVpa("dost@okaxis par bhejo"))
    }

    @Test fun classifySpendingPeriod() {
        val c = CommonServicePolicy.classify("is mahine kharcha kitna hua")
        assertEquals("daily-money", c.patternId)
        assertEquals(ShopDaily1970.MoneyKind.SPENDING, c.entities.money?.kind)
        assertEquals("month", c.entities.money?.period)
        assertEquals("week", ShopDaily1970.spendingPeriod("is hafte kharcha kitna"))
        assertEquals("today", ShopDaily1970.spendingPeriod("aaj kharcha kitna"))
    }

    @Test fun fraudAndGateLinesPresent() {
        assertTrue(ShopDaily1970.upiFraudLine().contains("PAANE"))
        assertTrue(ShopDaily1970.upiGateLine().contains("PIN"))
        assertTrue(ShopDaily1970.rechargeHonestyLine().contains("validity"))
        assertTrue(ShopDaily1970.billGateLine().contains("andaze se"))
    }

    @Test fun patternsRegisteredPrepareOnly() {
        val shop = ServicePatternRegistry.byId("shopping-compare")
        val money = ServicePatternRegistry.byId("daily-money")
        assertNotNull(shop); assertNotNull(money)
        assertTrue(shop!!.prepareOnly); assertTrue(money!!.prepareOnly)
        assertEquals("cat-shopping-compare", shop.skillId)
        assertEquals("cat-daily-money", money.skillId)
    }
}

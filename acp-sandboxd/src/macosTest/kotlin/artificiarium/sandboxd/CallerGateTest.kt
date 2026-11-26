package artificiarium.sandboxd

import kotlin.test.Test
import kotlin.test.assertEquals

class CallerGateTest {
    @Test
    fun aMemberOfTheGroupIsAllowed() {
        val gate = CallerGate("agents", groupLookup = { 700u }, membership = { _, _ -> true })
        assertEquals(CallerDecision.Allowed, gate.check(501u))
    }

    @Test
    fun aCallerWhoIsNotAMemberIsDenied() {
        val gate = CallerGate("agents", groupLookup = { 700u }, membership = { _, _ -> false })
        assertEquals(CallerDecision.NotMember, gate.check(501u))
    }

    @Test
    fun aGroupThatDoesNotExistDeniesTheCaller() {
        val gate = CallerGate("agents", groupLookup = { null }, membership = { _, _ -> true })
        assertEquals(CallerDecision.GroupMissing, gate.check(501u))
    }

    @Test
    fun aMembershipCheckThatFailsDeniesTheCaller() {
        val gate = CallerGate("agents", groupLookup = { 700u }, membership = { _, _ -> null })
        assertEquals(CallerDecision.CheckFailed, gate.check(501u))
    }

    @Test
    fun aGroupCreatedWhileTheDaemonRunsTakesEffectOnTheNextCheck() {
        var group: UInt? = null
        val gate = CallerGate("agents", groupLookup = { group }, membership = { _, _ -> true })
        gate.check(501u)
        group = 700u
        assertEquals(CallerDecision.Allowed, gate.check(501u))
    }
}

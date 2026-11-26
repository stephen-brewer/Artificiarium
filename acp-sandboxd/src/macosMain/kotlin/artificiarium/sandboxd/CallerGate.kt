package artificiarium.sandboxd

enum class CallerDecision { Allowed, NotMember, GroupMissing, CheckFailed }

class CallerGate(
    private val groupName: String,
    private val groupLookup: (String) -> UInt?,
    private val membership: (uid: UInt, gid: UInt) -> Boolean?,
) {
    fun check(uid: UInt): CallerDecision {
        val gid = groupLookup(groupName) ?: return CallerDecision.GroupMissing
        return when (membership(uid, gid)) {
            true -> CallerDecision.Allowed
            false -> CallerDecision.NotMember
            null -> CallerDecision.CheckFailed
        }
    }
}

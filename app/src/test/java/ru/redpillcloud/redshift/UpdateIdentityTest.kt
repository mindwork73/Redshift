package ru.redpillcloud.redshift

import org.junit.Assert.*
import org.junit.Test
import ru.redpillcloud.redshift.service.UpdateIdentity

class UpdateIdentityTest {
    @Test fun onlyNewerMatchingInstallIsAccepted() {
        val a = UpdateIdentity.Identity("com.example",42,setOf("cert"))
        val b = a.copy(version=43)
        assertTrue(UpdateIdentity.matches(a,b))
        for (bad in listOf(a,b.copy(version=41),b.copy(signers=setOf("other")),b.copy(name="other"),b.copy(signers=emptySet()))) {
            assertFalse(UpdateIdentity.matches(a,bad))
        }
        assertFalse(UpdateIdentity.matches(a.copy(signers=emptySet()),b.copy(signers=emptySet())))
    }
}

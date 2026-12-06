package com.mikasa.ai.integrations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntegrationCatalogTest {
    @Test fun idsAreUnique() {
        val ids = IntegrationCatalog.definitions.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun endpointPolicyAllowsHttpsAndLocalHomeAssistantOnly() {
        assertTrue(IntegrationManager.isSafeEndpoint("https://example.com/api"))
        assertTrue(IntegrationManager.isSafeEndpoint("http://127.0.0.1:8123"))
        assertFalse(IntegrationManager.isSafeEndpoint("http://example.com"))
        assertFalse(IntegrationManager.isSafeEndpoint("javascript:alert(1)"))
    }

    @Test fun futureProvidersAreClearlyMarked() {
        assertTrue(IntegrationCatalog.definitions.any { it.id == "github" && it.status == IntegrationDefinition.Status.SETUP })
        assertTrue(IntegrationCatalog.definitions.any { it.id == "bkash" && it.status == IntegrationDefinition.Status.PLANNED })
    }
}

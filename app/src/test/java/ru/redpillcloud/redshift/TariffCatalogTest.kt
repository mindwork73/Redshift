package ru.redpillcloud.redshift

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import ru.redpillcloud.redshift.service.TariffCatalog

@RunWith(RobolectricTestRunner::class)
class TariffCatalogTest {
    @Test fun selectsOnlyValidMonthlyPricesInPlanOrder() {
        val data = """{"tariffs":[{"key":"pro_1m","price":249},{"key":"trial_3d","price":0},{"key":"starter_1m","price":149},{"key":"family_1m","price":-1}]}"""
        assertEquals(listOf(TariffCatalog.Offer("starter_1m",149), TariffCatalog.Offer("pro_1m",249)), TariffCatalog.parse(data))
    }
}

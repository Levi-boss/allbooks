package app.allbooks

import androidx.compose.ui.graphics.Color
import app.allbooks.net.NetSettings
import org.junit.Assert.assertEquals
import org.junit.Test

/** Пункт 1 дизайну: перемикач «Кольори: Фірмові / Material You». */
class DesignColorsTest {

    @Test
    fun brandLightPrimaryIsRed() {
        assertEquals(Color(0xFFE53935), brandLightScheme().primary)
    }

    @Test
    fun brandDarkPrimaryIsLightRed() {
        assertEquals(Color(0xFFFF8A80), brandDarkScheme().primary)
    }

    @Test
    fun defaultColorsIsDynamic() {
        assertEquals("dynamic", NetSettings().colors)
    }
}

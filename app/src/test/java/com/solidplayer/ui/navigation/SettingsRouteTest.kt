package com.solidplayer.ui.navigation

import com.solidplayer.ui.settings.SettingsSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsRouteTest {

    @Test
    fun allSectionsRoundTripThroughRouteArgument() {
        SettingsSection.entries.forEach { section ->
            val route = Routes.settingsSection(section)
            assertEquals("settings/${section.name}", route)
            val arg = route.removePrefix("settings/")
            assertEquals(section, SettingsSection.fromRouteArg(arg))
        }
    }

    @Test
    fun invalidRouteArgumentsReturnNull() {
        assertNull(SettingsSection.fromRouteArg(null))
        assertNull(SettingsSection.fromRouteArg(""))
        assertNull(SettingsSection.fromRouteArg("UNKNOWN"))
        assertNull(SettingsSection.fromRouteArg("appearance"))
    }
}

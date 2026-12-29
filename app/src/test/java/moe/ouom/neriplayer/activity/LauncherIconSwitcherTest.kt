package moe.ouom.neriplayer.activity

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LauncherIconSwitcherTest {

    private val packageManager = mock(PackageManager::class.java)
    private val editor = mock(SharedPreferences.Editor::class.java)
    private val prefs = mock(SharedPreferences::class.java)
    private val context = mock(Context::class.java)

    init {
        `when`(context.applicationContext).thenReturn(context)
        `when`(context.packageManager).thenReturn(packageManager)
        `when`(context.packageName).thenReturn(PACKAGE_NAME)
        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(prefs)
        `when`(prefs.edit()).thenReturn(editor)
        `when`(editor.putString(anyString(), anyString())).thenReturn(editor)
    }

    @Test
    fun `apply enables the new alias first then disables the others without killing the app`() {
        assertTrue(LauncherIconSwitcher.apply(context, LauncherIconOption.MINT))

        val order = inOrder(packageManager)
        order.verify(packageManager).setComponentEnabledSetting(
            eq(component(LauncherIconOption.MINT)),
            eq(PackageManager.COMPONENT_ENABLED_STATE_ENABLED),
            eq(PackageManager.DONT_KILL_APP)
        )
        LauncherIconOption.entries
            .filter { it != LauncherIconOption.MINT }
            .forEach { other ->
                order.verify(packageManager).setComponentEnabledSetting(
                    eq(component(other)),
                    eq(PackageManager.COMPONENT_ENABLED_STATE_DISABLED),
                    eq(PackageManager.DONT_KILL_APP)
                )
            }
        verify(editor).putString(LauncherIconSwitcher.PREF_KEY, "mint")
        verify(editor).apply()
    }

    @Test
    fun `apply failure does not save the preference`() {
        doThrow(IllegalArgumentException("Unknown component"))
            .`when`(packageManager)
            .setComponentEnabledSetting(eq(component(LauncherIconOption.SKY)), anyInt(), anyInt())

        assertFalse(LauncherIconSwitcher.apply(context, LauncherIconOption.SKY))

        verify(prefs, never()).edit()
        verify(editor, never()).putString(anyString(), anyString())
    }

    @Test
    fun `current prefers an explicitly enabled color alias`() {
        stubStates(
            mapOf(
                LauncherIconOption.DEFAULT to PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                LauncherIconOption.CREAM to PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            ),
            defaultState = PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        )

        assertEquals(LauncherIconOption.CREAM, LauncherIconSwitcher.current(context))
    }

    @Test
    fun `current falls back to the manifest enabled default alias`() {
        stubStates(
            emptyMap(),
            defaultState = PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        )

        assertEquals(LauncherIconOption.DEFAULT, LauncherIconSwitcher.current(context))
    }

    @Test
    fun `current falls back to the saved preference when nothing is enabled`() {
        stubStates(
            emptyMap(),
            defaultState = PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        )
        `when`(prefs.getString(anyString(), any())).thenReturn("sky")

        assertEquals(LauncherIconOption.SKY, LauncherIconSwitcher.current(context))
    }

    @Test
    fun `current falls back to default when package manager fails`() {
        `when`(packageManager.getComponentEnabledSetting(any(ComponentName::class.java)))
            .thenThrow(IllegalArgumentException("Unknown component"))

        assertEquals(LauncherIconOption.DEFAULT, LauncherIconSwitcher.current(context))
    }

    @Test
    fun `options have unique aliases and preference values`() {
        assertEquals(9, LauncherIconOption.entries.size)
        assertEquals(
            LauncherIconOption.entries.size,
            LauncherIconOption.entries.map { it.aliasClassName }.distinct().size
        )
        assertEquals(
            LauncherIconOption.entries.size,
            LauncherIconOption.entries.map { it.prefValue }.distinct().size
        )
        assertEquals(1, LauncherIconOption.entries.count { it.manifestEnabled })
        assertTrue(LauncherIconOption.DEFAULT.manifestEnabled)
    }

    private fun stubStates(
        states: Map<LauncherIconOption, Int>,
        defaultState: Int
    ) {
        LauncherIconOption.entries.forEach { option ->
            `when`(packageManager.getComponentEnabledSetting(component(option)))
                .thenReturn(states[option] ?: defaultState)
        }
    }

    private fun component(option: LauncherIconOption): ComponentName =
        ComponentName(PACKAGE_NAME, option.aliasClassName)

    private companion object {
        const val PACKAGE_NAME = "moe.ouom.neriplayer"
    }
}

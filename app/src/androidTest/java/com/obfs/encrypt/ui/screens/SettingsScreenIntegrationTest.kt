package com.obfs.encrypt.ui.screens

import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.obfs.encrypt.MainActivity
import com.obfs.encrypt.R
import com.obfs.encrypt.ui.theme.ObfsEncryptTheme
import com.obfs.encrypt.viewmodel.MainViewModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SettingsScreenIntegrationTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun passwordChangesUpdateSettingsAndRemoveStaleBiometricCredentials() {
        lateinit var vm: MainViewModel
        rule.runOnIdle {
            vm = ViewModelProvider(rule.activity)[MainViewModel::class.java]
            vm.appPasswordManager.clearPassword()
            vm.biometricAuthManager.setBiometricEnabled(false)
            vm.biometricAuthManager.clearStoredPassword()
            vm.disableAppLock()
            rule.activity.setContent {
                val mode by vm.themeMode.collectAsState()
                val accent by vm.appTheme.collectAsState()
                val dynamic by vm.dynamicColor.collectAsState()
                val amoled by vm.amoledMode.collectAsState()
                ObfsEncryptTheme(mode, accent, dynamic, amoled) {
                    SettingsScreen(vm, onNavigateBack = {})
                }
            }
        }
        try {
            rule.onNode(hasText(text(R.string.security)) and hasClickAction()).performClick()
            rule.onNodeWithText(text(R.string.app_lock)).performScrollTo().performClick()
            input(R.string.new_password, "PreviewPassword1!")
            input(R.string.confirm_password, "PreviewPassword1!")
            rule.onNode(hasText(text(R.string.set_password)) and hasClickAction()).performClick()
            rule.onNodeWithText(text(R.string.password_set_desc)).performScrollTo().assertIsDisplayed()
            rule.runOnIdle {
                assertTrue(vm.appPasswordManager.verifyPassword("PreviewPassword1!"))
                assertTrue(vm.appLockEnabled.value)
                vm.biometricAuthManager.storePasswordWithBiometric("PreviewPassword1!".toCharArray())
                vm.biometricAuthManager.setBiometricEnabled(true)
            }
            rule.onNodeWithText(text(R.string.password_set_desc)).performClick()
            input(R.string.current_password, "PreviewPassword1!")
            input(R.string.new_password, "PreviewPassword2!")
            input(R.string.confirm_password, "PreviewPassword2!")
            rule.onNode(hasText(text(R.string.change_password)) and hasClickAction()).performClick()
            rule.runOnIdle {
                assertTrue(vm.appPasswordManager.verifyPassword("PreviewPassword2!"))
                assertFalse(vm.biometricAuthManager.isBiometricEnabled())
                assertNull(vm.biometricAuthManager.retrieveStoredPassword())
            }
            rule.onNodeWithText(text(R.string.remove)).performScrollTo().performClick()
            input(R.string.current_password, "PreviewPassword2!")
            rule.onNode(hasText(text(R.string.remove)) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
            rule.onNodeWithText(text(R.string.password_not_set_desc)).assertIsDisplayed()
            rule.onNodeWithText(text(R.string.set_password_first)).assertIsNotEnabled()
            rule.runOnIdle {
                assertFalse(vm.appPasswordManager.isPasswordSet())
                assertFalse(vm.appLockEnabled.value)
            }
        } finally {
            rule.runOnIdle {
                vm.appPasswordManager.clearPassword()
                vm.biometricAuthManager.setBiometricEnabled(false)
                vm.biometricAuthManager.clearStoredPassword()
                vm.disableAppLock()
            }
        }
    }

    private fun text(id: Int) = rule.activity.getString(id)
    private fun input(id: Int, value: String) {
        rule.onNode(hasText(text(id)) and hasSetTextAction()).performScrollTo().performTextInput(value)
    }
}

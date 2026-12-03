package com.bit.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.setupDataStore: DataStore<Preferences> by preferencesDataStore(name = "setup_preferences")

data class PersistedOnboardingState(
    val stepName: String = "Splash",
    val modeName: String = "BYOK",
    val modeLocked: Boolean = false,
    val wifiOnly: Boolean = true,
    val waitingForWifi: Boolean = false,
    val selectedModelId: String = "qwen3.5-0.8b-q4km",
    val activeDownloadTickets: String = ""
)

class SetupDataStore(private val context: Context) {

    companion object {
        private val SETUP_SKIPPED = booleanPreferencesKey("setup_skipped")
        private val SETUP_COMPLETED = booleanPreferencesKey("setup_completed")
        private val ONBOARDING_STEP = stringPreferencesKey("onboarding_step")
        private val ONBOARDING_MODE = stringPreferencesKey("onboarding_mode")
        private val ONBOARDING_MODE_LOCKED = booleanPreferencesKey("onboarding_mode_locked")
        private val ONBOARDING_WIFI_ONLY = booleanPreferencesKey("onboarding_wifi_only")
        private val ONBOARDING_WAITING_WIFI = booleanPreferencesKey("onboarding_waiting_wifi")
        private val ONBOARDING_SELECTED_MODEL = stringPreferencesKey("onboarding_selected_model")
        private val ONBOARDING_DOWNLOAD_TICKETS = stringPreferencesKey("onboarding_download_tickets")
    }

    val isSetupSkipped: Flow<Boolean> = context.setupDataStore.data.map { prefs ->
        prefs[SETUP_SKIPPED] ?: false
    }

    val isSetupCompleted: Flow<Boolean> = context.setupDataStore.data.map { prefs ->
        prefs[SETUP_COMPLETED] ?: false
    }

    val isSetupDone: Flow<Boolean> = context.setupDataStore.data.map { prefs ->
        (prefs[SETUP_COMPLETED] ?: false) || (prefs[SETUP_SKIPPED] ?: false)
    }

    val onboardingState: Flow<PersistedOnboardingState> = context.setupDataStore.data.map { prefs ->
        PersistedOnboardingState(
            stepName = prefs[ONBOARDING_STEP] ?: "Splash",
            modeName = prefs[ONBOARDING_MODE] ?: "BYOK",
            modeLocked = prefs[ONBOARDING_MODE_LOCKED] ?: false,
            wifiOnly = prefs[ONBOARDING_WIFI_ONLY] ?: true,
            waitingForWifi = prefs[ONBOARDING_WAITING_WIFI] ?: false,
            selectedModelId = prefs[ONBOARDING_SELECTED_MODEL] ?: "qwen3.5-0.8b-q4km",
            activeDownloadTickets = prefs[ONBOARDING_DOWNLOAD_TICKETS] ?: ""
        )
    }

    suspend fun saveOnboardingState(state: PersistedOnboardingState) {
        context.setupDataStore.edit { prefs ->
            prefs[ONBOARDING_STEP] = state.stepName
            prefs[ONBOARDING_MODE] = state.modeName
            prefs[ONBOARDING_MODE_LOCKED] = state.modeLocked
            prefs[ONBOARDING_WIFI_ONLY] = state.wifiOnly
            prefs[ONBOARDING_WAITING_WIFI] = state.waitingForWifi
            prefs[ONBOARDING_SELECTED_MODEL] = state.selectedModelId
            prefs[ONBOARDING_DOWNLOAD_TICKETS] = state.activeDownloadTickets
        }
    }

    suspend fun skipSetup() {
        context.setupDataStore.edit { it[SETUP_SKIPPED] = true }
    }

    suspend fun completeSetup() {
        context.setupDataStore.edit { prefs ->
            prefs[SETUP_COMPLETED] = true
            prefs.remove(ONBOARDING_STEP)
            prefs.remove(ONBOARDING_WAITING_WIFI)
        }
    }

    suspend fun resetForReplay() {
        context.setupDataStore.edit { prefs ->
            prefs[SETUP_COMPLETED] = false
            prefs[SETUP_SKIPPED] = false
            prefs[ONBOARDING_STEP] = "Splash"
            prefs[ONBOARDING_MODE_LOCKED] = false
            prefs[ONBOARDING_WAITING_WIFI] = false
        }
    }
}

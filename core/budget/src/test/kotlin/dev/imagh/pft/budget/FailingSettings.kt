package dev.imagh.pft.budget

import dev.imagh.pft.ledger.settings.AppSetting
import dev.imagh.pft.ledger.settings.AppSettingsRepository

/**
 * A settings store that fails every write, to prove a budget change and its pin change are one all-or-nothing
 * unit: it fails at the store boundary (what Room would do), after the budget row was really written.
 */
internal class FailingSettings(
    private val real: AppSettingsRepository,
) : AppSettingsRepository by real {
    var puts = 0
        private set

    override suspend fun put(setting: AppSetting) {
        puts++
        error("store failure")
    }
}

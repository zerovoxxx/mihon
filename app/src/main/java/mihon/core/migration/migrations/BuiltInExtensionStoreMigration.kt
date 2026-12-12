package mihon.core.migration.migrations

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext
import mihon.domain.extension.model.BuiltInExtensionStore
import mihon.domain.extension.repository.ExtensionStoreRepository
import tachiyomi.core.common.util.system.logcat

/**
 * Makes sure the built-in store is present on every startup, including the first one.
 */
@Inject
@ContributesIntoSet(AppScope::class)
class BuiltInExtensionStoreMigration(
    private val repository: ExtensionStoreRepository,
) : Migration {
    override val version: Float = Migration.ALWAYS

    override suspend fun invoke(migrationContext: MigrationContext): Boolean = withContext(Dispatchers.IO) {
        try {
            val stores = repository.getAll()
            // Matched by key rather than url, the store may have moved to another url since
            val hasBuiltIn = stores.any { BuiltInExtensionStore.isBuiltIn(it) }
            val hasTampered = stores.any {
                it.indexUrl == BuiltInExtensionStore.store.indexUrl && !BuiltInExtensionStore.isBuiltIn(it)
            }
            if (!hasBuiltIn || hasTampered) {
                repository.upsert(BuiltInExtensionStore.store)
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to add the built-in extension store" }
        }
        return@withContext true
    }
}

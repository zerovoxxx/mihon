package eu.kanade.presentation.more.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.browse.components.ExtensionIcon
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import mihon.app.di.appGraph
import mihon.domain.extension.model.BuiltInExtensionStore
import mihon.domain.extension.repository.ExtensionStoreRepository
import tachiyomi.core.common.preference.getAndSet
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Button
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

/**
 * Offers to install a few recommended extensions from the built-in store.
 */
internal class ExtensionsStep : OnboardingStep {

    // Outlives the step's composition so leaving the step doesn't cancel running installs
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var isLoading by mutableStateOf(true)
    private var isInstalling by mutableStateOf(false)
    private val selected = mutableStateMapOf<String, Boolean>()
    private val installSteps = mutableStateMapOf<String, InstallStep>()

    override val isComplete: Boolean = true

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val extensionManager = remember { context.appGraph.extensionManager }
        val storeRepository = remember { context.appGraph.extensionStoreRepository }
        val sourcePreferences = remember { context.appGraph.sourcePreferences }

        val available by extensionManager.availableExtensionsFlow.collectAsState()
        val loaded by extensionManager.loadedExtensionsFlow.collectAsState(emptyList())
        val notLoaded by extensionManager.notLoadedExtensionsFlow.collectAsState(emptyList())

        val recommended = remember(available) {
            available
                .filter {
                    it.pkgName in RECOMMENDED_PACKAGES &&
                        it.lang in ALLOWED_LANGUAGES &&
                        BuiltInExtensionStore.isBuiltIn(it.store)
                }
                .sortedBy { RECOMMENDED_PACKAGES.indexOf(it.pkgName) }
        }
        val installedPackages = remember(loaded, notLoaded) {
            (loaded + notLoaded).mapTo(HashSet()) { it.pkgName }
        }

        LaunchedEffect(Unit) {
            load(extensionManager, storeRepository)
        }

        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            Text(stringResource(MR.strings.onboarding_extensions_info))

            when {
                recommended.isEmpty() && isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(MaterialTheme.padding.medium),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
                recommended.isEmpty() -> {
                    Text(
                        text = stringResource(MR.strings.extension_api_error),
                        color = MaterialTheme.colorScheme.error,
                    )
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { scope.launch { load(extensionManager, storeRepository) } },
                    ) {
                        Text(stringResource(MR.strings.action_retry))
                    }
                }
                else -> {
                    recommended.forEach { extension ->
                        ExtensionItem(
                            extension = extension,
                            isInstalled = extension.pkgName in installedPackages,
                            installStep = installSteps[extension.pkgName],
                            isSelected = selected[extension.pkgName] ?: true,
                            onSelectedChange = { selected[extension.pkgName] = it },
                        )
                    }

                    val toInstall = recommended.filter {
                        it.pkgName !in installedPackages && (selected[it.pkgName] ?: true)
                    }
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isInstalling && toInstall.isNotEmpty(),
                        onClick = { install(extensionManager, sourcePreferences, toInstall) },
                    ) {
                        Text(stringResource(MR.strings.onboarding_extensions_action_install))
                    }
                }
            }
        }
    }

    @Composable
    private fun ExtensionItem(
        extension: Extension.Available,
        isInstalled: Boolean,
        installStep: InstallStep?,
        isSelected: Boolean,
        onSelectedChange: (Boolean) -> Unit,
    ) {
        ListItem(
            leadingContent = { ExtensionIcon(extension = extension, modifier = Modifier.size(40.dp)) },
            supportingContent = {
                if (installStep == InstallStep.Error && !isInstalled) {
                    Text(
                        text = stringResource(MR.strings.onboarding_extensions_install_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    Text(extension.versionName)
                }
            },
            trailingContent = {
                when {
                    isInstalled -> Text(stringResource(MR.strings.ext_installed))
                    installStep == InstallStep.Pending -> Text(stringResource(MR.strings.ext_pending))
                    installStep == InstallStep.Downloading -> Text(stringResource(MR.strings.ext_downloading))
                    installStep == InstallStep.Installing -> Text(stringResource(MR.strings.ext_installing))
                    else -> Checkbox(
                        checked = isSelected,
                        onCheckedChange = onSelectedChange,
                        enabled = !isInstalling,
                    )
                }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            content = { Text(extension.name) },
        )
    }

    private suspend fun load(extensionManager: ExtensionManager, storeRepository: ExtensionStoreRepository) {
        isLoading = true
        try {
            // The built-in store is written by a migration on startup, which may still be running
            withTimeoutOrNull(10.seconds) {
                storeRepository.getAllAsFlow().first { stores -> stores.any(BuiltInExtensionStore::isBuiltIn) }
            }
            extensionManager.findAvailableExtensions()
        } finally {
            isLoading = false
        }
    }

    private fun install(
        extensionManager: ExtensionManager,
        sourcePreferences: SourcePreferences,
        extensions: List<Extension.Available>,
    ) {
        if (isInstalling) return
        isInstalling = true
        scope.launch {
            try {
                extensions.forEach { extension ->
                    installSteps[extension.pkgName] = InstallStep.Pending
                    // The flow never completes by itself, so stop collecting once the install has ended
                    val result = extensionManager.installExtensionPrivately(extension)
                        .onEach { installSteps[extension.pkgName] = it }
                        .first { it.isCompleted() }
                    if (result == InstallStep.Installed) {
                        // Otherwise the installed sources are hidden on devices not set to Chinese
                        sourcePreferences.enabledLanguages.getAndSet { it + CHINESE }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                logcat(LogPriority.ERROR, e) { "Failed to install recommended extensions" }
            } finally {
                isInstalling = false
            }
        }
    }

    companion object {
        private val RECOMMENDED_PACKAGES = listOf(
            "eu.kanade.tachiyomi.extension.zh.kaobeimanhua", // 拷贝漫画
            "eu.kanade.tachiyomi.extension.zh.baozimanhua", // 包子漫画
            "eu.kanade.tachiyomi.extension.zh.manhuagui", // 漫画柜
            "eu.kanade.tachiyomi.extension.zh.zaimanhua", // 再漫画（原动漫之家）
        )

        private val ALLOWED_LANGUAGES = setOf("zh", "zh-Hans")

        private const val CHINESE = "zh"
    }
}

package mihon.domain.extension.model

/**
 * The Keiyoushi store shipped with the app. It's written to the database on startup, can't be
 * removed and its signing key is pinned here, so a refresh can't swap it for another one.
 *
 * Added from https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json, which
 * resolves through repo.json's index_v2 to the index stored here.
 */
object BuiltInExtensionStore {

    const val SIGNING_KEY = "9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2"

    val store = ExtensionStore(
        indexUrl = "https://github.com/keiyoushi/extensions/raw/repo/index.pb",
        name = "Keiyoushi",
        badgeLabel = "KEI",
        signingKey = SIGNING_KEY,
        contact = ExtensionStore.Contact(
            website = "https://keiyoushi.github.io",
            discord = "https://discord.gg/3FbCpdKbdY",
        ),
        isLegacy = false,
        extensionListUrl = null,
    )

    fun isBuiltIn(store: ExtensionStore): Boolean = store.signingKey == SIGNING_KEY
}

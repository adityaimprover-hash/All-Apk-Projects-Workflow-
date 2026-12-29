package com.adityasingh.trcompanion.data

/** Every location the app inspects. Nothing here is assumed to be accessible - it is tested. */
object GamePaths {

    const val PACKAGE = "com.skgames.trafficrider"
    const val PRIVATE_DATA = "/data/data/$PACKAGE"
    const val USER0_DATA = "/data/user/0/$PACKAGE"
    const val EXTERNAL_DATA = "/storage/emulated/0/Android/data/$PACKAGE"
    const val EXTERNAL_OBB = "/storage/emulated/0/Android/obb/$PACKAGE"

    data class Root(val path: String, val label: String, val note: String)

    val ROOTS = listOf(
        Root(
            PRIVATE_DATA,
            "Private sandbox  /data/data",
            "App-private storage. Only the game's own uid or root can read it."
        ),
        Root(
            USER0_DATA,
            "Private sandbox  /data/user/0",
            "The same folder as /data/data, reached through the per-user path."
        ),
        Root(
            EXTERNAL_DATA,
            "Android/data",
            "Shared-storage app folder. Unity's persistentDataPath points here, so Unity games often keep saves here."
        ),
        Root(
            EXTERNAL_OBB,
            "Android/obb",
            "Large downloaded game assets. Normally no save data."
        )
    )

    val ALL_PATHS = ROOTS.map { it.path }

    /** Names the spec asks us to look for. They are investigation targets, not confirmed keys. */
    val IDENTIFIERS = listOf(
        "bankCash",
        "bankGold",
        "lifetimeCash",
        "lifetimeGold",
        "SaveHelper",
        "SaveManager",
        "SaveAllGameData",
        "ObscuredPrefs",
        "ObscuredFilePrefs"
    )

    /** The four identifiers that could carry a number the editor can change. */
    val NUMERIC_KEYS = listOf("bankCash", "bankGold", "lifetimeCash", "lifetimeGold")
}

package com.hackneyed.hekza.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsStoreTest {

    @Test
    fun catalogFolderUsesSubfolderOfSelectedDefault() {
        val default = FolderRef(FolderRef.MEDIASTORE_URI, "/Download")
        assertEquals(
            FolderRef(FolderRef.MEDIASTORE_URI, "/Download/APKs"),
            SettingsStore.catalogFolder(default, "/Download/APKs"),
        )
        assertEquals(
            FolderRef(FolderRef.MEDIASTORE_URI, "/Download/Media"),
            SettingsStore.catalogFolder(default, "/Download/Media"),
        )
        assertEquals(
            FolderRef(FolderRef.MEDIASTORE_URI, "/Download/Documents"),
            SettingsStore.catalogFolder(default, "/Documents"),
        )
        // Files without a dedicated type folder stay in the default folder.
        assertEquals(default, SettingsStore.catalogFolder(default, "/Download"))
    }

    @Test
    fun catalogFolderPreservesCustomFolderUri() {
        val default = FolderRef("content://com.android.externalstorage.documents/tree/primary:Movies", "/Movies")
        assertEquals(
            default.copy(path = "/Movies/APKs"),
            SettingsStore.catalogFolder(default, "/Download/APKs"),
        )
    }
}

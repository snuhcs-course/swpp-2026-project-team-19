package com.zerotoone.bottlemap.data.owner

import android.app.Application
import com.zerotoone.bottlemap.data.OwnerApiFixture
import com.zerotoone.bottlemap.network.BottleMapApiException
import com.zerotoone.bottlemap.ui.owner.ownerV4Category
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalMenuCategoryIntegrationTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    @Before fun clearLocalMetadata() {
        app.noBackupFilesDir.listFiles()?.filter {
            it.name.startsWith("owner-menu-categories-v1.json")
        }?.forEach(File::delete)
    }

    private fun LiveOwnerScreenRepository.snapshot() = (state.value as MockOwnerLoadState.Ready).snapshot
    private suspend fun TestScope.repository(f: OwnerApiFixture): LiveOwnerScreenRepository {
        val repo = LiveOwnerScreenRepository(app, f.repository, { f.token }, backgroundScope)
        runCurrent()
        repo.state.first { it is MockOwnerLoadState.Ready }
        return repo
    }

    @Test fun directAddUsesOnlyContractFieldsAndRestoresSubtypeAfterRestartRenameAndStockChange() = runTest {
        val f = OwnerApiFixture()
        val saved = f.menu.items.single().copy(productId = null, category = null,
            kind = "other", displayName = "수제 에일")
        f.menu = f.menu.copy(items = emptyList())
        f.handlers["addOwnedMenuItem"] = {
            f.menu = f.menu.copy(items = listOf(saved)); f.menu
        }
        val repo = repository(f)
        val product = MockCatalogProduct("provisional-product", "", "수제 에일",
            category = "otherAlcohol", otherAlcoholKind = "맥주", catalogMatched = false)
        val draft = MockBarMenuItem("provisional-row", "bar", product.productId,
            listOf(MockMenuOption("provisional-option", priceKrw = 12000)))
        repo.saveManualMenuItemLive(draft, product, null)
        @Suppress("UNCHECKED_CAST")
        val body = f.callsTo("addOwnedMenuItem").single().args.last() as Map<String, Any?>
        assertEquals(setOf("menuVersion", "displayName", "options", "kind"), body.keys)
        assertEquals("other", body["kind"])
        assertEquals("맥주", ownerV4Category(repo.snapshot().products.single()))
        assertEquals("row", repo.snapshot().menuItems.single().barMenuItemId)
        assertNull(repo.consumeManualCategoryWarning())

        val restored = repository(f)
        assertEquals("맥주", ownerV4Category(restored.snapshot().products.single()))
        f.handlers["updateOwnedMenuItem"] = {
            f.menu = f.menu.copy(items = listOf(saved.copy(displayName = "이름 변경"))); f.menu
        }
        restored.saveManualMenuItemLive(restored.snapshot().menuItems.single()
            .copy(displayNameOverride = "이름 변경"), null, null)
        f.handlers["setOwnedItemSoldOut"] = {
            f.menu = f.menu.copy(items = f.menu.items.map { it.copy(soldOut = true) }); f.menu
        }
        restored.setSoldOutLive("row", true)
        assertEquals("맥주", ownerV4Category(restored.snapshot().products.single()))
        assertTrue(restored.snapshot().menuItems.single().soldOut)

        // The same row IDs served to a different signed-in user must not inherit local labels.
        f.token = "other-account"
        val otherAccount = repository(f)
        assertEquals("기타 주류", ownerV4Category(otherAccount.snapshot().products.single()))
    }

    @Test fun failedSaveDoesNotWriteSubtypeAndDeleteRemovesOnlyThatBarsMetadata() = runTest {
        val f = OwnerApiFixture()
        f.menu = f.menu.copy(items = f.menu.items.map {
            it.copy(productId = null, category = null, kind = "other")
        })
        val repo = repository(f)
        val product = repo.snapshot().products.single().copy(otherAlcoholKind = "와인")
        f.handlers["updateOwnedMenuItem"] = {
            throw BottleMapApiException(code = "REVIEW_OUTDATED", message = "conflict")
        }
        assertTrue(runCatching {
            repo.saveManualMenuItemLive(repo.snapshot().menuItems.single(), product, null)
        }.isFailure)
        assertEquals("기타 주류", ownerV4Category(repository(f).snapshot().products.single()))
        f.handlers["updateOwnedMenuItem"] = { f.menu }
        repo.saveManualMenuItemLive(repo.snapshot().menuItems.single(), product, null)
        assertEquals("와인", ownerV4Category(repository(f).snapshot().products.single()))
        val savedRow = f.menu.items.single()
        f.handlers["removeOwnedMenuItem"] = { f.menu = f.menu.copy(items = emptyList()); f.menu }
        repo.deleteMenuItemLive("row")
        f.menu = f.menu.copy(items = listOf(savedRow))
        assertEquals("기타 주류", ownerV4Category(repository(f).snapshot().products.single()))
    }

    @Test fun localStoreIsolatesBarsAndItemsAndDoesNotOverrideCanonicalOrWhiskyRows() {
        val store = LocalMenuCategoryStore(app.noBackupFilesDir)
        val product = MockCatalogProduct("unlinked:row", "", "에일", category = "otherAlcohol",
            catalogMatched = false, otherAlcoholKind = "맥주")
        val row = MockBarMenuItem("row", "bar", product.productId, emptyList())
        val base = MockOwnerSnapshot(products = listOf(product.copy(otherAlcoholKind = null)),
            menuItems = listOf(row))
        store.save("account", "bar", "row", product)
        assertEquals("맥주", store.apply("account", base).products.single().otherAlcoholKind)
        assertNull(store.apply("account", base.copy(menuItems = listOf(row.copy(barId = "bar-2"))))
            .products.single().otherAlcoholKind)
        for (protected in listOf(product.copy(catalogMatched = true, otherAlcoholKind = null),
            product.copy(category = "whisky", otherAlcoholKind = null))) {
            assertNull(store.apply("account", base.copy(products = listOf(protected)))
                .products.single().otherAlcoholKind)
        }
        store.retain("account", "bar-2", emptySet())
        assertEquals("맥주", store.apply("account", base).products.single().otherAlcoholKind)
        store.retain("account", "bar", emptySet())
        assertNull(store.apply("account", base).products.single().otherAlcoholKind)
    }
}

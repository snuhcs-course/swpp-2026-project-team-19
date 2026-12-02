package com.zerotoone.bottlemap.data.owner

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class OwnerBarChangeTest {
    private val bar = MockBar("bar", "Current", "Seoul", "02-000-0000", 37.0, 127.0)

    @Test fun onlyChangedFieldsAndThePinForTheSameRequestedAddressAreRestored() {
        assertFalse(barChangeFields(bar, " Current ", "Seoul", bar.phone).hasChanges())
        assertEquals(OwnerBarChangeFields(name = "New"), barChangeFields(bar, "New", bar.address, bar.phone))
        val prior = OwnerBarChangeFields(address = "New address", latitude = 37.1, longitude = 127.1)
        assertEquals(prior, barChangeFields(bar, bar.name, "New address", bar.phone, prior))
        assertEquals(OwnerBarChangeFields(address = "Other address"),
            barChangeFields(bar, bar.name, "Other address", bar.phone, prior))
        assertFalse(barChangeFields(bar, bar.name, bar.address, bar.phone, prior).hasChanges())
    }

    @Test fun typedAddressNeedsOneResolvedPositionBeforeSubmission() = runTest {
        val fields = barChangeFields(bar, bar.name, "New address", bar.phone)
        val coordinate = com.zerotoone.bottlemap.data.NearbyCoordinate(37.2, 127.3)
        val match = com.zerotoone.bottlemap.data.MapPlace("Building", "New address", coordinate)
        var matches = listOf(match)
        val lookup = object : com.zerotoone.bottlemap.data.MapPlaceSearchSource {
            override suspend fun search(query: String): List<com.zerotoone.bottlemap.data.MapPlace> {
                assertEquals("New address", query)
                return matches
            }
        }
        assertEquals(fields.copy(latitude = 37.2, longitude = 127.3), fields.resolveAddress(lookup))
        matches = emptyList()
        assertTrue(runCatching { fields.resolveAddress(lookup) }.isFailure)
        matches = listOf(match, match.copy(coordinate = coordinate.copy(latitude = 37.3)))
        assertTrue(runCatching { fields.resolveAddress(lookup) }.isFailure)
    }

    @Test fun mockPhoneAndRejectedCancellationDoNotRewritePublishedDetails() = runTest {
        val store = InMemoryMockOwnerStateStore(MockOwnerSnapshot(bars = listOf(bar)))
        val repository = LocalOwnerMockRepository(store)
        val fields = barChangeFields(bar, bar.name, bar.address, "02-000-9999")
        assertTrue(fields.phoneChanged)
        repository.requestBarChange(bar.barId, fields)
        val pending = requireNotNull(store.stored).barChangeRequests.getValue(bar.barId)
        assertEquals(OwnerBarChangeStatus.PENDING, pending.status)
        assertEquals(bar.phone, store.stored!!.bars.single().phone)
        repository.setBarPhonePublic(bar.barId, false)
        assertEquals(pending, store.stored!!.barChangeRequests.getValue(bar.barId))
        assertFalse(store.stored!!.bars.single().phonePublic)
        val rejected = pending.copy(status = OwnerBarChangeStatus.REJECTED, rejectionReason = "Check the number.")
        store.write(store.stored!!.copy(barChangeRequests = mapOf(bar.barId to rejected)))
        LocalOwnerMockRepository(store).cancelBarChange(rejected)
        assertEquals(OwnerBarChangeStatus.CANCELED, store.stored!!.barChangeRequests.getValue(bar.barId).status)
        assertEquals(bar.phone, store.stored!!.bars.single().phone)
    }

    @Test fun closingAndDismissingKeepTheLocalBarRecord() = runTest {
        val store = InMemoryMockOwnerStateStore(MockOwnerSnapshot(bars = listOf(bar), selectedBarId = bar.barId))
        val repository = LocalOwnerMockRepository(store)
        repository.setBarPublic(bar.barId, false)
        assertFalse(store.stored!!.bars.single().isPublic)
        repository.setBarPublic(bar.barId, true)
        assertTrue(store.stored!!.bars.single().isPublic)
        repository.closeBar(bar.barId)
        assertNull(store.stored!!.selectedBarId)
        assertNotNull(store.stored!!.bars.single().closedAtEpochMs)
        repository.hideClosedBar(bar.barId)
        assertEquals(setOf(bar.barId), store.stored!!.dismissedClosedBarIds)
        assertEquals(bar.barId, store.stored!!.bars.single().barId)
    }
}

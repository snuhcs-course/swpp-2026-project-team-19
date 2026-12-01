package com.zerotoone.bottlemap.data.owner

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class OwnerBarChangeTest {
    private val bar = MockBar("bar", "Current", "Seoul", "02-000-0000", 37.0, 127.0)

    @Test fun onlyRequestedFieldsAreSentAndAddressRequiresTheConfirmedPin() {
        val unchanged = barChangeFields(bar, " Current ", "Seoul", 37.00000001, 127.0, "different", false)
        assertFalse(unchanged.hasChanges())
        assertEquals(OwnerBarChangeFields(name = "New"), barChangeFields(
            bar, "New", "Seoul", 37.0, 127.0, bar.phone, false,
        ))
        assertEquals(OwnerBarChangeFields(address = "New address", latitude = 37.0, longitude = 127.0), barChangeFields(
            bar, "Current", "New address", 37.0, 127.0, bar.phone, false,
        ))
    }

    @Test fun mockPhoneAndRejectedCancellationDoNotRewritePublishedDetails() = runTest {
        val store = InMemoryMockOwnerStateStore(MockOwnerSnapshot(bars = listOf(bar)))
        val repository = LocalOwnerMockRepository(store)
        val fields = barChangeFields(bar, bar.name, bar.address, bar.latitude, bar.longitude, "02-000-9999", true)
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
        repository.closeBarForFixture(bar.barId, 1L)
        assertNull(store.stored!!.selectedBarId)
        assertEquals(1L, store.stored!!.bars.single().closedAtEpochMs)
        repository.dismissClosedBarForFixture(bar.barId)
        assertEquals(setOf(bar.barId), store.stored!!.dismissedClosedBarIds)
        assertEquals(bar.barId, store.stored!!.bars.single().barId)
    }
}

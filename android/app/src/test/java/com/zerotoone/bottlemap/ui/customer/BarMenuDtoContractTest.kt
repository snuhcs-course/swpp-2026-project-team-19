package com.zerotoone.bottlemap.ui.customer

import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.zerotoone.bottlemap.network.BarMenuResponseDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** Uses the exact JSON keys/nullability from API contract section 3.9. */
class BarMenuDtoContractTest {
    private val adapter = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()
        .adapter(BarMenuResponseDto::class.java)

    @Test
    fun phoneSourceUsesKnownValuesAndKeepsOlderResponsesReadable() {
        fun detail(phoneJson: String, sourceJson: String?): BarDetailUiModel {
            val sourceField = sourceJson?.let { ",\"phoneSource\":$it" }.orEmpty()
            val response = requireNotNull(adapter.fromJson("""
                {"barId":"bar","name":"바","address":"서울","latitude":37.4,"longitude":126.9,
                 "phone":$phoneJson$sourceField,"menuBoardId":null,"publishedAt":null,"items":[]}
            """.trimIndent()))
            return (response.toBarDetailUiState() as BarDetailUiState.Empty).bar
        }
        val business = detail("\"02-123-4567\"", "\"bar\"")
        assertEquals(BarPhoneSource.BAR, business.phoneSource)
        assertEquals("02-123-4567", business.phone)

        val owner = detail("\"010-0000-1234\"", "\"owner_contact\"")
        assertEquals(BarPhoneSource.OWNER_CONTACT, owner.phoneSource)
        assertEquals("010-0000-1234", owner.phone)

        val missing = detail("null", "null")
        assertNull(missing.phone)
        assertNull(missing.phoneSource)
        for (source in listOf(null, "null", "\"future\"")) {
            val unknown = detail("\"02-123-4567\"", source)
            assertEquals("02-123-4567", unknown.phone)
            assertNull(unknown.phoneSource)
        }
    }

    @Test
    fun decodesPublishedMenuWithNullablePourAndLabels() {
        val json = """
            {
              "barId":"22222222-2222-4222-8222-222222222222",
              "name":"관악 위스키 바",
              "address":"관악로 1 2층",
              "latitude":37.478321,
              "longitude":126.951234,
              "phone":null,
              "menuBoardId":"66666666-6666-4666-8666-666666666666",
              "publishedAt":"2026-10-04T09:15:00Z",
              "items":[{
                "menuBoardEntryId":"88888888-8888-4888-8888-888888888881",
                "barMenuItemId":"99999999-9999-4999-8999-999999999991",
                "productId":"44444444-4444-4444-8444-444444444444",
                "displayName":"글렌피딕 12년",
                "sortOrder":1,
                "options":[{
                  "menuEntryOptionId":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1",
                  "optionLabel":null,
                  "pourMl":null,
                  "priceKrw":17000,
                  "sortOrder":1
                }]
              }]
            }
        """.trimIndent()
        val response = requireNotNull(adapter.fromJson(json))
        assertEquals("관악 위스키 바", response.name)
        assertNull(response.phone)
        assertEquals("글렌피딕 12년", response.items.single().displayName)
        assertNull(response.items.single().options.single().pourMl)
        assertNull(response.items.single().options.single().optionLabel)
        assertEquals(17000, response.items.single().options.single().priceKrw)
    }

    @Test
    fun pr164UnlinkedNonWhiskyMenuDecodesAndRendersWithoutCatalogId() {
        val json = """
            {
              "barId":"22222222-2222-4222-8222-222222222222",
              "name":"관악 바",
              "address":"관악로 1",
              "latitude":37.478321,
              "longitude":126.951234,
              "phone":null,
              "menuBoardId":"66666666-6666-4666-8666-666666666666",
              "publishedAt":"2026-11-13T08:00:00Z",
              "items":[{
                "menuBoardEntryId":"88888888-8888-4888-8888-888888888881",
                "barMenuItemId":"99999999-9999-4999-8999-999999999991",
                "productId":null,
                "productName":null,
                "brandId":null,
                "brandName":null,
                "category":null,
                "kind":"other",
                "displayName":"맥주 1",
                "sortOrder":1,
                "soldOut":false,
                "options":[{
                  "menuEntryOptionId":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1",
                  "optionLabel":null,
                  "pourMl":null,
                  "priceKrw":8000,
                  "sortOrder":1
                }]
              }]
            }
        """.trimIndent()
        val response = requireNotNull(adapter.fromJson(json))
        val item = response.items.single()
        assertNull(item.productId)
        assertNull(item.category)
        assertEquals("other", item.kind)
        val display = response.toBarDetailUiState() as BarDetailUiState.Success
        assertNull(display.bar.items.single().productId)
        assertEquals("맥주 1", display.bar.items.single().menuDisplayName)
        assertEquals("otherAlcohol", display.bar.items.single().category)
    }

    private fun menuJson(items: String) = """
        {"barId":"22222222-2222-4222-8222-222222222222","name":"관악 바","address":"관악로 1",
         "latitude":37.478321,"longitude":126.951234,"phone":null,
         "menuBoardId":"66666666-6666-4666-8666-666666666666","publishedAt":"2026-11-28T08:00:00Z",
         "items":[$items]}
    """.trimIndent()

    private fun itemJson(name: String, kind: String, extra: String) = """
        {"menuBoardEntryId":"e-$name","barMenuItemId":"i-$name","productId":null,"kind":"$kind",
         "displayName":"$name","sortOrder":1,"soldOut":false,
         "options":[{"menuEntryOptionId":"o-$name","optionLabel":null,"pourMl":null,"priceKrw":12000,"sortOrder":1}]$extra}
    """.trimIndent()

    /** API spec 2.3 and 3.9: menuCategory, menuSubtype and glass divide the menu into tabs and shelves. */
    @Test
    fun menuTypeFieldsDecodeAndReachTheScreenModel() {
        val json = menuJson(listOf(
            itemJson("헨드릭스", "other", ""","menuCategory":"spirit","menuSubtype":"gin","glass":null"""),
            itemJson("모스코 뮬", "other", ""","menuCategory":"cocktail","menuSubtype":null,"glass":"mule""""),
            itemJson("글렌알라키", "whisky", ""","menuCategory":"whisky","menuSubtype":null,"glass":null"""),
        ).joinToString(","))
        val bar = (requireNotNull(adapter.fromJson(json)).toBarDetailUiState() as BarDetailUiState.Success).bar
        assertEquals(listOf("spirit" to "gin", "cocktail" to null, "whisky" to null),
            bar.items.map { it.menuCategory to it.menuSubtype })
        assertEquals(listOf(null, "mule", null), bar.items.map { it.glass })
        assertEquals(listOf(P18MenuTab.OTHER_DRINKS, P18MenuTab.COCKTAIL, P18MenuTab.WHISKY),
            bar.items.map(::p18MenuTab))
        assertEquals("메뉴 갱신 2026.11.28", bar.menuUpdatedText)
    }

    /** A server deployed before the fields exist sends only `kind`. */
    @Test
    fun aResponseWithoutMenuTypeFieldsFallsBackToKind() {
        val json = menuJson(listOf(itemJson("맥주 1", "other", ""), itemJson("글렌알라키", "whisky", ""))
            .joinToString(","))
        val bar = (requireNotNull(adapter.fromJson(json)).toBarDetailUiState() as BarDetailUiState.Success).bar
        assertEquals(listOf("unknown", "whisky"), bar.items.map { it.menuCategory })
        assertEquals(listOf(P18MenuTab.OTHER_DRINKS, P18MenuTab.WHISKY), bar.items.map(::p18MenuTab))
    }

    @Test
    fun decodesBarWithoutPublishedMenu() {
        val json = """
            {
              "barId":"22222222-2222-4222-8222-222222222222",
              "name":"관악 위스키 바",
              "address":"관악로 1 2층",
              "latitude":37.478321,
              "longitude":126.951234,
              "phone":null,
              "menuBoardId":null,
              "publishedAt":null,
              "items":[]
            }
        """.trimIndent()
        val response = requireNotNull(adapter.fromJson(json))
        assertNull(response.menuBoardId)
        assertNull(response.publishedAt)
        assertEquals(0, response.items.size)
        assertEquals(
            EmptyMenuReason.NO_PUBLISHED_MENU,
            (response.toBarDetailUiState() as BarDetailUiState.Empty).reason,
        )
    }

    @Test
    fun missingRequiredBarNameIsRejectedRatherThanFabricated() {
        val json = """
            {
              "barId":"22222222-2222-4222-8222-222222222222",
              "address":"관악로 1 2층",
              "latitude":37.478321,
              "longitude":126.951234,
              "phone":null,
              "menuBoardId":null,
              "publishedAt":null,
              "items":[]
            }
        """.trimIndent()
        assertThrows(JsonDataException::class.java) {
            adapter.fromJson(json)
        }
    }
}

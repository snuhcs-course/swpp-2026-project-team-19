package com.zerotoone.bottlemap.ui.common

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.zerotoone.bottlemap.R
import java.util.Locale

/** Presentation aliases only; these never become API categories or catalogue identities. */
internal enum class DrinkCategoryIconId(val drawable: Int) {
    WHISKY(R.drawable.ic_drink_whisky), BRANDY(R.drawable.ic_drink_brandy),
    COCKTAIL(R.drawable.ic_drink_cocktail), BEER(R.drawable.ic_drink_beer),
    WINE(R.drawable.ic_drink_wine), SAKE(R.drawable.ic_drink_sake),
    GIN(R.drawable.ic_drink_gin), RUM(R.drawable.ic_drink_rum),
    VODKA(R.drawable.ic_drink_vodka), TEQUILA(R.drawable.ic_drink_tequila),
    FOOD(R.drawable.ic_drink_food), OTHER(R.drawable.ic_drink_other),
}

internal fun drinkCategoryIconId(category: String): DrinkCategoryIconId = when (
    category.trim().lowercase(Locale.ROOT)
) {
    "whisky", "whiskey", "위스키" -> DrinkCategoryIconId.WHISKY
    "brandy", "cognac", "브랜디", "코냑" -> DrinkCategoryIconId.BRANDY
    "cocktail", "칵테일", "highball", "하이볼" -> DrinkCategoryIconId.COCKTAIL
    "beer", "맥주" -> DrinkCategoryIconId.BEER
    "wine", "와인" -> DrinkCategoryIconId.WINE
    "sake", "사케" -> DrinkCategoryIconId.SAKE
    "gin", "진" -> DrinkCategoryIconId.GIN
    "rum", "럼" -> DrinkCategoryIconId.RUM
    "vodka", "보드카" -> DrinkCategoryIconId.VODKA
    "tequila", "테킬라", "데킬라" -> DrinkCategoryIconId.TEQUILA
    "food", "snack", "안주" -> DrinkCategoryIconId.FOOD
    else -> DrinkCategoryIconId.OTHER
}

/** Decorative: the adjacent category title is the accessible label. */
@Composable
internal fun DrinkCategoryIcon(category: String, tint: Color) {
    val icon = drinkCategoryIconId(category)
    Icon(painterResource(icon.drawable), contentDescription = null, tint = tint,
        modifier = Modifier.size(22.dp).testTag("drink-category-icon-${icon.name}"))
}

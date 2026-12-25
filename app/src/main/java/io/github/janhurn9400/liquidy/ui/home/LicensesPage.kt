package io.github.janhurn9400.liquidy.ui.home

import io.github.janhurn9400.liquidy.design.LicensesPageTokens
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.janhurn9400.liquidy.R
import io.github.janhurn9400.liquidy.ui.Inter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Settings › About › License: the GPL and the notices of the work by others that ships in the app (assets/licenses). */
@Composable
internal fun LicensesPage(backLabel: String, onBack: () -> Unit) {
    val context = LocalContext.current
    // a few MB of text: read off the main thread, shown a paragraph at a time
    val paragraphs by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) {
            context.assets.open("licenses/notices.txt").bufferedReader().use { it.readText() }.split("\n\n")
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = LicensesPageTokens.licensesPagePaddingHorizontal)) {
        BasicText("‹ $backLabel", Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = onBack).padding(top = TOP_PAD.dp, bottom = LicensesPageTokens.licensesPagePaddingBottom),
            style = TextStyle(fontFamily = Inter, fontSize = LicensesPageTokens.licensesPageFontSize, color = LicensesPageTokens.licensesPageColor))
        BasicText(stringResource(R.string.about_license), Modifier.padding(bottom = LicensesPageTokens.licensesPagePaddingBottom2),
            style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = LicensesPageTokens.licensesPageFontSize2, color = Color.Black))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LicensesPageTokens.licensesPagePaddingBottom3)) {
            items(paragraphs) { BasicText(it, Modifier.padding(bottom = LicensesPageTokens.licensesPagePaddingBottom4), style = TextStyle(fontFamily = Inter, fontSize = LicensesPageTokens.licensesPageFontSize3, lineHeight = LicensesPageTokens.licensesPageLineHeight, color = Color.Black)) }
        }
    }
}

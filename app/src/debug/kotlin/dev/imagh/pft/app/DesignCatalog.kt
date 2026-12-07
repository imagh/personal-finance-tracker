package dev.imagh.pft.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.imagh.pft.app.ui.common.BottomActionBarSamples
import dev.imagh.pft.app.ui.common.CategoryGlyphSamples
import dev.imagh.pft.app.ui.common.CategoryGlyphSymbolSamples
import dev.imagh.pft.app.ui.common.DashboardHeaderSample
import dev.imagh.pft.app.ui.common.DayGroupSamples
import dev.imagh.pft.app.ui.common.EditFormSample
import dev.imagh.pft.app.ui.common.EmptyStateSamples
import dev.imagh.pft.app.ui.common.GroupedSectionSamples
import dev.imagh.pft.app.ui.common.MoneyTextSamples
import dev.imagh.pft.app.ui.common.ProgressMeterSamples
import dev.imagh.pft.app.ui.common.StandardHeaderSample
import dev.imagh.pft.app.ui.common.StatusChipSamples
import dev.imagh.pft.app.ui.common.TransactionRowSamples
import dev.imagh.pft.app.ui.home.BalanceCardSamples
import dev.imagh.pft.app.ui.home.BudgetHomeCardSamples
import dev.imagh.pft.app.ui.home.GreetingHeaderSamples
import dev.imagh.pft.app.ui.home.HomeCardPagerSamples
import dev.imagh.pft.app.ui.home.QuickActionRowSamples
import dev.imagh.pft.app.ui.theme.BackgroundStyle
import dev.imagh.pft.app.ui.theme.DisplayFont
import dev.imagh.pft.app.ui.theme.PaletteSwatches
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.SansFont
import dev.imagh.pft.app.ui.theme.ThemeMode
import dev.imagh.pft.app.ui.theme.ThemePalette
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.theme.TokenSheet
import dev.imagh.pft.app.ui.theme.TypePairing
import dev.imagh.pft.app.ui.theme.displayName

/**
 * The debug design catalogue: every design token on one scrollable sheet, plus the motion demo and
 * the one-hand layout components (both header styles, `BottomActionBar` and the form blocks
 * `EditFormScaffold` and `NameField`) and the content
 * primitives (`MoneyText`, `StatusChip`, `GroupedSection`, `TransactionRow` and `DayGroup`, `BalanceCard` and `QuickActionRow`, `EmptyState`), the category glyphs and symbol grid, with live toggles for
 * light/dark, the light palette, the dark palette, dynamic colour, the background style (tonal or flat), the header glow (off or on), the hero font, the type pairing (hero only or editorial), the sans font
 * (Figtree, Plus Jakarta Sans or the system font) and the font scale, so they can be checked on a device or the emulator (design plan §3.7, §11). It uses the same sample composables the previews and the
 * screenshot goldens use. Debug builds only: it is the `dev/catalog` route (`devRoutes()` in `DevEntry.kt`), opened from a Home header action; the release twin adds no route.
 *
 * Each toggle row is a set of single-choice chips. The catalogue starts on the default scheme,
 * Graphite in both modes with dynamic colour off, as in the real app's default; the money colours
 * stay fixed under every palette.
 */
@Composable
internal fun DesignCatalog() {
    var mode by rememberSaveable { mutableStateOf(ThemeMode.SYSTEM) }
    var lightPalette by rememberSaveable { mutableStateOf(ThemePalette.GRAPHITE) }
    var darkPalette by rememberSaveable { mutableStateOf(ThemePalette.GRAPHITE) }
    var dynamicColor by rememberSaveable { mutableStateOf(false) }
    var background by rememberSaveable { mutableStateOf(ThemePrefs.Default.background) }
    var headerGlow by rememberSaveable { mutableStateOf(ThemePrefs.Default.headerGlow) }
    var displayFont by rememberSaveable { mutableStateOf(DisplayFont.BUNDLED_SERIF) }
    var typePairing by rememberSaveable { mutableStateOf(ThemePrefs.Default.typePairing) }
    var sansFont by rememberSaveable { mutableStateOf(ThemePrefs.Default.sansFont) }
    var fontScale by rememberSaveable { mutableStateOf(1f) }
    var section by rememberSaveable { mutableStateOf(CatalogSection.TOKENS) }
    val density = LocalDensity.current

    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
        PftTheme(
            ThemePrefs(
                mode = mode,
                dynamicColor = dynamicColor,
                lightPalette = lightPalette,
                darkPalette = darkPalette,
                background = background,
                headerGlow = headerGlow,
                displayFont = displayFont,
                typePairing = typePairing,
                sansFont = sansFont,
            ),
        ) {
            Surface(Modifier.fillMaxSize(), color = PftTheme.surfaces.canvas) {
                Column(Modifier.statusBarsPadding()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        ChoiceRow(
                            options =
                                listOf(
                                    "System" to ThemeMode.SYSTEM,
                                    "Light" to ThemeMode.LIGHT,
                                    "Dark" to ThemeMode.DARK,
                                ),
                            selected = mode,
                            onSelect = { mode = it },
                        )
                        ChoiceRow(
                            options = ThemePalette.entries.map { "Light: ${it.displayName}" to it },
                            selected = lightPalette,
                            onSelect = { lightPalette = it },
                        )
                        ChoiceRow(
                            options = ThemePalette.entries.map { "Dark: ${it.displayName}" to it },
                            selected = darkPalette,
                            onSelect = { darkPalette = it },
                        )
                        ChoiceRow(
                            options = listOf("Dynamic off" to false, "Dynamic on" to true),
                            selected = dynamicColor,
                            onSelect = { dynamicColor = it },
                        )
                        ChoiceRow(
                            options =
                                listOf(
                                    "Background: Tonal" to BackgroundStyle.TONAL,
                                    "Background: Flat" to BackgroundStyle.FLAT,
                                ),
                            selected = background,
                            onSelect = { background = it },
                        )
                        ChoiceRow(
                            options = listOf("Glow off" to false, "Glow on" to true),
                            selected = headerGlow,
                            onSelect = { headerGlow = it },
                        )
                        ChoiceRow(
                            options =
                                listOf(
                                    "Bundled serif" to DisplayFont.BUNDLED_SERIF,
                                    "Bundled grotesque" to DisplayFont.BUNDLED_GROTESQUE,
                                    "System serif" to DisplayFont.SYSTEM_SERIF,
                                    "Same as text" to DisplayFont.TEXT,
                                ),
                            selected = displayFont,
                            onSelect = { displayFont = it },
                        )
                        ChoiceRow(
                            options =
                                listOf(
                                    "Pairing: Hero only" to TypePairing.HERO_ONLY,
                                    "Pairing: Editorial" to TypePairing.EDITORIAL,
                                ),
                            selected = typePairing,
                            onSelect = { typePairing = it },
                        )
                        ChoiceRow(
                            options =
                                listOf(
                                    "Sans: Figtree" to SansFont.FIGTREE,
                                    "Sans: Plus Jakarta Sans" to SansFont.PLUS_JAKARTA_SANS,
                                    "Sans: Manrope" to SansFont.MANROPE,
                                    "Sans: System font" to SansFont.SYSTEM,
                                ),
                            selected = sansFont,
                            onSelect = { sansFont = it },
                        )
                        ChoiceRow(
                            options = listOf("Font 1.0" to 1f, "Font 1.3" to 1.3f, "Font 2.0" to 2f),
                            selected = fontScale,
                            onSelect = { fontScale = it },
                        )
                    }
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        CatalogSection.entries.chunked(SECTIONS_PER_ROW).forEach { row ->
                            ChoiceRow(options = row.map { it.label to it }, selected = section, onSelect = {
                                section =
                                    it
                            })
                        }
                    }
                    Box(Modifier.weight(1f)) { SectionContent(section) }
                }
            }
        }
    }
}

private const val SECTIONS_PER_ROW = 4

/** The catalogue's pages: the token sheet, then the motion, layout and content components. */
private enum class CatalogSection(
    val label: String,
) {
    TOKENS("Tokens"),
    MOTION("Motion"),
    BOTTOM_BAR("Bottom bar"),
    STANDARD_HEADER("Standard header"),
    DASHBOARD_HEADER("Dashboard header"),
    FORMS("Forms"),
    MONEY("Money"),
    CHIPS("Chips"),
    SECTIONS("Sections"),
    TRANSACTIONS("Transactions"),
    HOME("Home"),
    EMPTY("Empty"),
    GLYPHS("Glyphs"),
    ACCENT("Accent"),
    PALETTES("Palettes"),
}

/**
 * One page of the catalogue. The header and form pages are the real scaffold (it owns its own list, so it
 * cannot sit inside a scrolling column); the others scroll.
 */
@Composable
private fun SectionContent(section: CatalogSection) {
    when (section) {
        CatalogSection.STANDARD_HEADER -> StandardHeaderSample()
        CatalogSection.DASHBOARD_HEADER -> DashboardHeaderSample()
        CatalogSection.FORMS -> EditFormSample()
        else ->
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (section) {
                    CatalogSection.MOTION -> MotionSection()
                    CatalogSection.BOTTOM_BAR -> BottomActionBarSamples()
                    CatalogSection.MONEY -> Box(Modifier.padding(16.dp)) { MoneyTextSamples() }
                    CatalogSection.SECTIONS -> Box(Modifier.padding(vertical = 16.dp)) { GroupedSectionSamples() }
                    CatalogSection.TRANSACTIONS ->
                        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            TransactionRowSamples()
                            DayGroupSamples()
                        }
                    CatalogSection.HOME ->
                        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            GreetingHeaderSamples()
                            BalanceCardSamples()
                            BudgetHomeCardSamples()
                            HomeCardPagerSamples()
                            QuickActionRowSamples()
                        }
                    CatalogSection.EMPTY -> EmptyStateSamples()
                    CatalogSection.GLYPHS ->
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            CategoryGlyphSamples()
                            CategoryGlyphSymbolSamples("teal")
                        }
                    CatalogSection.CHIPS ->
                        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            Box(Modifier.padding(horizontal = 16.dp)) { StatusChipSamples() }
                            ProgressMeterSamples()
                        }
                    CatalogSection.ACCENT -> AccentCheckSection()
                    CatalogSection.PALETTES ->
                        Column {
                            PaletteSwatches(dark = false)
                            PaletteSwatches(dark = true)
                        }
                    else -> TokenSheet()
                }
            }
    }
}

@OptIn(ExperimentalLayoutApi::class) // FlowRow, debug catalogue only
@Composable
private fun <T> ChoiceRow(
    options: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    // Wraps: the palette rows have four chips, wider than a phone. (Not a sideways scroll, which
    // the tests' `hasScrollAction()` lookups would also match.)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (label, value) ->
            FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(label) })
        }
    }
}

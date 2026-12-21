package dev.aidict.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.aidict.app.R
import dev.aidict.app.ui.entry.EntryScreen
import dev.aidict.app.ui.learn.LearnScreen
import dev.aidict.app.ui.learn.ReviewScreen
import dev.aidict.app.ui.learn.WordbookScreen
import dev.aidict.app.ui.onboarding.OnboardingScreen
import dev.aidict.app.ui.search.SearchScreen
import dev.aidict.app.ui.settings.AboutScreen
import dev.aidict.app.ui.settings.AiScreen
import dev.aidict.app.ui.settings.LanguagesScreen
import dev.aidict.app.ui.settings.MeScreen
import dev.aidict.app.ui.settings.PacksScreen
import dev.aidict.app.ui.settings.SyncScreen
import dev.aidict.app.ui.settings.SpeechScreen
import dev.aidict.app.ui.settings.TranslatorsScreen
import dev.aidict.app.ui.translate.TranslateScreen
import kotlinx.serialization.Serializable

sealed interface Route {
    @Serializable data object Home : Route
    @Serializable data class Entry(val text: String, val src: String? = null, val target: String? = null, val context: String? = null) : Route
    @Serializable data class Wordbook(val id: String, val name: String) : Route
    @Serializable data class Review(val book: String? = null) : Route
    @Serializable data object Packs : Route
    @Serializable data object Ai : Route
    @Serializable data object Speech : Route
    @Serializable data object Languages : Route
    @Serializable data object Translators : Route
    @Serializable data object Sync : Route
    @Serializable data object About : Route
    @Serializable data object Onboarding : Route
}

@Composable
fun AppNav(onboarded: Boolean, initialLookup: String?, nav: NavHostController = rememberNavController()) {
    LaunchedEffect(initialLookup) {
        if (!initialLookup.isNullOrBlank()) nav.navigate(Route.Entry(initialLookup))
    }
    NavHost(nav, startDestination = if (onboarded) Route.Home else Route.Onboarding) {
        composable<Route.Home> { HomeTabs(nav) }
        composable<Route.Entry> { back ->
            val r = back.toRoute<Route.Entry>()
            EntryScreen(r.text, r.src, r.target, r.context, onBack = { nav.popBackStack() }, open = { nav.navigate(it) })
        }
        composable<Route.Wordbook> { back ->
            val r = back.toRoute<Route.Wordbook>()
            WordbookScreen(r.id, r.name, onBack = { nav.popBackStack() }, open = { nav.navigate(it) })
        }
        composable<Route.Review> { back -> ReviewScreen(back.toRoute<Route.Review>().book, onBack = { nav.popBackStack() }) }
        composable<Route.Packs> { PacksScreen(onBack = { nav.popBackStack() }) }
        composable<Route.Ai> { AiScreen(onBack = { nav.popBackStack() }) }
        composable<Route.Speech> { SpeechScreen(onBack = { nav.popBackStack() }) }
        composable<Route.Languages> { LanguagesScreen(onBack = { nav.popBackStack() }) }
        composable<Route.Translators> { TranslatorsScreen(onBack = { nav.popBackStack() }) }
        composable<Route.Sync> { SyncScreen(onBack = { nav.popBackStack() }) }
        composable<Route.About> { AboutScreen(onBack = { nav.popBackStack() }) }
        composable<Route.Onboarding> {
            OnboardingScreen(onDone = {
                nav.navigate(Route.Home) { popUpTo(Route.Onboarding) { inclusive = true } }
            })
        }
    }
}

@Composable
private fun HomeTabs(nav: NavHostController) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val open: (Route) -> Unit = { nav.navigate(it) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                listOf(
                    Triple(Icons.Default.Search, R.string.tab_search, 0),
                    Triple(Icons.Default.Translate, R.string.tab_translate, 1),
                    Triple(Icons.Default.School, R.string.tab_learn, 2),
                    Triple(Icons.Default.Person, R.string.tab_me, 3),
                ).forEach { (icon, label, i) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(icon, null) }, label = { Text(stringResource(label)) })
                }
            }
        },
    ) { pad ->
        val m = Modifier.padding(pad)
        when (tab) {
            0 -> SearchScreen(m, open)
            1 -> TranslateScreen(m, open)
            2 -> LearnScreen(m, open)
            else -> MeScreen(m, open)
        }
    }
}

package app.cineark.tv.app

import android.content.Intent
import app.cineark.tv.feature.player.DashboardTab
import app.cineark.tv.feature.server.MediaServer

private val RAW_UUID_REGEX = Regex("^[0-9a-fA-F]{32}$|^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

internal fun postLoginRoute(): Route = Route.Dashboard

internal fun startupRoute(startupPage: String): Route = when (startupPage.trim()) {
    "谁在看" -> Route.WhoIsWatching
    else -> Route.Dashboard
}

internal fun startupDashboardTab(startupPage: String): DashboardTab = when (startupPage.trim()) {
    "收藏" -> DashboardTab.FAVORITES
    else -> DashboardTab.HOME
}

internal fun displayUserName(server: MediaServer): String {
    server.username?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    server.userId?.trim()?.takeIf { it.isNotEmpty() && !RAW_UUID_REGEX.matches(it) }?.let { return it }
    val fallback = server.name.ifBlank { server.baseUrl }.trim()
    return fallback
        .removePrefix("https://")
        .removePrefix("http://")
        .substringBefore('/')
        .substringBefore(':')
        .ifBlank { fallback }
}

internal fun extractIntentItemId(intent: Intent?): String? {
    if (intent == null) return null
    intent.getStringExtra("cineark.tv.itemId")?.takeIf { it.isNotBlank() }?.let { return it }
    return intent.data?.getQueryParameter("itemId")?.takeIf { it.isNotBlank() }
}

internal data class NavState(
    val current: Route? = null,
    val backStack: List<Route> = emptyList(),
) {
    fun active(hasServers: Boolean, defaultHomeRoute: Route = Route.Dashboard): Route =
        current ?: if (hasServers) defaultHomeRoute else Route.AddAccount

    fun push(
        target: Route,
        hasServers: Boolean,
        defaultHomeRoute: Route = Route.Dashboard,
        allowSameRoute: Boolean = false,
    ): NavState {
        val from = active(hasServers, defaultHomeRoute)
        if (from == target && !allowSameRoute) return copy(current = target)
        val nextStack = if (!allowSameRoute && backStack.lastOrNull() == from) backStack else backStack + from
        return NavState(current = target, backStack = nextStack)
    }

    fun reset(target: Route): NavState = NavState(current = target, backStack = emptyList())

    fun canHandleBack(hasServers: Boolean): Boolean {
        if (backStack.isNotEmpty()) return true
        val cur = active(hasServers)
        return cur != Route.Dashboard && !(cur == Route.AddAccount && !hasServers)
    }

    fun pop(hasServers: Boolean, hasCurrentItem: Boolean): NavState {
        if (backStack.isNotEmpty()) {
            return NavState(current = backStack.last(), backStack = backStack.dropLast(1))
        }
        val fallback = when (active(hasServers)) {
            Route.Player -> if (hasCurrentItem) Route.Details else if (hasServers) Route.Dashboard else Route.AddAccount
            Route.Login -> if (hasServers) Route.ServerPicker else Route.AddAccount
            Route.AddAccount -> if (hasServers) Route.WhoIsWatching else Route.AddAccount
            Route.Details, Route.PersonDetails, Route.Search, Route.Library,
            Route.Settings, Route.ServerPicker, Route.WhoIsWatching, Route.Dashboard ->
                if (hasServers) Route.Dashboard else Route.AddAccount
        }
        return NavState(current = fallback, backStack = emptyList())
    }

    fun exitPlayerToDetails(hasServers: Boolean, hasCurrentItem: Boolean): NavState {
        if (active(hasServers) != Route.Player) return this
        if (backStack.lastOrNull() == Route.Details) {
            return pop(hasServers, hasCurrentItem)
        }
        return if (hasCurrentItem) {
            NavState(current = Route.Details, backStack = backStack)
        } else {
            pop(hasServers, hasCurrentItem)
        }
    }
}

internal sealed interface Route {
    data object ServerPicker : Route
    data object Dashboard : Route
    data object AddAccount : Route
    data object Login : Route
    data object Search : Route
    data object Settings : Route
    data object Library : Route
    data object Details : Route
    data object PersonDetails : Route
    data object Player : Route
    data object WhoIsWatching : Route
}

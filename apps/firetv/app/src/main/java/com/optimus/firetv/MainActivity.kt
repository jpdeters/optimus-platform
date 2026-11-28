package com.optimus.firetv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Ink = Color(0xFF101522)
private val Panel = Color(0xFF1A2232)
private val PanelLight = Color(0xFF263247)
private val Gold = Color(0xFFE7B95C)
private val Muted = Color(0xFF9CA8B9)
private val White = Color(0xFFF5F4F0)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { OptimusApp() } }
    }
}

@Composable
private fun OptimusApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("optimus-firetv", android.content.Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var providers by remember { mutableStateOf<List<OptimusProvider>>(emptyList()) }
    var titles by remember { mutableStateOf<List<OptimusTitle>>(emptyList()) }
    var selectedProviders by remember { mutableStateOf(prefs.getStringSet("providers", emptySet())?.toList() ?: emptyList()) }
    var watchlist by remember { mutableStateOf(prefs.getStringSet("watchlist", emptySet())?.toList() ?: emptyList()) }
    var token by remember { mutableStateOf(prefs.getString("device-token", null)) }
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("Sports") }
    var selectedTitle by remember { mutableStateOf<OptimusTitle?>(null) }
    var deviceCode by remember { mutableStateOf<String?>(null) }
    var userCode by remember { mutableStateOf<String?>(null) }
    var verificationUrl by remember { mutableStateOf("https://optimus-bud.pages.dev") }
    var status by remember { mutableStateOf("Connecting to OPTIMUS…") }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching { providers = OptimusApi.providers(); status = "" }
            .onFailure { status = it.message ?: "Could not connect to OPTIMUS." }
        token?.let { savedToken ->
            runCatching {
                val profile = OptimusApi.profile(savedToken)
                selectedProviders = profile.providers
                watchlist = profile.watchlist
                prefs.edit().putStringSet("providers", profile.providers.toSet()).putStringSet("watchlist", profile.watchlist.toSet()).apply()
            }.onFailure {
                token = null
                prefs.edit().remove("device-token").apply()
            }
        }
    }

    LaunchedEffect(query, selectedProviders) {
        if (selectedProviders.isEmpty()) {
            titles = emptyList()
            return@LaunchedEffect
        }
        delay(350)
        loading = true
        runCatching { OptimusApi.catalog(query, selectedProviders) }
            .onSuccess { titles = it; status = "" }
            .onFailure { status = it.message ?: "Catalog search failed." }
        loading = false
    }

    LaunchedEffect(deviceCode) {
        val code = deviceCode ?: return@LaunchedEffect
        status = "Waiting for account approval…"
        repeat(200) {
            delay(3000)
            val approvedToken = runCatching { OptimusApi.pollPairing(code) }.getOrNull()
            if (approvedToken != null) {
                token = approvedToken
                prefs.edit().putString("device-token", approvedToken).apply()
                runCatching {
                    val profile = OptimusApi.profile(approvedToken)
                    selectedProviders = profile.providers
                    watchlist = profile.watchlist
                    prefs.edit().putStringSet("providers", profile.providers.toSet()).putStringSet("watchlist", profile.watchlist.toSet()).apply()
                }
                deviceCode = null
                userCode = null
                status = "Your OPTIMUS account is connected."
                return@LaunchedEffect
            }
        }
        deviceCode = null
        userCode = null
        status = "Pairing expired. Start again to connect your account."
    }

    fun saveLocalProfile() {
        prefs.edit()
            .putStringSet("providers", selectedProviders.toSet())
            .putStringSet("watchlist", watchlist.toSet())
            .apply()
        token?.let { activeToken ->
            scope.launch {
                runCatching { OptimusApi.saveProfile(activeToken, selectedProviders, watchlist) }
                    .onFailure { status = it.message ?: "Could not sync your profile." }
            }
        }
    }

    BackHandler(enabled = selectedTitle != null) { selectedTitle = null }

    Box(Modifier.fillMaxSize().background(Ink).padding(horizontal = 54.dp, vertical = 30.dp)) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Text("◉ OPTIMUS", color = White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Text("YOUR ENTERTAINMENT, UNIFIED", color = Muted, fontSize = 12.sp, letterSpacing = 2.sp)
                Spacer(Modifier.weight(1f))
                listOf("Sports", "Discover", "Services", "My Library", "Account").forEach { label ->
                    val active = tab == label
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .background(if (active) PanelLight else Color.Transparent)
                            .clickable { tab = label; selectedTitle = null }
                            .focusable()
                            .padding(horizontal = 15.dp, vertical = 10.dp)
                    ) {
                        Text(label, color = if (active) Gold else White, fontSize = 15.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            Spacer(Modifier.height(34.dp))
            when (tab) {
                "Sports" -> SportsScreen()
                "Services" -> ServicesScreen(providers, selectedProviders) { id ->
                    selectedProviders = if (selectedProviders.contains(id)) selectedProviders - id else selectedProviders + id
                    saveLocalProfile()
                }
                "My Library" -> CatalogScreen("YOUR PERSONAL COLLECTION", "My watchlist", titles.filter { watchlist.contains(it.id) }, loading, query, { query = it }, { selectedTitle = it }, { title ->
                    watchlist = if (watchlist.contains(title.id)) watchlist - title.id else watchlist + title.id
                    saveLocalProfile()
                }, watchlist)
                "Account" -> AccountScreen(token != null, userCode, verificationUrl, status, {
                    scope.launch {
                        runCatching {
                            val pairing = OptimusApi.beginPairing()
                            deviceCode = pairing.deviceCode
                            userCode = pairing.userCode
                            verificationUrl = pairing.verificationUrl
                        }.onFailure { status = it.message ?: "Could not start account pairing." }
                    }
                }, {
                    token = null
                    deviceCode = null
                    userCode = null
                    prefs.edit().remove("device-token").apply()
                    status = "Account disconnected."
                })
                else -> {
                    Text("LESS SEARCHING. MORE WATCHING.", color = Gold, fontSize = 13.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text("Find something worth your time.", color = White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text("Discover what’s available across the streaming services you already use.", color = Muted, fontSize = 17.sp)
                    Spacer(Modifier.height(25.dp))
                    SearchField(query) { query = it }
                    Spacer(Modifier.height(18.dp))
                    Text(if (selectedProviders.isEmpty()) "SELECT YOUR STREAMING SERVICES TO BEGIN" else "MATCHED TO YOUR SERVICES", color = Muted, fontSize = 12.sp, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(14.dp))
                    if (selectedProviders.isEmpty()) {
                        Text("Open Services to choose your subscriptions.", color = White, fontSize = 19.sp)
                    } else {
                        CatalogRow(titles, loading, { selectedTitle = it }, { title ->
                            watchlist = if (watchlist.contains(title.id)) watchlist - title.id else watchlist + title.id
                            saveLocalProfile()
                        }, watchlist)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            if (status.isNotBlank()) Text(status, color = Gold, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            Text("OPTIMUS  ·  ONE INTERFACE. MANY WAYS TO WATCH.", color = Muted, fontSize = 10.sp, letterSpacing = 1.3.sp)
        }

        selectedTitle?.let { title ->
            Box(Modifier.fillMaxSize().background(Color(0xE6101522)).clickable { selectedTitle = null }, contentAlignment = Alignment.Center) {
                Row(
                    Modifier.width(850.dp).clip(RoundedCornerShape(18.dp)).background(Panel).padding(28.dp),
                    horizontalArrangement = Arrangement.spacedBy(28.dp)
                ) {
                    AsyncImage(model = title.posterUrl, contentDescription = title.name, modifier = Modifier.width(190.dp).height(280.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                    Column(Modifier.weight(1f)) {
                        Text(title.name, color = White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                        Text(listOfNotNull(title.year.takeIf { it > 0 }?.toString(), title.rating, title.type).joinToString("  ·  "), color = Gold, fontSize = 13.sp)
                        Spacer(Modifier.height(15.dp))
                        Text(title.synopsis, color = White, fontSize = 15.sp, lineHeight = 22.sp)
                        Spacer(Modifier.height(18.dp))
                        Text("AVAILABLE ON YOUR SELECTED SERVICES", color = Muted, fontSize = 11.sp, letterSpacing = 1.sp)
                        Text(title.providerNames.map { providerId -> providers.firstOrNull { it.id == providerId }?.name ?: providerId }.joinToString("  ·  "), color = Gold, fontSize = 14.sp)
                        Spacer(Modifier.height(22.dp))
                        ActionPill(if (watchlist.contains(title.id)) "REMOVE FROM MY LIBRARY" else "ADD TO MY LIBRARY") {
                            watchlist = if (watchlist.contains(title.id)) watchlist - title.id else watchlist + title.id
                            saveLocalProfile()
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Press Back to return to Discover", color = Muted, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    Row(
        Modifier.width(570.dp).clip(RoundedCornerShape(10.dp)).background(Panel).padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("⌕", color = Gold, fontSize = 23.sp)
        Spacer(Modifier.width(12.dp))
        BasicTextField(
            modifier = Modifier.weight(1f),
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            textStyle = androidx.compose.ui.text.TextStyle(color = White, fontSize = 17.sp),
            decorationBox = { inner -> if (query.isEmpty()) Text("Search movies and series…", color = Muted, fontSize = 17.sp); inner() }
        )
    }
}

@Composable
private fun CatalogRow(
    titles: List<OptimusTitle>,
    loading: Boolean,
    onSelect: (OptimusTitle) -> Unit,
    onToggleSaved: (OptimusTitle) -> Unit,
    saved: List<String>
) {
    if (loading && titles.isEmpty()) {
        Text("Searching streaming catalogs…", color = Muted, fontSize = 16.sp)
        return
    }
    if (titles.isEmpty()) {
        Text("No matching titles found. Try another search.", color = Muted, fontSize = 16.sp)
        return
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(end = 24.dp)) {
        items(titles, key = { it.id }) { title ->
            Column(Modifier.width(150.dp)) {
                Box(Modifier.width(150.dp).height(220.dp).clip(RoundedCornerShape(10.dp)).background(Panel).clickable { onSelect(title) }.focusable()) {
                    if (title.posterUrl != null) AsyncImage(model = title.posterUrl, contentDescription = title.name, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Text(title.type.uppercase(), color = Gold, fontSize = 10.sp)
                        Text(title.name, color = White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(title.year.toString(), color = Muted, fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(title.name, color = White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(title.year.toString() + (title.rating?.let { " · $it" } ?: ""), color = Muted, fontSize = 11.sp)
                ActionPill(if (saved.contains(title.id)) "SAVED" else "+ MY LIBRARY") { onToggleSaved(title) }
            }
        }
    }
}

@Composable
private fun SportsScreen() {
    Text("OPTIMUS SPORTS INTELLIGENCE", color = Gold, fontSize = 12.sp, letterSpacing = 1.5.sp)
    Spacer(Modifier.height(10.dp))
    Text("Find the match.\nFind where to watch.", color = White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    Text(
        "Live and upcoming sports, matched to the broadcasters and streaming services that carry each event in the country where you are watching.",
        color = Muted,
        fontSize = 17.sp
    )
    Spacer(Modifier.height(28.dp))
    Box(Modifier.width(760.dp).clip(RoundedCornerShape(14.dp)).background(Panel).padding(24.dp)) {
        Column {
            Text("SPORTS EVENT DISCOVERY IS THE NEXT INTEGRATION", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Spacer(Modifier.height(12.dp))
            Text(
                "This Fire TV foundation is connected to the existing OPTIMUS account and catalog services. The sports feed is being designed around events—not just teams or channel apps—with schedules, start times, event-level broadcast availability, and regional rights.",
                color = White,
                fontSize = 16.sp
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "International viewing is part of the core experience: OPTIMUS will use the country where you are watching, then match the event against your selected services. An installed app alone will never be presented as proof that it carries a particular match.",
                color = Muted,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
private fun CatalogScreen(
    eyebrow: String,
    heading: String,
    titles: List<OptimusTitle>,
    loading: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelect: (OptimusTitle) -> Unit,
    onToggleSaved: (OptimusTitle) -> Unit,
    saved: List<String>
) {
    Text(eyebrow, color = Gold, fontSize = 12.sp, letterSpacing = 1.5.sp)
    Spacer(Modifier.height(8.dp))
    Text(heading, color = White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(18.dp))
    SearchField(query, onQueryChange)
    Spacer(Modifier.height(18.dp))
    CatalogRow(titles, loading, onSelect, onToggleSaved, saved)
}

@Composable
private fun ServicesScreen(
    providers: List<OptimusProvider>,
    selected: List<String>,
    onToggle: (String) -> Unit
) {
    Text("YOUR SUBSCRIPTIONS", color = Gold, fontSize = 12.sp, letterSpacing = 1.5.sp)
    Spacer(Modifier.height(8.dp))
    Text("Which services do you use?", color = White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    Text("Choose the services included in your subscriptions. OPTIMUS will find titles available on at least one.", color = Muted, fontSize = 15.sp)
    Spacer(Modifier.height(22.dp))
    if (providers.isEmpty()) {
        Text("Streaming services could not be loaded. Return to Discover and retry.", color = Muted, fontSize = 16.sp)
    } else {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(providers.chunked(3), key = { it.firstOrNull()?.id ?: "empty" }) { group ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    group.forEach { provider ->
                        val active = selected.contains(provider.id)
                        Box(
                            Modifier.width(230.dp).clip(RoundedCornerShape(10.dp))
                                .background(if (active) PanelLight else Panel)
                                .clickable { onToggle(provider.id) }.focusable()
                                .padding(horizontal = 18.dp, vertical = 17.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (active) "✓" else "○", color = if (active) Gold else Muted, fontSize = 19.sp)
                                Spacer(Modifier.width(12.dp))
                                Text(provider.name, color = White, fontSize = 16.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountScreen(
    connected: Boolean,
    userCode: String?,
    verificationUrl: String,
    status: String,
    onStartPairing: () -> Unit,
    onDisconnect: () -> Unit
) {
    Text("YOUR OPTIMUS ACCOUNT", color = Gold, fontSize = 12.sp, letterSpacing = 1.5.sp)
    Spacer(Modifier.height(8.dp))
    Text("Connect your account", color = White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    Text("Sync your streaming services and personal library between the web app and your television.", color = Muted, fontSize = 16.sp)
    Spacer(Modifier.height(25.dp))
    if (connected) {
        Text("ACCOUNT CONNECTED", color = Gold, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(15.dp))
        ActionPill("DISCONNECT ACCOUNT", onDisconnect)
    } else if (userCode != null) {
        Text("1. Visit $verificationUrl on a phone or computer.", color = White, fontSize = 17.sp)
        Spacer(Modifier.height(10.dp))
        Text("2. Sign in and enter this code:", color = White, fontSize = 17.sp)
        Spacer(Modifier.height(12.dp))
        Text(userCode.chunked(4).joinToString("  "), color = Gold, fontSize = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = 5.sp)
        Spacer(Modifier.height(12.dp))
        Text("OPTIMUS will connect automatically after approval.", color = Muted, fontSize = 14.sp)
    } else {
        ActionPill("CONNECT OPTIMUS ACCOUNT", onStartPairing)
        Spacer(Modifier.height(12.dp))
        Text("You will approve a short code on the web. No password is entered on your TV.", color = Muted, fontSize = 14.sp)
    }
}

@Composable
private fun ActionPill(label: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(8.dp)).background(PanelLight)
            .clickable { onClick() }.focusable()
            .padding(horizontal = 13.dp, vertical = 9.dp)
    ) {
        Text(label, color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

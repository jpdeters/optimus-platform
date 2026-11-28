package com.optimus.firetv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

private val Ink = Color(0xFF0B1019)
private val Panel = Color(0xFF151F2D)
private val Raised = Color(0xFF26364A)
private val Gold = Color(0xFFE8B95F)
private val White = Color(0xFFF5F3ED)
private val Muted = Color(0xFF9AA8B9)
private val Line = Color(0xFF344255)
private val navItems = listOf("Sports", "Discover", "Services", "My Library", "Account")

private fun encodeLibraryCache(titles: List<OptimusTitle>): String {
    val array = JSONArray()
    titles.distinctBy { it.id }.forEach { title ->
        array.put(JSONObject()
            .put("id", title.id).put("name", title.name).put("type", title.type)
            .put("year", title.year).put("synopsis", title.synopsis)
            .put("rating", title.rating ?: JSONObject.NULL)
            .put("posterUrl", title.posterUrl ?: JSONObject.NULL)
            .put("backdropUrl", title.backdropUrl ?: JSONObject.NULL)
            .put("providerNames", JSONArray(title.providerNames)))
    }
    return array.toString()
}

private fun decodeLibraryCache(value: String?): List<OptimusTitle> {
    if (value.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(value)
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val names = item.optJSONArray("providerNames")
            OptimusTitle(
                id = item.optString("id"), name = item.optString("name"), type = item.optString("type"),
                year = item.optInt("year"), synopsis = item.optString("synopsis"),
                rating = item.optString("rating").takeIf { it.isNotBlank() && it != "null" },
                posterUrl = item.optString("posterUrl").takeIf { it.isNotBlank() && it != "null" },
                backdropUrl = item.optString("backdropUrl").takeIf { it.isNotBlank() && it != "null" },
                providerNames = if (names == null) emptyList() else (0 until names.length()).map { names.optString(it) }
            )
        }
    }.getOrDefault(emptyList())
}


class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { OptimusApp() } }
    }
}

@Composable
private fun OptimusApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("optimus-firetv", android.content.Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val profileSaveMutex = remember { Mutex() }
    var profileSaveRevision by remember { mutableStateOf(0) }
    var providers by remember { mutableStateOf<List<OptimusProvider>>(emptyList()) }
    var titles by remember { mutableStateOf<List<OptimusTitle>>(emptyList()) }
    var selectedProviders by remember { mutableStateOf(prefs.getStringSet("providers", emptySet())?.toList() ?: emptyList()) }
    var watchlist by remember { mutableStateOf(prefs.getStringSet("watchlist", emptySet())?.toList() ?: emptyList()) }
    var libraryTitles by remember { mutableStateOf(decodeLibraryCache(prefs.getString("library-cache", null))) }
    var libraryLoading by remember { mutableStateOf(false) }
    var libraryQuery by remember { mutableStateOf("") }
    var token by remember { mutableStateOf(prefs.getString("device-token", null)) }
    var profileLoaded by remember { mutableStateOf(token == null) }
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("Sports") }
    var detail by remember { mutableStateOf<OptimusTitle?>(null) }
    var deviceCode by remember { mutableStateOf<String?>(null) }
    var userCode by remember { mutableStateOf<String?>(null) }
    var verificationUrl by remember { mutableStateOf("https://optimus-bud.pages.dev") }
    var status by remember { mutableStateOf("Connecting to OPTIMUS…") }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching { providers = OptimusApi.providers(); status = "" }
            .onFailure { status = it.message ?: "Could not connect to OPTIMUS." }
        if (token != null) {
            val saved = token!!
            var shouldLoadRemoteProfile = true
            if (prefs.getBoolean("profile-sync-pending", false)) {
                runCatching { OptimusApi.saveProfile(saved, selectedProviders, watchlist) }
                    .onSuccess { prefs.edit().putBoolean("profile-sync-pending", false).apply() }
                    .onFailure {
                        shouldLoadRemoteProfile = false
                        status = "Your saved changes are waiting for a connection. They are safe on this device."
                    }
            }
            if (shouldLoadRemoteProfile) {
                runCatching {
                    val profile = OptimusApi.profile(saved)
                    val firstUpgradeSync = !prefs.getBoolean("profile-migration-v1", false)
                    val mergedProviders = if (firstUpgradeSync) (profile.providers + selectedProviders).distinct() else profile.providers
                    val mergedWatchlist = if (firstUpgradeSync) (profile.watchlist + watchlist).distinct() else profile.watchlist
                    selectedProviders = mergedProviders
                    watchlist = mergedWatchlist
                    prefs.edit().putStringSet("providers", mergedProviders.toSet())
                        .putStringSet("watchlist", mergedWatchlist.toSet())
                        .putBoolean("profile-migration-v1", true).apply()
                    if (firstUpgradeSync && (mergedProviders != profile.providers || mergedWatchlist != profile.watchlist)) {
                        runCatching { OptimusApi.saveProfile(saved, mergedProviders, mergedWatchlist) }
                            .onFailure { prefs.edit().putBoolean("profile-sync-pending", true).apply() }
                    }
                }.onFailure {
                    status = "Couldn't sync your account right now. Your on-device Library is still available."
                }
            }
            profileLoaded = true
        } else {
            profileLoaded = true
        }
    }

    LaunchedEffect(watchlist, token, profileLoaded) {
        if (!profileLoaded) return@LaunchedEffect
        val ids = watchlist.distinct()
        if (ids.isEmpty()) {
            libraryTitles = emptyList()
            prefs.edit().putString("library-cache", encodeLibraryCache(emptyList())).apply()
            libraryLoading = false
            return@LaunchedEffect
        }
        val cached = libraryTitles.associateBy { it.id }
        val missing = ids.filterNot { cached.containsKey(it) }
        libraryLoading = missing.isNotEmpty()
        val fetched = linkedMapOf<String, OptimusTitle>()
        val activeToken = token
        if (activeToken != null) {
            missing.forEach { id ->
                runCatching { OptimusApi.title(id) }.onSuccess { fetched[id] = it }
            }
        }
        libraryTitles = ids.mapNotNull { cached[it] ?: fetched[it] }
        prefs.edit().putString("library-cache", encodeLibraryCache(libraryTitles)).apply()
        libraryLoading = false
    }

    LaunchedEffect(query, selectedProviders) {
        if (selectedProviders.isEmpty()) { titles = emptyList(); return@LaunchedEffect }
        delay(350)
        loading = true
        runCatching { OptimusApi.catalog(query, selectedProviders) }
            .onSuccess { titles = it; status = "" }
            .onFailure { status = it.message ?: "Catalog search failed." }
        loading = false
    }

    LaunchedEffect(deviceCode) {
        val code = deviceCode ?: return@LaunchedEffect
        status = "Waiting for approval. Keep this screen open."
        repeat(200) {
            delay(3000)
            val approved = runCatching { OptimusApi.pollPairing(code) }.getOrNull()
            if (approved != null) {
                token = approved
                prefs.edit().putString("device-token", approved).apply()
                runCatching {
                    val profile = OptimusApi.profile(approved)
                    selectedProviders = profile.providers
                    watchlist = profile.watchlist
                    prefs.edit().putStringSet("providers", profile.providers.toSet()).putStringSet("watchlist", profile.watchlist.toSet()).apply()
                }
                deviceCode = null
                userCode = null
                status = "Account connected. Your services and library are syncing."
                return@LaunchedEffect
            }
        }
        deviceCode = null
        userCode = null
        status = "The code expired. Generate a new code to try again."
    }

    fun saveProfile() {
        profileSaveRevision += 1
        prefs.edit().putStringSet("providers", selectedProviders.toSet())
            .putStringSet("watchlist", watchlist.toSet())
            .putString("library-cache", encodeLibraryCache(libraryTitles))
            .putBoolean("profile-sync-pending", token != null)
            .apply()
        token?.let { active ->
            scope.launch {
                profileSaveMutex.withLock {
                    val revisionBeingSaved = profileSaveRevision
                    val providersToSave = selectedProviders
                    val watchlistToSave = watchlist
                    runCatching { OptimusApi.saveProfile(active, providersToSave, watchlistToSave) }
                        .onSuccess {
                            if (revisionBeingSaved == profileSaveRevision) {
                                prefs.edit().putBoolean("profile-sync-pending", false).apply()
                                status = "Your account and Library are up to date."
                            }
                        }
                        .onFailure {
                            status = "Saved on this Fire TV. Account sync will retry automatically."
                        }
                }
            }
        }
    }

    BackHandler(enabled = detail != null) { detail = null }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier.width(238.dp).fillMaxHeight().background(Color(0xFF0E1622))
                    .padding(start = 24.dp, end = 18.dp, top = 30.dp, bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Image(
                        painter = painterResource(R.drawable.ic_optimus_icon),
                        contentDescription = "OPTIMUS",
                        modifier = Modifier.size(38.dp)
                    )
                    Column {
                        Text("OPTIMUS", color = White, fontSize = 19.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                        Text("WATCH WITH INTENT", color = Muted, fontSize = 8.sp, letterSpacing = 1.2.sp)
                    }
                }
                Spacer(Modifier.height(24.dp))
                Text("YOUR EXPERIENCE", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp, modifier = Modifier.padding(start = 10.dp))
                Column(Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    navItems.forEach { item ->
                        FocusAction(item, selected = tab == item, modifier = Modifier.width(195.dp)) {
                            tab = item
                            detail = null
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(if (token != null) "● ACCOUNT CONNECTED" else "○ ACCOUNT NOT CONNECTED", color = if (token != null) Gold else Muted, fontSize = 9.sp)
                Text("OPTIMUS  •  FIRE TV", color = Muted, fontSize = 9.sp, letterSpacing = 1.sp)
            }

            Column(Modifier.fillMaxSize().padding(start = 40.dp, end = 46.dp, top = 32.dp, bottom = 22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text(tab.uppercase(), color = Gold, fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                        Text(
                            when (tab) {
                                "Sports" -> "Find the match. Find where to watch."
                                "Discover" -> "Your next great watch starts here."
                                "Services" -> "Your streaming subscriptions."
                                "My Library" -> "Your saved collection."
                                else -> "Your account, connected."
                            },
                            color = White, fontSize = 27.sp, fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(if (token != null) "● CONNECTED" else "○ NOT CONNECTED", color = if (token != null) Gold else Muted, fontSize = 10.sp)
                }
                Spacer(Modifier.height(25.dp))
                when (tab) {
                    "Sports" -> SportsScreen { tab = "Services" }
                    "Discover" -> DiscoverScreen(selectedProviders.isNotEmpty(), titles, loading, query, { query = it }, { detail = it }, watchlist)
                    "Services" -> ServicesScreen(providers, selectedProviders) { id ->
                        selectedProviders = if (selectedProviders.contains(id)) selectedProviders - id else selectedProviders + id
                        saveProfile()
                    }
                    "My Library" -> LibraryScreen(libraryTitles, libraryLoading, libraryQuery, { libraryQuery = it }, { detail = it }, watchlist)
                    else -> AccountScreen(
                        token != null, userCode, verificationUrl, status,
                        {
                            scope.launch {
                                runCatching {
                                    val pairing = OptimusApi.beginPairing()
                                    deviceCode = pairing.deviceCode
                                    userCode = pairing.userCode
                                    verificationUrl = pairing.verificationUrl
                                    status = "Follow the approval steps shown here."
                                }.onFailure { status = it.message ?: "Could not start account pairing." }
                            }
                        },
                        {
                            token = null
                            deviceCode = null
                            userCode = null
                            prefs.edit().remove("device-token").putBoolean("profile-sync-pending", false).apply()
                            status = "Account disconnected."
                        }
                    )
                }
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (status.isNotBlank()) Text(status, color = Gold, fontSize = 10.sp, maxLines = 1)
                    Spacer(Modifier.weight(1f))
                    Text("ONE INTERFACE. MANY WAYS TO WATCH.", color = Muted, fontSize = 9.sp, letterSpacing = 1.sp)
                }
            }
        }

        detail?.let { title ->
            Box(Modifier.fillMaxSize().background(Color(0xF20B1019)).padding(65.dp), contentAlignment = Alignment.Center) {
                Row(Modifier.width(980.dp).clip(RoundedCornerShape(20.dp)).background(Panel).border(1.dp, Line, RoundedCornerShape(20.dp)).padding(30.dp), horizontalArrangement = Arrangement.spacedBy(30.dp)) {
                    AsyncImage(title.posterUrl, title.name, Modifier.width(210.dp).height(315.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(title.name, color = White, fontSize = 31.sp, fontWeight = FontWeight.Bold)
                        Text(listOfNotNull(title.year.takeIf { it > 0 }?.toString(), title.rating, title.type).joinToString("   •   "), color = Gold, fontSize = 13.sp)
                        Text(title.synopsis.ifBlank { "No synopsis is available for this title." }, color = White, fontSize = 15.sp, lineHeight = 23.sp)
                        Text("AVAILABLE ON YOUR SERVICES", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
                        Text(title.providerNames.distinct().joinToString("   •   "), color = Gold, fontSize = 14.sp)
                        FocusAction(if (watchlist.contains(title.id)) "REMOVE FROM MY LIBRARY" else "ADD TO MY LIBRARY", modifier = Modifier.width(285.dp)) {
                            val alreadySaved = watchlist.contains(title.id)
                            watchlist = if (alreadySaved) watchlist - title.id else watchlist + title.id
                            libraryTitles = if (alreadySaved) libraryTitles.filterNot { it.id == title.id } else (libraryTitles.filterNot { it.id == title.id } + title)
                            saveProfile()
                        }
                        FocusAction("CLOSE DETAILS  •  BACK", modifier = Modifier.width(285.dp)) { detail = null }
                    }
                }
            }
        }
    }
}

@Composable
private fun FocusAction(label: String, modifier: Modifier = Modifier, selected: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(11.dp)
    Row(
        modifier.onFocusChanged { focused = it.isFocused }.clip(shape)
            .background(if (focused) Color(0xFF35465C) else if (selected) Color(0xFF253449) else Panel)
            .border(if (focused) 3.dp else if (selected) 1.5.dp else 1.dp, if (focused) Gold else if (selected) Color(0xFF806B43) else Line, shape)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected) {
            Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(4.dp)).background(Gold))
            Spacer(Modifier.width(10.dp))
        }
        Text(label, color = if (focused || selected) White else Muted, fontSize = 13.sp, fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium)
        if (focused) { Spacer(Modifier.weight(1f)); Text("›", color = Gold, fontSize = 23.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun FocusCard(modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.onFocusChanged { focused = it.isFocused }.clip(shape)
        .background(if (focused) Raised else Panel).border(if (focused) 3.dp else 1.dp, if (focused) Gold else Line, shape)
        .clickable(onClick = onClick).padding(11.dp), content = content)
}

@Composable
private fun SportsScreen(onServices: () -> Unit) {
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.weight(1.2f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(Color(0xFF18283A)).border(1.dp, Line, RoundedCornerShape(20.dp)).padding(28.dp)) {
            Column(Modifier.width(610.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("THE MATCH IS ONLY HALF THE STORY", color = Gold, fontSize = 10.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold)
                Text("Every event.\nEvery broadcaster.\nOne place to find it.", color = White, fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold)
                Text("OPTIMUS is being built to identify where a specific game or event is available—not simply which sports apps are installed.", color = Muted, fontSize = 15.sp, lineHeight = 23.sp)
                FocusAction("SET UP MY STREAMING SERVICES", modifier = Modifier.width(330.dp), onClick = onServices)
            }
            Text("◎", modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp), color = Color(0xFF344B64), fontSize = 145.sp)
        }
        Column(Modifier.weight(0.8f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("BUILT AROUND THE EVENT", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
            FeaturePanel("01", "Live & upcoming", "Schedules and start times for the events you follow.")
            FeaturePanel("02", "Where to watch", "Event-level broadcaster and streaming availability.")
            FeaturePanel("03", "Across borders", "Regional rights and international viewing options.")
            Spacer(Modifier.weight(1f))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Color(0xFF2A2419)).border(1.dp, Color(0xFF80683D), RoundedCornerShape(13.dp)).padding(17.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("SPORTS DATA INTEGRATION", color = Gold, fontSize = 10.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold)
                Text("Not connected yet", color = White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("This is the interface foundation. Live schedules and verified broadcast rights are the next development milestone.", color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
    }
}

@Composable
private fun FeaturePanel(number: String, title: String, description: String) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Panel).border(1.dp, Line, RoundedCornerShape(12.dp)).padding(15.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        Text(number, color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(description, color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun DiscoverScreen(hasProviders: Boolean, titles: List<OptimusTitle>, loading: Boolean, query: String, onQuery: (String) -> Unit, onSelect: (OptimusTitle) -> Unit, saved: List<String>) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        SearchField(query, onQuery)
        Text(if (hasProviders) "MATCHED TO YOUR SUBSCRIPTIONS" else "CHOOSE YOUR STREAMING SERVICES FIRST", color = Muted, fontSize = 10.sp, letterSpacing = 1.4.sp)
        if (!hasProviders) Text("Open Services in the left menu and select the services you subscribe to.", color = White, fontSize = 16.sp)
        else CatalogRow(titles, loading, onSelect, saved)
    }
}

@Composable
private fun LibraryScreen(titles: List<OptimusTitle>, loading: Boolean, query: String, onQuery: (String) -> Unit, onSelect: (OptimusTitle) -> Unit, saved: List<String>) {
    val visibleTitles = if (query.isBlank()) titles else titles.filter { it.name.contains(query, ignoreCase = true) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Text("Keep the titles you want to come back to.", color = Muted, fontSize = 14.sp)
        SearchField(query, onQuery)
        if (visibleTitles.isEmpty() && !loading) {
            when {
                query.isNotBlank() -> {
                    Text("No saved titles match \"$query\".", color = White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text("Try a different title or clear your search.", color = Muted, fontSize = 14.sp)
                }
                saved.isNotEmpty() -> {
                    Text("Your saved titles are still in your account.", color = White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text("OPTIMUS couldn't load their details right now. Check your connection and reopen My Library.", color = Muted, fontSize = 14.sp)
                }
                else -> {
                    Text("Your library is waiting.", color = White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text("Save a title from Discover and it will appear here.", color = Muted, fontSize = 14.sp)
                }
            }
        } else CatalogRow(visibleTitles, loading, onSelect, saved)
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    fun dismissKeyboard() {
        keyboardController?.hide()
        focusManager.clearFocus(force = true)
    }
    Row(Modifier.width(600.dp).onFocusChanged { focused = it.isFocused }.clip(RoundedCornerShape(11.dp))
        .background(Panel).border(if (focused) 3.dp else 1.dp, if (focused) Gold else Line, RoundedCornerShape(11.dp))
        .padding(horizontal = 17.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("⌕", color = Gold, fontSize = 24.sp)
        Spacer(Modifier.width(12.dp))
        BasicTextField(
            modifier = Modifier.weight(1f), value = query, onValueChange = onQuery, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = { dismissKeyboard() },
                onNext = { dismissKeyboard() },
                onDone = { dismissKeyboard() }
            ),
            textStyle = TextStyle(color = White, fontSize = 17.sp),
            decorationBox = { inner -> if (query.isEmpty()) Text("Search movies and series", color = Muted, fontSize = 17.sp); inner() }
        )
    }
}

@Composable
private fun CatalogRow(titles: List<OptimusTitle>, loading: Boolean, onSelect: (OptimusTitle) -> Unit, saved: List<String>) {
    if (loading && titles.isEmpty()) { Text("Searching your services…", color = Muted, fontSize = 16.sp); return }
    if (titles.isEmpty()) { Text("No matching titles found. Try another search.", color = Muted, fontSize = 16.sp); return }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(17.dp), contentPadding = PaddingValues(start = 2.dp, end = 24.dp, top = 4.dp, bottom = 12.dp)) {
        items(titles, key = { it.id }) { title ->
            FocusCard(Modifier.width(164.dp), onClick = { onSelect(title) }) {
                Box(Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(8.dp)).background(Raised)) {
                    if (title.posterUrl != null) AsyncImage(title.posterUrl, title.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Column(Modifier.fillMaxSize().padding(11.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Text(title.type.uppercase(), color = Gold, fontSize = 10.sp)
                        Text(title.name, color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(title.year.toString(), color = Muted, fontSize = 10.sp)
                    }
                }
                Spacer(Modifier.height(9.dp))
                Text(title.name, color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text((if (title.year > 0) title.year.toString() else title.type) + if (saved.contains(title.id)) "  •  SAVED" else "", color = if (saved.contains(title.id)) Gold else Muted, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun ServicesScreen(providers: List<OptimusProvider>, selected: List<String>, onToggle: (String) -> Unit) {
    var serviceQuery by remember { mutableStateOf("") }
    val popular = listOf("netflix", "prime video", "hulu", "disney", "max", "apple tv", "peacock", "paramount")
    val filtered = providers.filter { serviceQuery.isBlank() || it.name.contains(serviceQuery.trim(), ignoreCase = true) }
        .sortedWith(compareBy<OptimusProvider> { index -> popular.indexOfFirst { key -> index.name.contains(key, ignoreCase = true) }.let { if (it < 0) Int.MAX_VALUE else it } }
            .thenBy { it.name.lowercase() })
    val groups = filtered.groupBy { if (it.name.startsWith("ALLBLK", ignoreCase = true)) "ALLBLK" else it.name }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Choose the services included in your subscriptions. Search or browse, then select every service you use.", color = Muted, fontSize = 14.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ServiceSearchField(serviceQuery, { serviceQuery = it }, Modifier.width(590.dp))
            Text(selected.size.toString() + " SERVICES SELECTED", color = Gold, fontSize = 10.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold)
        }
        if (providers.isEmpty()) {
            Text("Streaming services could not be loaded. Check your connection and try again.", color = White, fontSize = 15.sp)
        } else if (filtered.isEmpty()) {
            Text("No services match “$serviceQuery”. Try another name.", color = White, fontSize = 16.sp)
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(13.dp), contentPadding = PaddingValues(end = 22.dp)) {
                items(groups.values.toList(), key = { it.firstOrNull()?.id ?: "empty" }) { group ->
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        if (group.size > 1 || group.first().name.startsWith("ALLBLK", ignoreCase = true)) {
                            Text(group.first().name.substringBefore(" ").let { if (it.equals("ALLBLK", true)) "ALLBLK" else it }, color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        }
                        group.forEach { provider ->
                            val active = selected.contains(provider.id)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (provider.logoUrl != null) {
                                    AsyncImage(provider.logoUrl, provider.name, Modifier.width(42.dp).height(34.dp), contentScale = ContentScale.Fit)
                                } else {
                                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(7.dp)).background(Raised), contentAlignment = Alignment.Center) {
                                        Text(provider.name.take(1).uppercase(), color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                FocusAction((if (active) "✓   " else "＋   ") + provider.name, selected = active, modifier = Modifier.width(220.dp)) { onToggle(provider.id) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServiceSearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    Row(modifier.onFocusChanged { focused = it.isFocused }.clip(RoundedCornerShape(11.dp))
        .background(Panel).border(if (focused) 3.dp else 1.dp, if (focused) Gold else Line, RoundedCornerShape(11.dp))
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("⌕", color = Gold, fontSize = 22.sp)
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            modifier = Modifier.weight(1f), value = query, onValueChange = onQuery, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = { keyboardController?.hide(); focusManager.clearFocus(force = true) },
                onNext = { keyboardController?.hide(); focusManager.clearFocus(force = true) },
                onDone = { keyboardController?.hide(); focusManager.clearFocus(force = true) }
            ),
            textStyle = TextStyle(color = White, fontSize = 16.sp),
            decorationBox = { inner -> if (query.isEmpty()) Text("Search streaming services", color = Muted, fontSize = 16.sp); inner() }
        )
        if (query.isNotEmpty()) {
            Spacer(Modifier.width(12.dp))
            Text("CLEAR", color = Gold, fontSize = 10.sp, modifier = Modifier.clickable { onQuery("") })
        }
    }
}

@Composable
private fun AccountScreen(connected: Boolean, userCode: String?, verificationUrl: String, status: String, onStart: () -> Unit, onDisconnect: () -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Text("Connect once. Keep your services and saved titles in sync across devices.", color = Muted, fontSize = 14.sp)
        if (connected) {
            Column(Modifier.width(680.dp).clip(RoundedCornerShape(17.dp)).background(Panel).border(1.dp, Color(0xFF6B6548), RoundedCornerShape(17.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("✓  ACCOUNT CONNECTED", color = Gold, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Your OPTIMUS account is linked to this Fire TV.", color = White, fontSize = 15.sp)
                FocusAction("DISCONNECT ACCOUNT", modifier = Modifier.width(260.dp), onClick = onDisconnect)
            }
        } else if (userCode != null) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Column(Modifier.weight(1f).clip(RoundedCornerShape(17.dp)).background(Panel).border(1.dp, Line, RoundedCornerShape(17.dp)).padding(23.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("APPROVE THIS DEVICE", color = Gold, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
                    Text("1. On your phone or computer, open:", color = White, fontSize = 15.sp)
                    Text(verificationUrl, color = Gold, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("2. Sign in to OPTIMUS and follow the device-approval instructions.", color = White, fontSize = 14.sp, lineHeight = 21.sp)
                    Text("3. Enter the code shown here when prompted.", color = White, fontSize = 14.sp)
                    Text("Keep this screen open. OPTIMUS checks for approval automatically.", color = Muted, fontSize = 12.sp)
                }
                Column(Modifier.width(350.dp).clip(RoundedCornerShape(17.dp)).background(Color(0xFF202B3A)).border(2.dp, Gold, RoundedCornerShape(17.dp)).padding(23.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    Text("YOUR DEVICE CODE", color = Muted, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
                    Text(userCode.chunked(4).joinToString("  "), color = Gold, fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                    Text("Waiting for approval…", color = White, fontSize = 14.sp)
                }
            }
        } else {
            Column(Modifier.width(690.dp).clip(RoundedCornerShape(17.dp)).background(Panel).border(1.dp, Line, RoundedCornerShape(17.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                Text("LINK YOUR OPTIMUS ACCOUNT", color = Gold, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
                Text("Approve this television using your phone or computer. Your password is never entered on the Fire TV.", color = White, fontSize = 15.sp, lineHeight = 22.sp)
                FocusAction("GENERATE DEVICE CODE", modifier = Modifier.width(300.dp), onClick = onStart)
            }
        }
        if (status.isNotBlank()) Text(status, color = Gold, fontSize = 11.sp)
    }
}

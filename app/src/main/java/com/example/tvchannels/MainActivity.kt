package com.example.tvchannels

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity() {

    private val vm: ChannelsViewModel by viewModels()

    override fun onStart() {
        super.onStart()
        // تحديث القنوات عند فتح التطبيق أو العودة إليه بعد فترة
        vm.refreshIfStale()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF64B5F6),
                    background = Color(0xFF0B0F17),
                    surface = Color(0xFF161C28)
                )
            ) {
                var menuVisible by remember { mutableStateOf(true) }
                LaunchedEffect(vm.autoStarted) { if (vm.autoStarted) menuVisible = false }
                val current = vm.playing
                val showMenu = menuVisible || current == null
                LaunchedEffect(showMenu) { vm.watching = !showMenu }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(if (current == null) MaterialTheme.colorScheme.background else Color.Black)
                ) {
                    // القناة تعمل دائماً في الخلفية
                    if (current != null) {
                        PlayerScreen(
                            channel = current,
                            menuVisible = showMenu,
                            onShowMenu = { vm.revealPlaying(); menuVisible = true },
                            onStep = { vm.step(it) },
                            onFail = { vm.onPlayFail(it) }
                        )
                    }
                    // القوائم شفافة فوق الفيديو، تظهر وتختفي بزر OK
                    if (showMenu) {
                        HomeScreen(
                            vm,
                            onHide = { if (vm.playing != null) menuVisible = false },
                            onPlay = { vm.play(it); menuVisible = false }
                        )
                    }
                }
            }
        }
    }
}

/** إطار أزرق يظهر عند وصول التركيز بجهاز التحكم عن بعد. */
@Composable
fun Modifier.focusBorder(): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.isFocused }
        .then(
            if (focused) Modifier.border(2.dp, Color(0xFF64B5F6), RoundedCornerShape(8.dp))
            else Modifier
        )
}

/** صندوق بحث صغير. أسهم جهاز التحكم (أعلى/أسفل) تُخرج المؤشر منه. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SmallSearch(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    Row(
        modifier
            .height(34.dp)
            .background(Color(0xFF1E2636), RoundedCornerShape(17.dp))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Search, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(16.dp))
        Box(Modifier.weight(1f).padding(horizontal = 6.dp)) {
            if (value.isEmpty()) Text("بحث", color = Color.Gray, fontSize = 13.sp)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    keyboard?.hide()
                    focusManager.moveFocus(FocusDirection.Down)
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (ev.key) {
                            Key.DirectionDown -> {
                                keyboard?.hide()
                                focusManager.moveFocus(FocusDirection.Down)
                                true
                            }
                            Key.DirectionUp -> {
                                keyboard?.hide()
                                focusManager.moveFocus(FocusDirection.Up)
                                true
                            }
                            else -> false
                        }
                    }
            )
        }
    }
}

@Composable
fun HomeScreen(vm: ChannelsViewModel, onHide: () -> Unit, onPlay: (Channel) -> Unit) {
    // فحص القنوات المطابقة للبحث بعد توقف الكتابة
    LaunchedEffect(vm.query) {
        delay(600)
        vm.checkMatching()
    }

    var showMyList by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val countryFocus = remember { FocusRequester() }
    val categoryFocus = remember { FocusRequester() }
    val channelFocus = remember { FocusRequester() }

    // عند فتح التطبيق يبدأ التركيز من عمود الدول
    LaunchedEffect(vm.countryEntries.isNotEmpty()) {
        if (vm.countryEntries.isNotEmpty() && vm.selectedCountry == null) {
            delay(200)
            runCatching { countryFocus.requestFocus() }
        }
    }
    // بعد اختيار دولة ينتقل التركيز إلى عمود التصنيفات
    LaunchedEffect(vm.selectedCountry) {
        if (vm.selectedCountry != null && vm.selectedCategory == null) {
            delay(150)
            runCatching { categoryFocus.requestFocus() }
        }
    }
    // زر الرجوع يغلق آخر عمود مفتوح
    BackHandler(enabled = vm.selectedCountry != null || vm.playing != null) {
        if (vm.selectedCountry != null) vm.backLevel() else onHide()
    }

    if (showMyList) {
        MyListDialog(
            vm = vm,
            onDismiss = { showMyList = false }
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(if (vm.playing != null) Color(0x55000000) else Color.Transparent)
            .padding(8.dp)
    ) {
        // الصف العلوي: العنوان + بحث صغير + تحديث
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                "قنواتي",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            SmallSearch(vm.query, { vm.query = it }, Modifier.weight(1f))
            IconButton(onClick = { vm.refreshAll() }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.Refresh, contentDescription = "تحديث", tint = Color.White)
            }
        }

        // شريط تبويبات علوي بنمط التطبيقات التلفزيونية
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 4.dp)
        ) {
            item { TopTab("⭐ المفضلة", vm.onlyFavorites) { vm.onlyFavorites = !vm.onlyFavorites } }
            item {
                TopTab("العربية فقط", vm.sourceUrl == PRESET_SOURCES[1].url) {
                    vm.setSource(
                        if (vm.sourceUrl == PRESET_SOURCES[1].url) PRESET_SOURCES[0].url
                        else PRESET_SOURCES[1].url
                    )
                }
            }
            item {
                TopTab("➕ مصادر إضافية", vm.sourceUrl == EXTRA_SOURCE.url) {
                    vm.setSource(
                        if (vm.sourceUrl == EXTRA_SOURCE.url) PRESET_SOURCES[0].url else EXTRA_SOURCE.url
                    )
                }
            }
            item {
                TopTab("📻 الراديو", vm.sourceUrl == RADIO_SOURCE.url) {
                    vm.setType(null)
                    vm.setSource(
                        if (vm.sourceUrl == RADIO_SOURCE.url) PRESET_SOURCES[0].url else RADIO_SOURCE.url
                    )
                }
            }
            item {
                TopTab("📂 قائمتي", vm.customSource) {
                    when {
                        vm.myListUrl.isBlank() -> showMyList = true
                        vm.customSource -> vm.setSource(PRESET_SOURCES[0].url)
                        else -> vm.setSource(vm.myListUrl)
                    }
                }
            }
            item { TopTab("✏️ تعديل قائمتي", false) { showMyList = true } }
            item { TopTab("العاملة فقط", vm.onlyWorking) { vm.onlyWorking = !vm.onlyWorking } }
            item { TopTab("✅ المستقرة فقط", vm.stableOnly) { vm.stableOnly = !vm.stableOnly } }
            item { TopTab("▶️ يوتيوب", false) { openYouTube(context) } }
            item { TopTab("🌍 حسب الدولة", vm.typeFilter == null) { vm.setType(null) } }
            items(Categories.typeLabels) { label ->
                TopTab(label, vm.typeFilter == label) { vm.setType(if (vm.typeFilter == label) null else label) }
            }
            items(vm.bouquetChips) { label ->
                TopTab(label, vm.typeFilter == label) { vm.setType(if (vm.typeFilter == label) null else label) }
            }
            if (vm.checking) {
                item {
                    Text(
                        "جارٍ الفحص...",
                        color = Color.LightGray,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Box(Modifier.fillMaxSize()) {
            when {
                vm.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                vm.error != null -> Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(vm.error!!, color = Color.White, textAlign = TextAlign.Center)
                    Button(onClick = { vm.refreshAll() }, modifier = Modifier.padding(top = 12.dp)) {
                        Text("إعادة المحاولة")
                    }
                }
                else -> {
                    // أعمدة ضيقة تظهر تدريجياً: الدول | التصنيفات | القنوات
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    if (vm.typeFilter != null) {
                        // نوع مختار: قنوات هذا النوع فقط، دون تقسيم حسب الدولة
                        Row(Modifier.fillMaxSize()) {
                            ChannelColumn(vm, channelFocus, onPlay, Modifier.width(340.dp), showFlag = true)
                        }
                    } else
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EntryColumn(
                            entries = vm.countryEntries,
                            selectedKey = vm.selectedCountry,
                            hint = "لا توجد دول",
                            modifier = Modifier.width(150.dp),
                            focusRequester = countryFocus,
                            onClick = { vm.selectCountry(it) }
                        )
                        if (vm.selectedCountry != null) {
                            EntryColumn(
                                entries = vm.categoryEntries,
                                selectedKey = vm.selectedCategory,
                                hint = "لا توجد تصنيفات",
                                modifier = Modifier.width(150.dp),
                                focusRequester = categoryFocus,
                                onClick = { vm.selectCategory(it) }
                            )
                        }
                        if (vm.selectedCategory != null || vm.query.isNotBlank()) {
                            ChannelColumn(vm, channelFocus, onPlay, Modifier.width(250.dp))
                        }
                    }
                    }
                }
            }
        }
    }
}

/** يفتح تطبيق يوتيوب على التلفاز، وإن لم يوجد فتطبيق SmartTube، وإلا المتصفح. */
fun openYouTube(context: Context) {
    val uri = Uri.parse("https://www.youtube.com")
    val packages = listOf("com.google.android.youtube.tv", "com.google.android.youtube", "com.liskovsoft.smarttubetv", null)
    for (pkg in packages) {
        try {
            val i = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (pkg != null) i.setPackage(pkg)
            context.startActivity(i)
            return
        } catch (_: ActivityNotFoundException) {
        } catch (_: Exception) {
        }
    }
}

@Composable
fun TopTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) Color(0xFFFFC107) else Color.White,
        fontSize = 14.sp,
        modifier = Modifier
            .focusBorder()
            .clickable(onClick = onClick)
            .background(Color(0x40000000), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}

private fun countText(total: Int, ok: Int, checked: Int) =
    if (checked == 0) "$total" else "$ok/$total"

@Composable
fun EntryColumn(
    entries: List<Entry>,
    selectedKey: String?,
    hint: String,
    modifier: Modifier,
    focusRequester: FocusRequester?,
    onClick: (String) -> Unit
) {
    Box(modifier.fillMaxHeight().background(Color(0xB30F141E), RoundedCornerShape(8.dp))) {
        if (entries.isEmpty()) {
            Text(hint, color = Color.Gray, fontSize = 12.sp, modifier = Modifier.align(Alignment.Center))
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.padding(4.dp)
            ) {
                items(entries, key = { it.key }) { e ->
                    val selected = e.key == selectedKey
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (focusRequester != null && e.key == entries.first().key)
                                    Modifier.focusRequester(focusRequester)
                                else Modifier
                            )
                            .focusBorder()
                            .background(
                                if (selected) Color(0xCC1F4E79) else Color(0x801A2231),
                                RoundedCornerShape(8.dp)
                            )
                            .clickable { onClick(e.key) }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        e.flag?.let { Text(it, fontSize = 16.sp, modifier = Modifier.padding(end = 6.dp)) }
                        Text(
                            e.title,
                            color = Color.White,
                            fontSize = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            countText(e.total, e.ok, e.checked),
                            color = Color(0xFF90CAF9),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ChannelColumn(
    vm: ChannelsViewModel,
    focusRequester: FocusRequester,
    onPlay: (Channel) -> Unit,
    modifier: Modifier,
    showFlag: Boolean = false
) {
    val list = vm.visibleChannels
    val currentKey = vm.playing?.key
    val target = list.firstOrNull { it.key == currentKey } ?: list.firstOrNull()
    val listState = rememberLazyListState()
    // عند فتح القائمة أو تغيير المجموعة: مرّر إلى القناة الحالية وضع التركيز عليها
    LaunchedEffect(vm.selectedCountry, vm.selectedCategory, vm.typeFilter) {
        if (vm.selectedCategory == null && vm.typeFilter == null) return@LaunchedEffect
        withTimeoutOrNull(20_000) { snapshotFlow { vm.visibleChannels.isNotEmpty() }.first { it } }
            ?: return@LaunchedEffect
        val i = vm.visibleChannels.indexOfFirst { it.key == vm.playing?.key }
        listState.scrollToItem(maxOf(0, i))
        delay(150)
        runCatching { focusRequester.requestFocus() }
    }
    Box(modifier.fillMaxHeight().background(Color(0xB30F141E), RoundedCornerShape(8.dp))) {
        if (list.isEmpty()) {
            val hint = when {
                vm.checking -> "جارٍ البحث عن القنوات العاملة..."
                vm.selectedCategory == null && vm.query.isBlank() && vm.typeFilter == null -> "اختر تصنيفاً"
                else -> "لا توجد قنوات عاملة"
            }
            Text(
                hint,
                color = Color.Gray,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(8.dp)
            )
        } else {
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.padding(4.dp)
            ) {
                items(list, key = { it.url }) { ch ->
                    ChannelRow(
                        modifier = if (ch.url == target?.url) Modifier.focusRequester(focusRequester) else Modifier,
                        channel = ch,
                        flag = if (showFlag) flagOf(ch.country) else null,
                        stable = vm.deep[ch.key] == true,
                        favorite = ch.url in vm.favorites,
                        onClick = { onPlay(ch) },
                        onFavorite = { vm.toggleFavorite(ch) }
                    )
                }
            }
        }
    }
}

@Composable
fun ChannelRow(
    modifier: Modifier = Modifier,
    channel: Channel,
    flag: String? = null,
    stable: Boolean = false,
    favorite: Boolean,
    onClick: () -> Unit,
    onFavorite: () -> Unit
) {
    Row(
        modifier
            .fillMaxWidth()
            .focusBorder()
            .background(Color(0x801A2231), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(34.dp)
                .background(Color(0xFF222B3B), RoundedCornerShape(6.dp))
        ) {
            AsyncImage(
                model = channel.logo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(3.dp)
            )
        }
        Text(
            (if (stable) "✅ " else "") + (if (flag != null) "$flag  ${channel.name}" else channel.name),
            color = Color.White,
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp).weight(1f)
        )
        IconButton(onClick = onFavorite, modifier = Modifier.size(30.dp)) {
            Icon(
                if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = "مفضلة",
                tint = if (favorite) Color(0xFFFF5252) else Color.LightGray,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** نافذة إدخال قائمة المستخدم: رابط M3U جاهز، أو بيانات حساب Xtream. */
@Composable
fun MyListDialog(vm: ChannelsViewModel, onDismiss: () -> Unit) {
    var m3u by remember { mutableStateOf(if (vm.myListUrl.contains("get.php")) "" else vm.myListUrl) }
    var server by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("قائمتي (اشتراكك المرخّص)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("الخيار 1: رابط قائمة M3U", fontSize = 12.sp)
                OutlinedTextField(
                    value = m3u, onValueChange = { m3u = it }, singleLine = true,
                    placeholder = { Text("http://...") }
                )
                Text("الخيار 2: حساب Xtream", fontSize = 12.sp)
                OutlinedTextField(
                    value = server, onValueChange = { server = it }, singleLine = true,
                    placeholder = { Text("الخادم مع المنفذ  مثل  host:8080") }
                )
                OutlinedTextField(
                    value = user, onValueChange = { user = it }, singleLine = true,
                    placeholder = { Text("اسم المستخدم") }
                )
                OutlinedTextField(
                    value = pass, onValueChange = { pass = it }, singleLine = true,
                    placeholder = { Text("كلمة المرور") }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val url = when {
                    m3u.isNotBlank() -> m3u.trim()
                    server.isNotBlank() && user.isNotBlank() -> vm.xtreamUrl(server, user, pass)
                    else -> ""
                }
                if (url.isNotBlank()) vm.saveMyList(url)
                onDismiss()
            }) { Text("حفظ وتفعيل") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

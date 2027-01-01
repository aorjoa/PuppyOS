package dev.puppyos.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun SettingsLayout(
    startInControls: Boolean,
    initialCategory: Category? = null,
    exit: () -> Unit,
    open: (String) -> Unit,
    controls: @Composable (Boolean, () -> Unit) -> Unit,
    puppy: @Composable () -> Unit,
    wallDisplays: @Composable () -> Unit
) {
    val startCategory = when {
        startInControls -> Category.Controls
        initialCategory != null -> initialCategory
        else -> Category.Network
    }
    var category by rememberSaveable { mutableStateOf(startCategory) }
    var showDetail by rememberSaveable { mutableStateOf(startInControls || initialCategory != null) }
    var directControls by rememberSaveable { mutableStateOf(startInControls) }
    var query by rememberSaveable { mutableStateOf("") }
    var status by remember { mutableStateOf(DeviceStatus()) }
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val menuScroll = rememberScrollState()
    LifecycleResumeEffect(Unit) {
        status = context.deviceStatus()
        onPauseOrDispose {}
    }
    SettingsBackdrop(!showDetail) {
        val wide = maxWidth >= 620.dp
        val detail = wide || showDetail
        val menu = wide || !showDetail
        fun back() {
            focus.clearFocus()
            when {
                !wide && showDetail && !directControls -> showDetail = false
                query.isNotEmpty() -> query = ""
                else -> exit()
            }
        }
        BackHandler { back() }
        fun select(next: Category) {
            focus.clearFocus()
            if (next == Category.All) {
                open(android.provider.Settings.ACTION_SETTINGS)
            } else {
                directControls = false
                category = next
                showDetail = true
            }
        }
        val compact = wide && maxHeight < 430.dp
        val shortWindow = maxHeight < 260.dp
        val dogHeight = when {
            shortWindow -> 0.dp
            wide -> 105.dp
            maxWidth < 380.dp && menu -> maxWidth * .183f
            else -> minOf(85.dp, maxWidth * .205f)
        }
        val dogOffset = if (compact && !shortWindow) 21.dp else 0.dp
        val edge = dogHeight * PuppySheetEdge - dogOffset
        val menuWidth = if (wide) (maxWidth * .445f).coerceIn(300.dp, 404.dp) else maxWidth
        Row(Modifier.fillMaxSize()) {
            if (menu) {
                Column(Modifier.width(menuWidth).fillMaxHeight().padding(horizontal = if (wide) 14.dp else 16.dp)) {
                    if (!shortWindow) {
                        val narrow = !wide && menuWidth < 380.dp
                        val titleWidth = if (wide) menuWidth - 32.dp else menuWidth - 28.dp - dogHeight * PuppyAspect
                        Row(Modifier.width(titleWidth).height(edge).padding(start = if (narrow) 3.dp else 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (narrow) 8.dp else 12.dp)) {
                            Paw(Chestnut, Modifier.size(if (wide) 42.dp else if (narrow) 30.dp else 36.dp).rotate(-9f))
                            BasicText("Settings", maxLines = 1, style = TextStyle(color = Coal,
                                fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
                                autoSize = TextAutoSize.StepBased(14.sp, if (wide) 32.sp else 29.sp, 1.sp),
                                modifier = Modifier.semantics { heading() })
                        }
                    }
                    val matches = remember(query, status) { Category.entries.filter { it.matches(query, status) } }
                    SearchField(query, { query = it }) {
                        matches.firstOrNull()?.let { select(it) }
                    }
                    Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
                    LaunchedEffect(query) { if (query.isNotEmpty()) menuScroll.scrollTo(0) }
                    Column(Modifier.weight(1f).verticalScroll(menuScroll).padding(bottom = 18.dp)) {
                        for (item in matches) {
                            val hint = item.matchingLink(query, status)
                            CategoryRow(item, item == category, compact, status, hint?.title) { select(item) }
                        }
                        if (matches.isEmpty()) {
                            Text("No matching settings", Modifier.padding(16.dp),
                                fontSize = 17.sp, color = Coal, fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = { select(Category.All) }) { Text("Open Android settings") }
                        }
                    }
                }
            }
            if (detail) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val sheetShape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
                    Column(Modifier.fillMaxSize().padding(top = edge)
                        .shadow(14.dp, sheetShape, ambientColor = Chestnut, spotColor = Chestnut)
                        .background(Brush.verticalGradient(listOf(Color(0xfffdf8f5), Color(0xfff7f3f2))), sheetShape)
                        .clip(sheetShape).padding(horizontal = if (wide) 18.dp else 16.dp)) {
                        Row(Modifier.fillMaxWidth().padding(top = if (compact) 14.dp else 17.dp, bottom = 10.dp)
                            .heightIn(min = if (compact) 38.dp else 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (!wide) {
                                IconButton(onClick = ::back, modifier = Modifier.semantics {
                                    contentDescription = if (directControls) "Close" else "Back to settings"
                                }) { IconLine(Symbol.Back, Coal) }
                            } else Spacer(Modifier.width(11.dp))
                            Text(category.title, fontSize = if (wide) 28.sp else 26.sp, lineHeight = 32.sp,
                                fontWeight = FontWeight.Bold, letterSpacing = (-.9).sp, color = Coal,
                                modifier = Modifier.weight(1f).semantics { heading() })
                        }
                        key(category) {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 22.dp),
                                verticalArrangement = Arrangement.spacedBy(13.dp)) {
                                when (category) {
                                    Category.Puppy -> puppy()
                                    Category.WallDisplays -> wallDisplays()
                                    Category.Developer -> DeveloperPreferences()
                                    Category.Controls -> controls(wide) {
                                        directControls = false
                                        showDetail = false
                                    }
                                    else -> Group {
                                        val results = category.links(status)
                                        val match = category.matchingLink(query, status)
                                        val ordered = if (match == null) results else listOf(match) + (results - match)
                                        ordered.forEachIndexed { index, link ->
                                            if (index > 0) HorizontalDivider(Modifier.padding(start = 70.dp), color = Rule)
                                            DestinationRow(link, category.ink.takeIf { it != Color.White } ?: Blue,
                                                wide) { open(link.action) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (!shortWindow) PuppyHeader(Modifier.fillMaxWidth().offset(y = -dogOffset), dogHeight, true)
                }
            }
        }
        if (!wide && menu && !shortWindow) {
            PuppyHeader(Modifier.align(Alignment.TopEnd).width(dogHeight * 2.55f + 11.dp),
                dogHeight, false)
        }
    }
}

@Composable
private fun SearchField(value: String, change: (String) -> Unit, search: () -> Unit) {
    val focus = LocalFocusManager.current
    BasicTextField(
        value = value, onValueChange = change, singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); search() }),
        cursorBrush = SolidColor(Blue),
        textStyle = TextStyle(color = Coal, fontSize = 16.sp, fontWeight = FontWeight.Medium),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .shadow(3.dp, CircleShape, ambientColor = Chestnut, spotColor = Chestnut)
            .background(Color.White, CircleShape).semantics { contentDescription = "Search settings" },
        decorationBox = { field ->
            Row(Modifier.fillMaxWidth().padding(start = 17.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconLine(Symbol.Search, Graphite, 21.dp)
                Spacer(Modifier.width(15.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text("Search settings", color = Graphite, fontSize = 16.sp, letterSpacing = 0.sp,
                        fontWeight = FontWeight.Medium)
                    field()
                }
                if (value.isNotEmpty()) Close { change("") }
            }
        })
}

@Composable
private fun CategoryRow(item: Category, active: Boolean, compact: Boolean, status: DeviceStatus,
                        hint: String?, choose: () -> Unit) {
    val rowShape = RoundedCornerShape(21.dp)
    Row(Modifier.fillMaxWidth().clip(rowShape)
        .then(if (active) Modifier.background(Brush.horizontalGradient(
            listOf(Color(0xffe1edff), Color(0xffd2e3ff)))) else Modifier)
        .clickable(role = Role.Button, onClick = choose).semantics { selected = active }
        .heightIn(min = if (compact) 52.dp else 65.dp).padding(horizontal = 13.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(15.dp)) {
        Badge(item.icon, item.ink, item.tint)
        Description(item.title, hint ?: if (item == Category.Battery && status.battery.isNotBlank()) status.battery else item.subtitle)
        if (active) Paw(Color(0xffb0ccf5), Modifier.size(37.dp).rotate(13f))
    }
}

@Composable
private fun DestinationRow(link: Destination, accent: Color, wide: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = if (wide) 49.dp else 64.dp).padding(start = 20.dp, end = 16.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(23.dp)) {
        IconLine(link.icon, if (link.icon == Symbol.Wifi || link.icon == Symbol.Paw) accent else Graphite, 26.dp)
        Description(link.title, link.detail.takeIf { it.isNotEmpty() })
    }
}
